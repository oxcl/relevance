import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.string
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val EXT = "Lrelevance/feed/FeedFilter;"
private const val LIST = "Ljava/util/List;"

/** URTTimelineRepository: a loaded page of any timeline goes through this method on its way into X's database. */
private object PageLoaded : Fingerprint(
    returnType = "Ljava/lang/Object;",
    filters = listOf(string("viewport_dedup_promoted_kept")),
)

/** URTTimelineRepository: leaves out what X itself doesn't want to show. Every list passes here right before it is displayed. */
private object VisibleItems : Fingerprint(
    returnType = "L",
    filters = listOf(string("restored_slot"), string("surface_filter")),
)

/** The kinds of timelines: FOR_YOU, FOLLOWING, … The filter tells the home feed from the others by them. */
private object TimelineKinds : Fingerprint(name = "<clinit>", returnType = "V", strings = listOf("FOR_YOU", "FOLLOWING", "RANKED_FOLLOWING", "HOME_SUBSCRIBED"))

private object MainActivityOnCreate : Fingerprint(
    definingClass = "Lcom/x/android/main/MainActivity;",
    name = "onCreate",
    returnType = "V",
    parameters = listOf("Landroid/os/Bundle;"),
)

/** Filled in by the patch: where the parts of a post are kept in this version of X. */
private object FieldsOfPosts : Fingerprint(definingClass = "Lrelevance/feed/Posts;", name = "fields")

// X's names are scrambled, but its data classes still describe themselves in toString().
private class Model(start: String) {
    val name = start.substringBefore('(')
    val print = object : Fingerprint(name = "toString", returnType = "Ljava/lang/String;", parameters = listOf(), filters = listOf(string(start))) {}
}

private val timelinePost = Model("UrtTimelinePost(postResult=")
private val module = Model("UrtTimelineModule(innerContent=")
private val moduleItem = Model("UrtTimelineModuleItem(item=")
private val contextualPost = Model("ContextualPost(canonicalPost=")
private val rePostedPost = Model("RePostedPost(canonicalPost=")
private val canonicalPost = Model("CanonicalPost(id=")
private val longPost = Model("NotePost(isExpandable=")

/** The field that toString() prints after "label=". */
private fun MutableMethod.fieldAfter(label: String): FieldReference? {
    val code = instructions.toList()
    val at = code.indexOfFirst {
        val s = ((it as? ReferenceInstruction)?.reference as? StringReference)?.string
        s != null && (s.endsWith(", $label=") || s.endsWith("($label="))
    }
    if (at < 0) return null
    for (i in at + 1 until code.size) when (val r = (code[i] as? ReferenceInstruction)?.reference) {
        // two labels in a row: it isn't certain which field belongs to which
        is StringReference -> return null
        is FieldReference -> return r.takeIf { it.definingClass == definingClass }
        else -> {}
    }
    return null
}

private const val ICON = """<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="48dp" android:height="48dp" android:viewportWidth="48" android:viewportHeight="48">
    <path android:fillColor="#FF0B2A40" android:pathData="M24,0A24,24 0,1 1,24 48A24,24 0,1 1,24 0z"/>
    <path android:fillColor="#FF6CC4FF" android:pathData="M15,11h18a3,3 0,0 1,3 3v2a3,3 0,0 1,-3 3h-18a3,3 0,0 1,-3 -3v-2a3,3 0,0 1,3 -3z"/>
    <path android:fillColor="#FFFF8896" android:pathData="M13,23h22a1,1 0,0 1,0 2h-22a1,1 0,0 1,0 -2z"/>
    <path android:fillColor="#FF6CC4FF" android:pathData="M15,29h18a3,3 0,0 1,3 3v2a3,3 0,0 1,-3 3h-18a3,3 0,0 1,-3 -3v-2a3,3 0,0 1,3 -3z"/>
</vector>
"""

private val settingsScreenPatch = resourcePatch {
    execute {
        get("res/drawable/relevance_feed_filter.xml").apply { parentFile.mkdirs() }.writeText(ICON)
        document("AndroidManifest.xml").use { doc ->
            fun element(name: String, vararg attributes: Pair<String, String>) = doc.createElement(name).apply { for ((k, v) in attributes) setAttribute("android:$k", v) }
            // X fills the menu behind its icon with shortcuts of its own, so the setup screen gets an icon next to X's
            doc.getElementsByTagName("application").item(0).appendChild(
                element(
                    "activity",
                    "name" to "relevance.feed.FilterActivity",
                    "label" to "Feed filter",
                    "icon" to "@drawable/relevance_feed_filter",
                    "exported" to "true",
                    "taskAffinity" to "relevance.feed",
                    "theme" to "@android:style/Theme.Material.NoActionBar",
                    "windowSoftInputMode" to "adjustResize",
                    "configChanges" to "orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden",
                ).apply {
                    // behind X itself for whoever asks how to open this app
                    appendChild(
                        element("intent-filter", "priority" to "-1").apply {
                            appendChild(element("action", "name" to "android.intent.action.MAIN"))
                            appendChild(element("category", "name" to "android.intent.category.LAUNCHER"))
                        },
                    )
                },
            )
        }
    }
}

@Suppress("unused")
val feedFilterPatch = bytecodePatch(
    name = "Feed filter",
    description = "Asks the decision model Jev, through OpenRouter, about every post in your feed, and hides what you don't want to see. " +
        "You describe what to show and what to hide. Set it up with the \"Feed filter\" icon that appears next to X.",
) {
    compatibleWith(Compatibility(packageName = "com.twitter.android", name = "X"))
    dependsOn(settingsScreenPatch)
    extendWith("extension.mpe")

    execute {
        val loaded = PageLoaded.method
        val visible = VisibleItems.method
        if (loaded.definingClass != visible.definingClass) throw PatchException("The feed is loaded in ${loaded.definingClass}, but shown by ${visible.definingClass}")
        for (m in listOf(loaded, visible)) if (m.parameterTypes.firstOrNull()?.toString() != LIST) throw PatchException("${m.definingClass}->${m.name} doesn't get the posts first")
        if (VisibleItems.classDef.fields.count { it.type == TimelineKinds.method.definingClass } != 1) throw PatchException("The kind of timeline was not found")

        // where the parts of a post are
        val lines = mutableListOf<String>()
        fun find(key: String, model: Model, label: String, needed: Boolean = true) {
            val f = model.print.method.fieldAfter(label)
            if (f != null) lines += "$key ${f.definingClass.removeSurrounding("L", ";").replace('/', '.')} ${f.name}"
            else if (needed) throw PatchException("${model.name}.$label was not found")
        }
        find("item.post", timelinePost, "postResult")
        find("module.items", module, "innerContent")
        find("moduleItem.item", moduleItem, "item")
        find("shown.post", contextualPost, "canonicalPost")
        find("shown.quoted", contextualPost, "quotedPost")
        find("shown.reposted", contextualPost, "rePostedPost")
        find("reposted.post", rePostedPost, "canonicalPost")
        find("reposted.quoted", rePostedPost, "quotedPost")
        find("post.id", canonicalPost, "id")
        find("post.text", canonicalPost, "text")
        find("post.author", canonicalPost, "author")
        // without these a post can still be judged
        find("post.media", canonicalPost, "media", needed = false)
        find("post.card", canonicalPost, "legacyCard", needed = false)
        find("post.article", canonicalPost, "article", needed = false)
        find("post.replyTo", canonicalPost, "repliedToUserScreenName", needed = false)
        find("post.long", canonicalPost, "notePost", needed = false)
        find("long.result", longPost, "noteTweetResult", needed = false)
        FieldsOfPosts.method.addInstructions(0, "const-string v0, \"${lines.joinToString(";")}\"\nreturn-object v0")

        // the setup screen, and the shortcut to it
        MainActivityOnCreate.method.addInstructions(0, "invoke-static/range { p0 .. p0 }, $EXT->onMain(Landroid/app/Activity;)V")

        // p0 is the timeline, p1 its items. This one is a coroutine: when it continues, p1 is null.
        loaded.addInstructions(0, "invoke-static/range { p0 .. p1 }, $EXT->loaded(Ljava/lang/Object;$LIST)V")
        visible.addInstructions(
            0,
            """
                invoke-static/range { p0 .. p1 }, $EXT->visible(Ljava/lang/Object;$LIST)$LIST
                move-result-object p1
            """,
        )
    }
}
