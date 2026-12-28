package pw.digga.relevance.data

import java.io.File
import java.text.Normalizer
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Base64
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import pw.digga.relevance.ui.IconFiles

// What can be patched, and how a choice becomes a change of relevance.json. The rules are those of shared/logic.ts,
// shared/sources.ts and shared/companions.ts.

@Serializable data class PatchIndex(val name: String = "", val version: String = "", val fetchedAt: String = "", val releasedAt: String? = null, val patches: List<Patch> = emptyList())

@Serializable
data class Patch(
    val name: String,
    val description: String? = null,
    val default: Boolean = true,
    /** null or empty: works with any app */
    val packages: List<Compat>? = null,
    val options: List<Option> = emptyList(),
) {
    val universal get() = packages.isNullOrEmpty()
    fun fits(pkg: String) = packages.orEmpty().any { it.packageName == pkg }

    /** App versions the patch supports, null when it takes any */
    fun versions(pkg: String): List<String>? = if (universal) null else packages!!.filter { it.packageName == pkg }.let { mine -> if (mine.all { !it.versions.isNullOrEmpty() }) mine.flatMap { it.versions!! }.distinct() else null }
}

@Serializable data class Compat(val packageName: String, val name: String? = null, val versions: List<String>? = null)

@Serializable
data class Option(
    val key: String,
    val title: String? = null,
    val description: String? = null,
    val required: Boolean = false,
    val type: String? = null,
    val default: JsonElement? = null,
    val values: Map<String, JsonElement>? = null,
) {
    enum class Kind { CHOICE, SWITCH, NUMBER, LIST, TEXT }

    val kind: Kind get() {
        val t = type.orEmpty().lowercase()
        return when {
            !values.isNullOrEmpty() -> Kind.CHOICE
            "bool" in t -> Kind.SWITCH
            "list" in t || "array" in t -> Kind.LIST
            listOf("int", "long", "float", "double").any { it in t } -> Kind.NUMBER
            else -> Kind.TEXT
        }
    }
}

/** Where patches come from: one of the built-in lists, or one the user added. */
@Serializable data class PatchSource(val id: String, val tool: String, val name: String = id, val builtin: Boolean = false, val url: String = "", @kotlinx.serialization.Transient val about: String = "") {
    /** Who makes it, when it isn't the official list of a tool */
    val by get() = if (mainSource(tool)?.id == id) null else Regex("^https://(?:github|gitlab)\\.com/([^/]+)").find(url)?.groupValues?.get(1)
}

/** The official list of a tool: the one an app without a choice uses */
fun mainSource(tool: String) = BUILTIN.find { it.tool == tool }

val BUILTIN = listOf(
    PatchSource("morphe", "morphe", "Morphe", true, "https://github.com/MorpheApp/morphe-patches"),
    PatchSource("revanced", "revanced", "ReVanced", true, "https://gitlab.com/ReVanced/revanced-patches"),
    PatchSource("lsposed", "lspatch", "LSPatch", true, "https://modules.lsposed.org"),
    // made by others; why these ones: shared/lists.ts
    PatchSource("piko", "morphe", "Piko", true, "https://github.com/crimera/piko", "X and Instagram"),
    PatchSource("rvx", "morphe", "RVX", true, "https://github.com/anddea/revanced-patches", "YouTube and YouTube Music"),
    PatchSource("patcheddit", "morphe", "Patcheddit", true, "https://github.com/wchill/patcheddit", "Sync, rif and other Reddit apps"),
    PatchSource("hushfacebook", "morphe", "Hushfacebook", true, "https://github.com/SysAdminDoc/hushfacebook", "Facebook"),
    PatchSource("hushmessenger", "morphe", "Hushmessenger", true, "https://github.com/SysAdminDoc/hushmessenger", "Messenger"),
    PatchSource("hushfeed", "morphe", "Hushfeed", true, "https://github.com/SysAdminDoc/hushfeed", "TikTok"),
    PatchSource("hushtelegram", "morphe", "HushTelegram", true, "https://github.com/SysAdminDoc/hushtelegram", "Telegram"),
    PatchSource("gboard", "morphe", "Gboard patches", true, "https://github.com/jasonwu1994/gboard-patches", "Gboard"),
    PatchSource("google-photos", "morphe", "Google Photos patches", true, "https://github.com/akash-sriram/morphe-google-photos", "Google Photos"),
    PatchSource("bearinmindcat", "morphe", "BearInMindCat", true, "https://github.com/BearInMindCat/morphe-patches", "Google Maps, Waze, Gmail and Samsung apps"),
)

/** An app that at least one patch was made for. */
data class Patchable(val pkg: String, val name: String, val counts: Map<String, Int>, val installed: Boolean = false) {
    val total get() = counts.values.sum()
}

/** Apps whose package says something else than their name */
private val KNOWN = mapOf("com.zhiliaoapp.musically" to "TikTok", "com.ss.android.ugc.trill" to "TikTok (Asia)", "com.facebook.katana" to "Facebook", "com.facebook.orca" to "Messenger", "com.reddit.frontpage" to "Reddit")

private val PLAIN = setOf("android", "app", "apps", "mobile", "client", "main", "free", "lite", "frontpage", "katana", "phone")

/** A readable name for apps the lists only know by their package: com.instagram.android becomes Instagram. */
fun nameFrom(pkg: String): String {
    KNOWN[pkg]?.let { return it }
    val parts = pkg.split('.').drop(1).ifEmpty { listOf(pkg) }
    return (parts.lastOrNull { it.lowercase() !in PLAIN } ?: parts.last()).replace('_', ' ').replaceFirstChar { it.uppercase() }
}

/** Parts of Android itself can't be downloaded and replaced. */
private fun system(pkg: String) = '.' !in pkg || pkg.startsWith("com.android.") && pkg != "com.android.chrome" && pkg != "com.android.vending"

fun patchable(lists: List<Pair<PatchSource, PatchIndex>>, installed: Map<String, String>): List<Patchable> {
    val names = HashMap<String, String>()
    val counts = HashMap<String, MutableMap<String, Int>>()
    for ((source, index) in lists) for (p in index.patches) for (c in p.packages.orEmpty()) {
        if (system(c.packageName)) continue
        c.name?.let { names.putIfAbsent(c.packageName, it) }
        counts.getOrPut(c.packageName) { sortedMapOf() }.merge(source.id, 1, Int::plus)
    }
    // Xposed modules count last: there are many of them, for apps that few people use
    fun weight(c: Map<String, Int>) = c.entries.sumOf { (id, n) -> if (id == "lsposed") n else n * 100 }
    return counts.map { (pkg, c) -> Patchable(pkg, installed[pkg] ?: names[pkg] ?: nameFrom(pkg), c, pkg in installed) }
        .sortedWith(compareByDescending<Patchable> { weight(it.counts) }.thenBy { it.name.lowercase() })
}

fun compareVersions(a: String, b: String): Int {
    fun parts(s: String) = s.removePrefix("v").removePrefix("V").split(Regex("[^0-9A-Za-z]+")).filter { it.isNotEmpty() }
    val x = parts(a)
    val y = parts(b)
    for (i in 0 until maxOf(x.size, y.size)) {
        val p = x.getOrNull(i) ?: return -1
        val q = y.getOrNull(i) ?: return 1
        val m = p.toBigIntegerOrNull()
        val n = q.toBigIntegerOrNull()
        val d = if (m != null && n != null) m.compareTo(n) else if ((m != null) != (n != null)) (if (m != null) 1 else -1) else p.compareTo(q)
        if (d != 0) return d
    }
    return 0
}

fun newestFirst(v: Collection<String>): List<String> = v.distinct().sortedWith { a, b -> compareVersions(b, a) }

/** These paint over the icon, so they aren't chosen for the user. */
private const val BRANDING = "Custom branding"
val Patch.recommended get() = default && name != BRANDING

/** Of patches without a version in common, those for the newest version that many fit. Same as in shared/logic.ts. */
fun together(patches: List<Patch>, pkg: String): List<Patch> {
    val known = patches.map { it to it.versions(pkg) }
    val n = known.flatMap { it.second.orEmpty() }.groupingBy { it }.eachCount()
    val most = n.values.maxOrNull() ?: 0
    if (most == known.count { it.second != null }) return patches
    val best = newestFirst(n.keys).first { n.getValue(it) * 2 >= most }
    return known.filter { (_, v) -> v == null || best in v }.map { it.first }
}

/** Names are only unique per app, and sometimes only their capitals change. */
fun PatchIndex.find(name: String, pkg: String): Patch? {
    val same = patches.filter { it.name == name }.ifEmpty { patches.filter { it.name.equals(name, true) } }
    return same.find { it.fits(pkg) } ?: same.find { it.universal }
}

/** What a patch that is gone is called now, where that is known. */
fun PatchIndex.renamed(name: String, pkg: String): String? = if (name == "GmsCore support" && find(name, pkg) == null) find("MicroG support", pkg)?.name else null

/** The tool that a link to a patch file is for, when its ending says so. Same as bundleTool in shared/logic.ts. */
fun bundleTool(url: String): String? = url.substringBefore('?').substringBefore('#').lowercase().let { if (it.endsWith(".mpp")) "morphe" else if (it.endsWith(".rvp")) "revanced" else null }

/** The version a build will take. `clash`: the patches have none in common. */
data class Target(val version: String?, val supported: List<String>?, val clash: Boolean = false)

fun target(index: PatchIndex?, pkg: String, chosen: Collection<String>, available: List<String>?, pin: String?): Target {
    if (pin != null) return Target(pin, null)
    var common: List<String>? = null
    for (name in chosen) {
        val v = index?.find(name, pkg)?.versions(pkg) ?: continue
        common = common?.filter { it in v } ?: v
    }
    if (common == null) return Target(available?.let(::newestFirst)?.firstOrNull(), null)
    if (common.isEmpty()) return Target(null, emptyList(), true)
    val sorted = newestFirst(common)
    return Target(sorted.find { available == null || it in available } ?: sorted[0], sorted)
}

// ------------------------------------------------------------------ sources

/** What /api/source says about an app */
@Serializable
data class SourceInfo(
    val packageName: String? = null,
    val name: String? = null,
    val summary: String? = null,
    val description: String? = null,
    val iconUrl: String? = null,
    val website: String? = null,
    val latest: String? = null,
    val versions: List<String>? = null,
    /** Version to when it came out. APKPure's only when asked for. */
    val dates: Map<String, String> = emptyMap(),
    val screenshots: List<String> = emptyList(),
    val assets: List<SourceFile> = emptyList(),
)
@Serializable data class SourceFile(val name: String, val url: String, val size: Long = 0)

/** `version` is that of an APK the user put there. */
data class Origin(val type: String, val url: String, val pattern: String? = null, val prerelease: Boolean = false, val version: String? = null) {
    val updates get() = type != "url" && type != "upload"
    val place get() = when (type) { "apkpure" -> "APKPure"; "fdroid" -> "F-Droid"; "github" -> "GitHub"; "upload" -> "Your own file"; else -> "A link" }
}

private val PACKAGE = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")
fun isPackage(s: String) = PACKAGE.matches(s)
fun apkpure(pkg: String) = Origin("apkpure", "https://apkpure.com/app/$pkg")

/** A pasted link, or the package name of an app. Null when it is neither. */
fun originFrom(input: String): Origin? {
    val s = input.trim()
    if (isPackage(s)) return apkpure(s)
    val m = Regex("^(?:https?://)?(?:www\\.)?([\\w-]+(?:\\.[\\w-]+)+)(/\\S*)$", RegexOption.IGNORE_CASE).find(s) ?: return null
    val (host, path) = m.destructured
    val url = "https://$host$path"
    val h = host.lowercase()
    return when {
        // Google Play gives nobody the file, but the link names the app
        h == "play.google.com" -> Regex("[?&]id=([\\w.]+)").find(path)?.groupValues?.get(1)?.takeIf(::isPackage)?.let(::apkpure)
        h == "apkpure.com" || h == "apkpure.net" || h.endsWith(".apkpure.com") || h.endsWith(".apkpure.net") -> Origin("apkpure", url).takeIf { path.split('/', '?').any(::isPackage) }
        h == "f-droid.org" -> Origin("fdroid", url).takeIf { "/packages/" in path }
        h == "github.com" && !path.substringBefore('?').endsWith(".apk", true) -> path.trim('/').split('/').takeIf { it.size >= 2 }?.let { Origin("github", "https://github.com/${it[0]}/${it[1].removeSuffix(".git")}") }
        else -> Origin("url", url).takeIf { path.substringBefore('?').endsWith(".apk", true) }
    }
}

/** The file of a release that suits most phones */
fun bestAsset(names: List<String>, repo: String): String? {
    val words = repo.replace(Regex("([a-z])([A-Z])"), "$1 $2").lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 3 }.toSet()
    fun score(n: String): Double {
        val l = n.lowercase()
        var s = words.count { it in l } * 2.0
        if ("universal" in l) s += 1
        if ("arm64" in l) s += .5
        if (Regex("x86|armeabi|debug|unsigned").containsMatchIn(l)) s -= 2
        if (Regex("-hw\\b|huawei").containsMatchIn(l)) s -= 1
        return s
    }
    return names.filter { it.endsWith(".apk", true) }.maxByOrNull(::score)
}

/** Finds the same file in later releases: the version in its name may change. The build reads this as JavaScript. */
fun assetPattern(name: String): String =
    "^" + name.replace(Regex("[.*+?^\${}()|\\[\\]\\\\]")) { "\\" + it.value }.replace(Regex("v?\\d{3,}|v?\\d+(\\\\\\.\\d+)+")) { "[\\w.]+" } + "$"

// ------------------------------------------------------------------ what the user has chosen

/** What happens to the icon: back to the original one, or a drawn one. `base` is a new picture of the user's own. */
class IconChange(val edit: IconEdit, val files: IconFiles?, val upload: Boolean, val base: ByteArray? = null)

/** A picture that isn't in the store yet. A listing names it "new:id". */
class Shot(val bytes: ByteArray, val type: String)

/** An app while it is being added or changed. Nothing of it is saved before the user says so. */
data class Draft(
    /** Set when an app of the store is being changed */
    val id: String? = null,
    val pkg: String,
    val name: String,
    /** The name the app gets on the phone, when it isn't its own */
    val rename: String = "",
    /** The package it gets, so that it can be installed next to the original */
    val newPkg: String = "",
    val iconUrl: String? = null,
    /** An icon read from the APK, for sources that show none */
    val iconFile: ByteArray? = null,
    val origin: Origin,
    val info: SourceInfo? = null,
    val source: PatchSource? = null,
    /** Patches by name, each with the options that were set */
    val chosen: Map<String, JsonObject> = emptyMap(),
    /** Patches from files or repositories of the user's own */
    val own: List<CustomPatch> = emptyList(),
    val pin: String? = null,
    val companion: Boolean = true,
    /** The app in the store that is changed or copied */
    val was: App? = null,
    /** null as long as nothing about it was changed */
    val icon: IconChange? = null,
    val listing: Listing? = null,
    val shots: Map<String, Shot> = emptyMap(),
    /** An APK from the phone, on its way into the store */
    val upload: File? = null,
    /** The app is taken from somewhere else than before */
    val moved: Boolean = false,
    /** The choice of patches came with the draft, so that none are suggested */
    val settled: Boolean = false,
) {
    /** Does saving need a new build? Same rule as in save(), as far as it can be told here. */
    val rebuilds: Boolean get() = id == null || was == null || moved || icon != null || pin != was.pin?.ifBlank { null } || rename.trim().let { if (it == name) "" else it } != was.customize.name.orEmpty() ||
        newPkg.let { if (it == pkg) "" else it } != was.customize.packageName.orEmpty() || tool != was.tool || source?.id != (was.patchSourceId ?: BUILTIN.find { it.tool == was.tool }?.id) ||
        chosen != was.patches.associate { it.name to (it.options ?: JsonObject(emptyMap())) } || own.filter { it.enabled } != was.customPatches.filter { it.enabled }

    val copy get() = id == null && was != null
    val tool get() = source?.tool ?: "none"
    val title get() = rename.ifBlank { name }
    val finalPkg get() = newPkg.ifBlank { pkg }
    val count get() = chosen.size + own.count { it.enabled }

    /** The texts for the store: what the user wrote, or else what the source says */
    val texts: Listing get() = listing ?: was?.listing ?: Listing(info?.summary.orEmpty().take(80), info?.description?.let(::paragraphs).orEmpty(), "System", info?.website, info?.screenshots.orEmpty().take(8))
}

/** The app that patched Google apps need for their sign-in */
data class Companion(val id: String, val name: String, val pkg: String, val origin: Origin, val icon: String, val summary: String)

private val MICROG = Companion(
    "microg-re", "MicroG-RE", "app.morphe.android.gms", Origin("github", "https://github.com/MorpheApp/MicroG-RE", "^microg-[\\w.]+\\.apk$"),
    "https://relevance.digga.pw/companions/microg-re.png", "Morphe's MicroG build, so patched Google apps can sign in.",
)
private val GMSCORE = Companion(
    "revanced-gmscore", "ReVanced GmsCore", "app.revanced.android.gms", Origin("github", "https://github.com/ReVanced/GmsCore", "^app\\.revanced\\.android\\.gms-[\\w.]+-signed\\.apk$"),
    "https://raw.githubusercontent.com/ReVanced/GmsCore/main/play-services-core/src/main/res/mipmap-xxxhdpi/ic_app.png", "ReVanced's MicroG build, so patched Google apps can sign in.",
)

/** Null when it isn't needed, or when the store already has it. */
fun missingCompanion(tool: String, chosen: Collection<String>, apps: List<App>): Companion? {
    if ("GmsCore support" !in chosen && "MicroG support" !in chosen) return null
    val c = when (tool) { "morphe" -> MICROG; "revanced" -> GMSCORE; else -> return null }
    return c.takeIf { apps.none { a -> (a.customize.packageName?.ifBlank { null } ?: a.packageName) == c.pkg || a.source?.url == c.origin.url } }
}

// ------------------------------------------------------------------ relevance.json

/** Written like the website does, so that a change shows only what changed. */
@OptIn(ExperimentalSerializationApi::class)
private val pretty = Json { prettyPrint = true; prettyPrintIndent = "  " }
fun print(config: JsonObject) = pretty.encodeToString(JsonObject.serializer(), config) + "\n"

fun slug(s: String): String =
    Normalizer.normalize(s.lowercase(), Normalizer.Form.NFKD).replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).ifEmpty { "app" }

private fun now() = Instant.now().truncatedTo(ChronoUnit.MILLIS).toString()
private fun JsonObject.apps() = (this["apps"] as? JsonArray).orEmpty().map { it.jsonObject }
private val JsonObject.id get() = this["id"]?.jsonPrimitive?.contentOrNull
private fun JsonObject.with(vararg changes: Pair<String, JsonElement?>): JsonObject = JsonObject(LinkedHashMap(this).apply { for ((k, v) in changes) if (v == null) remove(k) else put(k, v) })
private fun freeId(wanted: String, taken: Set<String?>) = generateSequence(1) { it + 1 }.map { if (it == 1) wanted else "$wanted-$it" }.first { it !in taken }

private fun Origin.json() = buildJsonObject {
    put("type", type)
    put("url", url)
    if (pattern != null) put("assetPattern", pattern)
    if (prerelease) put("prerelease", true)
    if (version != null) put("uploadedVersion", version)
}

private fun Draft.patches() = JsonArray(chosen.map { (name, options) -> buildJsonObject { put("name", name); if (options.isNotEmpty()) put("options", options) } })

private fun paragraphs(text: String) = if ('<' in text) text else "<p>" + text.replace(Regex("\n\n+"), "</p><p>").replace("\n", "<br>") + "</p>"

private fun Companion.app(id: String) = buildJsonObject {
    put("id", id)
    put("name", name)
    put("packageName", pkg)
    put("iconUrl", icon)
    put("source", origin.json())
    put("tool", "none")
    put("patches", JsonArray(emptyList()))
    put("customPatches", JsonArray(emptyList()))
    put("pin", JsonNull)
    put("customize", JsonObject(emptyMap()))
    put("listing", listing(summary, "<p>$summary</p>", origin.url, emptyList()))
    put("enabled", true)
    put("createdAt", now())
    put("updatedAt", now())
}

private fun listing(summary: String, description: String, website: String, screenshots: List<String>, category: String = "System") = buildJsonObject {
    put("summary", summary)
    put("description", description)
    put("category", category)
    put("website", website)
    put("screenshots", JsonArray(screenshots.map(::JsonPrimitive)))
}
private fun Listing.json() = listing(summary.trim(), description, website.orEmpty().trim(), screenshots, category)

private fun CustomPatch.json() = buildJsonObject {
    put("id", id)
    put("name", name)
    if (!description.isNullOrBlank()) put("description", description)
    put("url", url)
    if (patchNames != null) put("patchNames", JsonArray(patchNames.map(::JsonPrimitive)))
    put("enabled", enabled)
}

private val all = Json { encodeDefaults = true }

/** A changed relevance.json, the ids to build, and files that go with it (null deletes one; copies are "new" to "old"). */
class Change(val config: JsonObject, val build: List<String> = emptyList(), val files: Map<String, ByteArray?> = emptyMap(), val copies: Map<String, String> = emptyMap(), val id: String? = null)

/** What a build depends on. Texts for the store aren't part of it. Same as configHash in shared/logic.ts. */
private fun built(a: JsonObject?): List<Any?> = listOf(
    a?.get("source"), a?.get("tool"), a?.get("patchSourceId"), (a?.get("patches") as? JsonArray)?.toSet(), a?.get("pin").takeIf { it !is JsonNull },
    (a?.get("customPatches") as? JsonArray)?.filter { it.jsonObject["enabled"] == JsonPrimitive(true) }, a?.get("customize"),
)

fun freeId(d: Draft, apps: List<App>) = d.id ?: freeId(slug(d.title), apps.map { it.id }.toSet())

/** Puts a draft into the store. Works on the raw file, because this app doesn't know everything that is in it. */
fun save(config: JsonObject, d: Draft, companion: Companion?, present: List<String> = emptyList()): Change {
    val apps = config.apps()
    val ids = apps.map { it.id }.toMutableSet()
    val files = mutableMapOf<String, ByteArray?>()
    val copies = mutableMapOf<String, String>()
    val id = d.id ?: freeId(slug(d.title), ids)
    val dir = ".relevance/apps/$id"
    val old = (d.id ?: d.was?.id)?.let { from -> apps.find { it.id == from } ?: throw Problem("This app is no longer in the store.") }
    val start = when {
        d.id != null -> old!!
        // a copy gets files of its own, so that it outlives the original
        old != null -> {
            val from = ".relevance/apps/${d.was!!.id}/"
            present.filter { it.startsWith(from) }.forEach { copies["$dir/${it.removePrefix(from)}"] = it }
            Json.parseToJsonElement(old.toString().replace(from, "$dir/")).jsonObject.with("id" to JsonPrimitive(id), "enabled" to JsonPrimitive(true), "createdAt" to JsonPrimitive(now()))
        }
        else -> buildJsonObject {
            put("id", id)
            put("name", d.name)
            put("packageName", d.pkg)
            put("source", d.origin.json())
            put("tool", d.tool)
            put("patches", JsonArray(emptyList()))
            put("customPatches", JsonArray(emptyList()))
            put("customize", JsonObject(emptyMap()))
            put("listing", d.texts.json())
            put("enabled", true)
            put("createdAt", now())
        }
    }
    ids += id
    fun text(s: String, own: String) = s.trim().takeIf { it.isNotEmpty() && it != own }?.let(::JsonPrimitive)
    val changes = mutableMapOf<String, JsonElement?>(
        "tool" to JsonPrimitive(d.tool),
        "patchSourceId" to d.source?.let { JsonPrimitive(it.id) },
        "patches" to d.patches(),
        "pin" to (d.pin?.let(::JsonPrimitive) ?: JsonNull),
        "updatedAt" to JsonPrimitive(now()),
    )
    if (old == null || d.moved) {
        changes["packageName"] = JsonPrimitive(d.pkg)
        changes["source"] = d.origin.json()
        if (d.iconFile != null) {
            files["$dir/source-icon.png"] = d.iconFile
            changes["iconUrl"] = JsonPrimitive("$dir/source-icon.png")
        } else if (d.iconUrl != null) changes["iconUrl"] = JsonPrimitive(d.iconUrl)
    }
    if (d.was == null || d.own != d.was.customPatches) changes["customPatches"] = JsonArray(d.own.map { it.json() })
    var custom = (start["customize"] as? JsonObject ?: JsonObject(emptyMap())).with("name" to text(d.rename, d.name), "packageName" to text(d.newPkg, d.pkg))
    d.icon?.let { i ->
        if (i.files == null) custom = custom.with("icon" to null)
        else {
            files["$dir/icon.png"] = i.files.whole
            files["$dir/icon-fg.png"] = i.files.front
            files["$dir/icon.json"] = "{\"background\":\"${i.files.back}\"}\n".toByteArray()
            if (i.upload && i.base != null) files["$dir/icon-base.png"] = i.base
            custom = custom.with("icon" to buildJsonObject {
                put("mode", if (i.upload) "upload" else "edit")
                put("path", "$dir/icon.png")
                if (i.upload) put("basePath", "$dir/icon-base.png")
                put("edit", all.encodeToJsonElement(IconEdit.serializer(), i.edit))
            })
        }
    }
    changes["customize"] = custom
    if (d.listing != null) {
        val stamp = System.currentTimeMillis().toString(36)
        var n = 0
        val shots = d.listing.screenshots.mapNotNull { s ->
            if (!s.startsWith("new:")) return@mapNotNull s.replace(".relevance/apps/${d.was?.id}/", "$dir/")
            val shot = d.shots[s.drop(4)] ?: return@mapNotNull null
            "$dir/screenshots/$stamp-${n++}.${shot.type}".also { files[it] = shot.bytes }
        }
        changes["listing"] = d.listing.copy(screenshots = shots).json()
    }
    val next = start.with(*changes.toList().toTypedArray())
    var out = config
    // a recipe can bring a list of patches that this store doesn't have yet
    if (d.source != null && !d.source.builtin) {
        val sources = (config["patchSources"] as? JsonArray).orEmpty()
        if (sources.none { it.jsonObject.id == d.source.id }) out = out.with("patchSources" to JsonArray(sources + d.source.json()))
    }
    val list = if (d.id != null) apps.map { if (it.id == id) next else it } else apps + next
    val extra = companion?.let { it.app(freeId(it.id, ids)) }
    val build = d.id == null || built(old) != built(next)
    return Change(out.with("apps" to JsonArray(list + listOfNotNull(extra))), listOfNotNull(extra?.id, id.takeIf { build }), files, copies, id)
}

private fun PatchSource.json() = buildJsonObject { put("id", id); put("name", name); put("tool", tool); put("url", url) }

/** Changes one value somewhere in relevance.json. null removes it. */
fun JsonObject.set(path: String, value: JsonElement?): JsonObject {
    val key = path.substringBefore('/')
    return with(key to if ('/' in path) (this[key] as? JsonObject ?: JsonObject(emptyMap())).set(path.substringAfter('/'), value) else value)
}

fun setApp(config: JsonObject, id: String, key: String, value: JsonElement?) =
    Change(config.with("apps" to JsonArray(config.apps().map { if (it.id == id) it.with(key to value) else it })))

fun addSource(config: JsonObject, s: PatchSource) = Change(config.with("patchSources" to JsonArray((config["patchSources"] as? JsonArray).orEmpty() + s.json())))
fun removeSource(config: JsonObject, id: String): Change {
    if (config.apps().any { it["patchSourceId"]?.jsonPrimitive?.contentOrNull == id }) throw Problem("An app still uses these patches.")
    return Change(config.with("patchSources" to JsonArray((config["patchSources"] as? JsonArray).orEmpty().filter { it.jsonObject.id != id })), files = mapOf(".relevance/index/$id.json" to null))
}

fun addCompanion(config: JsonObject, c: Companion): Change {
    val app = c.app(freeId(c.id, config.apps().map { it.id }.toSet()))
    return Change(config.with("apps" to JsonArray(config.apps() + app)), listOf(app.id!!))
}

fun signing(config: JsonObject, key: SigningKey): JsonObject = config.set("settings/signing", buildJsonObject {
    put("mode", if (key.own) "custom" else "generated")
    put("fingerprint", key.fingerprint)
    put("alias", key.alias)
    put("createdAt", now())
})

/** Same as fdroidUrlFor in shared/store.ts */
fun fdroidUrl(c: Config, repo: String): String {
    val (owner, name) = repo.lowercase().split('/')
    val base = c.settings.store.domain?.ifBlank { null } ?: if (name == "$owner.github.io") name else "$owner.github.io/${repo.substringAfter('/')}"
    return "https://$base/fdroid/repo" + (cleanFingerprint(c.settings.signing.fingerprint)?.let { "?fingerprint=$it" } ?: "")
}

/** The first relevance.json of a store */
fun newStore(owner: String, name: String, site: String): JsonObject = buildJsonObject {
    put("version", 1)
    put("owner", owner)
    put("createdAt", now())
    put("settings", buildJsonObject {
        put("notifications", buildJsonObject { put("email", true); put("issue", true); put("inApp", true); put("fdroid", true) })
        put("store", buildJsonObject { put("title", "$name's apps"); put("description", "A small, honest collection of apps — kept up to date automatically.") })
        put("relevanceUrl", site)
    })
    put("patchSources", JsonArray(emptyList()))
    put("apps", JsonArray(emptyList()))
}

// ------------------------------------------------------------------ the state of an app, and recipes

/** The notice about an app is dealt with. `trust`: the next download shows which key is the original one. */
fun settled(state: JsonObject, trust: Boolean): JsonObject =
    state.with("attention" to JsonNull, "status" to JsonPrimitive(if (state["current"] is JsonObject) "ok" else "never")).let { if (trust) it.with("sourceCert" to JsonNull) else it }

@Serializable
data class Recipe(
    val v: Int = 0, val name: String = "", val packageName: String = "", val source: AppSource = AppSource(), val tool: String = "none", val patchSource: RecipeSource? = null,
    val patches: List<PatchRef> = emptyList(), val customPatches: List<CustomPatch> = emptyList(), val customize: RecipeLook = RecipeLook(),
)
@Serializable data class RecipeSource(val tool: String, val name: String, val url: String)
@Serializable data class RecipeLook(val name: String? = null, val packageName: String? = null, val iconEdit: IconEdit? = null)

private val compact = Json { explicitNulls = false; encodeDefaults = true }

/** How an app is built, small enough for a link. Others can grow the same one. */
fun recipeOf(app: App, sources: List<PatchSource>): String {
    val s = sources.find { it.id == app.patchSourceId } ?: BUILTIN.find { it.tool == app.tool }
    val r = Recipe(
        1, app.name, app.packageName, app.source ?: AppSource(), app.tool, s?.takeIf { app.tool != "none" }?.let { RecipeSource(it.tool, if (it.id == "lsposed") "LSPosed modules" else it.name, it.url) }, app.patches, app.customPatches,
        RecipeLook(app.customize.name, app.customize.packageName, app.customize.icon?.takeIf { it.mode == "edit" }?.edit),
    )
    return Base64.getUrlEncoder().withoutPadding().encodeToString(compact.encodeToString(Recipe.serializer(), r).toByteArray())
}

fun recipeFrom(link: String): Recipe? = Regex("(?:/|://)recipe/?(?:\\?[^#]*)?#([\\w-]+)").find(link)?.groupValues?.get(1)?.let { code ->
    runCatching { json.decodeFromString<Recipe>(String(Base64.getUrlDecoder().decode(code))) }.getOrNull()?.takeIf { it.v == 1 && it.source.type.isNotEmpty() && isPackage(it.packageName) }
}

/** `icon` draws what the recipe changes about the icon. */
fun draftOf(r: Recipe, sources: List<PatchSource>): Draft {
    val from = r.patchSource
    val source = if (r.tool == "none") null
    else if (from == null) mainSource(r.tool)
    else BUILTIN.find { it.tool == r.tool && (it.url == from.url || it.name == from.name) }
        ?: sources.find { it.url == from.url } ?: PatchSource("recipe-${System.currentTimeMillis().toString(36)}", from.tool, from.name, url = from.url)
    return Draft(
        pkg = r.packageName, name = r.name, rename = r.customize.name.orEmpty(), newPkg = r.customize.packageName.orEmpty(),
        origin = Origin(r.source.type, r.source.url, r.source.assetPattern, r.source.prerelease, r.source.uploadedVersion), source = source,
        chosen = r.patches.associate { it.name to (it.options ?: JsonObject(emptyMap())) }, own = r.customPatches, settled = true,
    )
}

fun remove(config: JsonObject, id: String, files: List<String>): Change =
    Change(config.with("apps" to JsonArray(config.apps().filter { it.id != id })), files = files.associateWith { null })

/** An app of the store as a draft, with the options of its patches. */
fun draftOf(app: App, sources: List<PatchSource>): Draft = Draft(
    id = app.id, pkg = app.packageName, name = app.name, rename = app.customize.name.orEmpty(), newPkg = app.customize.packageName.orEmpty(), iconUrl = app.iconUrl,
    origin = app.source?.let { Origin(it.type, it.url, it.assetPattern, it.prerelease, it.uploadedVersion) } ?: apkpure(app.packageName),
    source = sources.find { it.id == app.patchSourceId && it.tool == app.tool } ?: BUILTIN.find { it.tool == app.tool },
    chosen = app.patches.associate { it.name to (it.options ?: JsonObject(emptyMap())) },
    own = app.customPatches, pin = app.pin?.ifBlank { null }, was = app, settled = true,
)

/** The same app once more, under another name and package, so that both can be installed. */
fun copyOf(app: App, items: List<Item>, sources: List<PatchSource>): Draft {
    val names = items.map { it.app.title }.toSet()
    val name = app.title.replace(Regex(" \\d+$"), "")
    val taken = items.flatMap { listOf(it.pkg, it.app.packageName) }.toSet()
    val pkg = (app.customize.packageName?.ifBlank { null } ?: app.packageName).replace(Regex("\\.clone\\d*$"), "") + ".clone"
    return draftOf(app, sources).copy(
        id = null, rename = generateSequence(2) { it + 1 }.map { "$name $it" }.first { it !in names },
        newPkg = generateSequence(1) { it + 1 }.map { if (it == 1) pkg else "$pkg$it" }.first { it !in taken },
    )
}
