package pw.digga.relevance

import android.app.Application
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.viewModelScope
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import pw.digga.relevance.R
import pw.digga.relevance.data.bundleTool
import pw.digga.relevance.data.mainSource
import pw.digga.relevance.data.together
import pw.digga.relevance.data.App
import pw.digga.relevance.data.BUILTIN
import pw.digga.relevance.data.CustomPatch
import pw.digga.relevance.data.Draft
import pw.digga.relevance.data.IconChange
import pw.digga.relevance.data.IconEdit
import pw.digga.relevance.data.Listing
import pw.digga.relevance.data.Option
import pw.digga.relevance.data.Origin
import pw.digga.relevance.data.Patch
import pw.digga.relevance.data.PatchIndex
import pw.digga.relevance.data.PatchSource
import pw.digga.relevance.data.Patchable
import pw.digga.relevance.data.Problem
import pw.digga.relevance.data.Recipe
import pw.digga.relevance.data.Shot
import pw.digga.relevance.data.SourceFile
import pw.digga.relevance.data.SourceInfo
import pw.digga.relevance.data.apkpure
import pw.digga.relevance.data.assetPattern
import pw.digga.relevance.data.bestAsset
import pw.digga.relevance.data.copyOf
import pw.digga.relevance.data.draftOf
import pw.digga.relevance.data.find
import pw.digga.relevance.data.freeId
import pw.digga.relevance.data.isPackage
import pw.digga.relevance.data.missingCompanion
import pw.digga.relevance.data.open
import pw.digga.relevance.data.patchable
import pw.digga.relevance.data.recommended
import pw.digga.relevance.data.renamed
import pw.digga.relevance.data.save
import pw.digga.relevance.install.archive
import pw.digga.relevance.install.whole
import pw.digga.relevance.ui.drawIcon
import pw.digga.relevance.ui.iconFiles

/** An app that was just saved. `building` names what GitHub builds now. */
class Saved(val id: String, val building: Boolean, val companion: String?)

data class PlanUi(
    /** The lists of patches, once they are here */
    val lists: List<Pair<PatchSource, PatchIndex>>? = null,
    val apps: List<Patchable> = emptyList(),
    val listProblem: String? = null,
    /** A pasted link is being looked up; the text says how far that is */
    val finding: String? = null,
    val findProblem: String? = null,
    val draft: Draft? = null,
    /** The source is still being asked about the app */
    val asking: Boolean = false,
    val sourceProblem: String? = null,
    val saving: Boolean = false,
    val saveProblem: String? = null,
    /** How much of an APK is in the store by now */
    val sending: Float? = null,
    val saved: Saved? = null,
) {
    fun index(s: PatchSource?) = lists?.find { it.first.id == s?.id }?.second
    fun patches(d: Draft) = index(d.source)?.patches.orEmpty().filter { it.fits(d.pkg) }

    /** Chosen patches that the list no longer has */
    fun gone(d: Draft): List<String> = index(d.source)?.let { i -> d.chosen.keys.filter { i.find(it, d.pkg) == null } }.orEmpty()
}

/** Adding an app to the store, and changing how one is patched. */
class Plan(private val context: Application, private val model: AppModel) {
    val ui = MutableStateFlow(PlanUi())
    private var loading: Job? = null
    private var asking: Job? = null

    /** Another store has other lists. */
    fun forget() {
        loading?.cancel()
        asking?.cancel()
        loading = null
        ui.value = PlanUi()
    }

    fun load() {
        val repo = model.ui.value.repo ?: return
        if (ui.value.lists != null || loading?.isActive == true) return
        loading = model.viewModelScope.launch {
            ui.update { it.copy(listProblem = null) }
            val sources = BUILTIN + model.ui.value.snapshot?.config?.patchSources.orEmpty()
            try {
                // one list that can't be read doesn't keep the others away
                val got = sources.map { s -> async { runCatching { model.hub.index(repo, s)?.let { s to it } }.onFailure { if (it is CancellationException) throw it } } }.awaitAll()
                val lists = got.mapNotNull { it.getOrNull() }
                if (lists.none { it.first.id != "lsposed" }) throw (got.firstNotNullOfOrNull { it.exceptionOrNull() as? Problem } ?: Problem("The lists of patches can't be read right now."))
                val apps = withContext(Dispatchers.Default) { patchable(lists, installed()) }
                ui.update { it.copy(lists = lists, apps = apps, draft = it.draft?.let { d -> settle(d, lists) }) }
            } catch (e: Problem) {
                ui.update { it.copy(listProblem = e.message) }
            }
        }
    }

    /** Apps the user put on the phone, or that came with it and have updates of their own */
    private fun installed(): Map<String, String> {
        val pm = context.packageManager
        return pm.getInstalledApplications(0)
            .filter { it.flags and ApplicationInfo.FLAG_SYSTEM == 0 || pm.getLaunchIntentForPackage(it.packageName) != null }
            .associate { it.packageName to it.loadLabel(pm).toString() }
    }

    /**
     * The lists that know the app, the one with the most patches first. Xposed modules only when nothing else fits.
     * Morphe and ReVanced are always there: patches of one's own need them, also for apps their lists don't know.
     */
    fun choices(d: Draft, lists: List<Pair<PatchSource, PatchIndex>>? = ui.value.lists): List<Pair<PatchSource, Int>> =
        (lists.orEmpty().map { (s, i) -> s to i.patches.count { it.fits(d.pkg) } } +
            // a list that isn't here yet, for example one that came with a recipe
            listOfNotNull(d.source?.takeIf { s -> lists != null && lists.none { it.first.id == s.id } }?.to(d.chosen.size)))
            .filter { (s, n) -> n > 0 || s.id == d.source?.id || s.tool != "lspatch" && s.id == mainSource(s.tool)?.id }
            .sortedByDescending { (s, n) -> if (s.tool == "lspatch") 0 else n }

    private fun recommended(d: Draft, s: PatchSource?, lists: List<Pair<PatchSource, PatchIndex>>?): Map<String, JsonObject> =
        lists?.find { it.first.id == s?.id }?.second?.patches.orEmpty().filter { it.fits(d.pkg) && it.recommended }.let { together(it, d.pkg) }.associate { it.name to (d.chosen[it.name] ?: NONE) }

    /** Gives a new draft its first choice, as soon as the lists are here. */
    private fun settle(d: Draft, lists: List<Pair<PatchSource, PatchIndex>>?): Draft {
        if (lists == null || d.id != null) return d
        if (d.settled || d.source != null) return d
        val s = choices(d, lists).firstOrNull { it.second > 0 }?.first ?: return d
        return d.copy(source = s, chosen = recommended(d, s, lists))
    }

    private fun sources() = BUILTIN + model.ui.value.snapshot?.config?.patchSources.orEmpty()

    private fun begin(d: Draft) {
        asking?.cancel()
        model.look.close()
        ui.update { it.copy(draft = settle(d, it.lists), findProblem = null, finding = null, asking = false, sourceProblem = null, saveProblem = null, saving = false, sending = null, saved = null) }
        load()
    }

    fun pick(p: Patchable) {
        val o = apkpure(p.pkg)
        begin(Draft(pkg = p.pkg, name = p.name, origin = o))
        ask(p.pkg, o, needed = true)
    }

    /** Changes that weren't saved are still there when the same app is opened again. */
    fun edit(app: App) {
        val u = ui.value
        if (u.saved == null && u.draft?.id == app.id && u.draft.was == app) return
        open(draftOf(app, sources()))
    }

    /** Is there something that would be lost? */
    val unsaved: Boolean get() = ui.value.run { saved == null && draft?.id != null && draft.was != null && (draft.rebuilds || draft.listing != null && draft.listing != draft.was.listing) }

    /** The same app once more, next to the first one. */
    fun copy(app: App) = open(copyOf(app, model.ui.value.items, sources()))

    private fun open(d: Draft) {
        begin(d)
        if (d.origin.updates) ask(d.pkg, d.origin, needed = false)
    }

    /** Somebody else's way to build an app, for this store. */
    fun use(r: Recipe) {
        val d = draftOf(r, sources())
        begin(d)
        if (d.origin.updates) ask(d.pkg, d.origin, needed = true)
        r.customize.iconEdit?.let { e ->
            model.viewModelScope.launch {
                // the icon is drawn again on this phone, over the original one
                val base = snapshotFlowOf { ui.value.draft?.takeIf { it.pkg == d.pkg && (it.info != null || !ui.value.asking) } }
                val icon = withContext(Dispatchers.Default) { drawIcon(context, base?.let { model.look.original(it) }, e, d.title) }
                draft { it.copy(icon = IconChange(e, iconFiles(icon), false)) }
            }
        }
    }

    /** Waits a little for the source to answer. */
    private suspend fun snapshotFlowOf(get: () -> Draft?): Draft? {
        repeat(60) { get()?.let { return it }; delay(500) }
        return ui.value.draft
    }

    fun retry() = ui.value.draft?.let { ask(it.pkg, it.origin, needed = it.was == null) }

    private fun ask(pkg: String, o: Origin, needed: Boolean) {
        asking?.cancel()
        asking = model.viewModelScope.launch {
            ui.update { it.copy(asking = true, sourceProblem = null) }
            try {
                val info = model.hub.source(o)
                ui.update { u -> u.copy(draft = u.draft?.let { d -> if (d.pkg != pkg) d else if (d.was != null) d.copy(info = info) else d.copy(info = info, name = info.name?.ifBlank { null } ?: d.name, iconUrl = info.iconUrl) }) }
            } catch (e: Problem) {
                if (needed) ui.update { it.copy(sourceProblem = e.message) }
            }
            ui.update { it.copy(asking = false) }
        }
    }

    /** Looks up a pasted link. Then `ready` is called, unless the user has moved on. `into`: the app being changed is taken from there from now on. */
    fun find(o: Origin, into: Boolean = false, ready: () -> Unit) = look(into, ready) {
        val info = if (o.type == "url") SourceInfo() else model.hub.source(o)
        if (info.packageName != null && isPackage(info.packageName)) Draft(pkg = info.packageName, name = info.name?.ifBlank { null } ?: info.packageName, iconUrl = info.iconUrl, origin = o, info = info)
        else {
            // GitHub and plain links don't say which app they hold, so the APK itself is read
            val asset = if (o.type == "github") bestAsset(info.assets.map { it.name }, o.url.substringAfterLast('/'))?.let { n -> info.assets.first { it.name == n } } ?: throw Problem("The newest release of that repository has no APK file.") else null
            download(asset?.url ?: o.url) { draftOf(it, o.copy(pattern = asset?.let { a -> assetPattern(a.name) }), info) }
        }
    }

    /** Another file of the same release */
    fun asset(f: SourceFile) {
        val d = ui.value.draft ?: return
        look(true, {}) { download(f.url) { draftOf(it, d.origin.copy(pattern = assetPattern(f.name)), d.info ?: SourceInfo()) } }
    }

    /** An APK from the phone. It is uploaded when the app is saved. */
    fun file(from: Uri, into: Boolean = false, ready: () -> Unit) = look(into, ready) {
        withContext(Dispatchers.IO) {
            ui.update { it.copy(finding = "Reading the APK") }
            val file = File(context.cacheDir, "upload-${System.currentTimeMillis()}.apk")
            context.cacheDir.listFiles { f -> f.name.startsWith("upload-") && f.name != file.name && f != ui.value.draft?.upload }?.forEach { it.delete() }
            try {
                context.contentResolver.openInputStream(from)?.use { i -> file.outputStream().use { i.copyTo(it) } } ?: throw Problem("The file can't be read.")
            } catch (e: IOException) {
                throw Problem("The file can't be read.")
            }
            val d = draftOf(file, Origin("upload", ""), SourceInfo())
            d.copy(upload = file, origin = Origin("upload", "", version = d.info?.latest), info = d.info?.copy(versions = listOfNotNull(d.info.latest)))
        }
    }

    private fun look(into: Boolean, ready: () -> Unit, get: suspend () -> Draft) {
        asking?.cancel()
        asking = model.viewModelScope.launch {
            ui.update { it.copy(finding = "Looking it up", findProblem = null) }
            try {
                val n = get()
                val d = ui.value.draft
                if (into && d != null) {
                    // patches of another app don't fit any more
                    val other = n.pkg != d.pkg
                    val next = d.copy(
                        pkg = n.pkg, name = if (other || d.was == null) n.name else d.name, origin = n.origin, info = n.info, iconUrl = n.iconUrl ?: d.iconUrl, iconFile = n.iconFile, upload = n.upload, moved = true, pin = null,
                        source = if (other) null else d.source, chosen = if (other) emptyMap() else d.chosen, settled = d.settled && !other,
                    )
                    model.look.close()
                    ui.update { it.copy(draft = settle(next.copy(id = null), it.lists).copy(id = d.id), finding = null, sourceProblem = null, asking = false, saveProblem = null) }
                } else begin(n)
                ready()
            } catch (e: Problem) {
                ui.update { it.copy(finding = null, findProblem = e.message) }
            }
        }
    }

    fun stopFinding() {
        if (ui.value.finding != null) asking?.cancel()
        ui.update { it.copy(finding = null, findProblem = null) }
    }

    private suspend fun <R> download(url: String, use: (File) -> R): R = withContext(Dispatchers.IO) {
        val file = File(context.cacheDir, "look.apk")
        try {
            val c = open(url)
            try {
                if (c.responseCode != 200) throw Problem("The file can't be downloaded (${c.responseCode}).")
                val size = c.contentLengthLong
                if (size > 600L shl 20) throw Problem("The file is too large to look into.")
                file.outputStream().use { out ->
                    val part = ByteArray(1 shl 16)
                    var n = 0L
                    c.inputStream.use { i ->
                        while (true) {
                            ensureActive()
                            val r = i.read(part)
                            if (r < 0) break
                            out.write(part, 0, r)
                            n += r
                            if (n > 600L shl 20) throw Problem("The file is too large to look into.")
                            if (size > 0) ui.update { it.copy(finding = "Reading the APK, ${n * 100 / size} %") }
                        }
                    }
                }
            } finally {
                c.disconnect()
            }
            use(file)
        } catch (e: IOException) {
            throw Problem("The file could not be downloaded.")
        } finally {
            file.delete()
        }
    }

    private fun draftOf(file: File, o: Origin, info: SourceInfo): Draft {
        val p = context.archive(file.path) ?: throw Problem("That is not an Android app.")
        val a = p.applicationInfo!!.apply { sourceDir = file.path; publicSourceDir = file.path }
        val pm = context.packageManager
        val icon = runCatching { ByteArrayOutputStream().also { a.loadIcon(pm).whole(256).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray() }.getOrNull()
        val label = runCatching { a.loadLabel(pm).toString() }.getOrNull()?.takeIf { it.isNotBlank() && it != p.packageName }
        return Draft(pkg = p.packageName, name = label ?: info.name ?: p.packageName, iconFile = icon, origin = o, info = info.copy(latest = info.latest ?: p.versionName))
    }

    // ---- choosing ----

    private fun draft(change: (Draft) -> Draft) = ui.update { u -> if (u.saving || u.saved != null) u else u.copy(draft = u.draft?.let(change), saveProblem = null) }

    /** Null builds the app as it is. */
    fun source(s: PatchSource?) = draft { d -> if (d.source?.id == s?.id) d else d.copy(source = s, own = if (s?.tool == d.tool) d.own else d.own.filter { bundleTool(it.url) == s?.tool }, pin = null, chosen = emptyMap()).let { it.copy(chosen = recommended(it, s, ui.value.lists)) } }
    fun toggle(p: Patch) = draft { d -> d.copy(chosen = if (p.name in d.chosen) d.chosen - p.name else d.chosen + (p.name to NONE)) }
    fun all(patches: List<Patch>) = draft { d -> d.copy(chosen = d.chosen - patches.map { it.name }.toSet() + together(patches, d.pkg).associate { it.name to (d.chosen[it.name] ?: NONE) }) }
    fun recommended() = draft { d -> d.copy(chosen = recommended(d, d.source, ui.value.lists)) }
    fun none() = draft { it.copy(chosen = emptyMap()) }
    fun rename(name: String) = draft { it.copy(rename = name.take(60)) }
    fun repackage(name: String) = draft { it.copy(newPkg = name.filter { c -> c.isLetterOrDigit() || c == '.' || c == '_' }) }

    /** Null goes back to the original icon. */
    fun icon(change: IconChange?) = draft { it.copy(icon = change ?: if (it.was?.customize?.icon != null) IconChange(IconEdit(), null, false) else null) }
    fun texts(t: Listing) = draft { it.copy(listing = t) }
    fun shots(added: List<Shot>) = draft { d ->
        val new = added.take(10 - d.texts.screenshots.size).associateBy { UUID.randomUUID().toString() }
        d.copy(shots = d.shots + new, listing = d.texts.copy(screenshots = d.texts.screenshots + new.keys.map { "new:$it" }))
    }
    fun prerelease(on: Boolean) = draft { it.copy(origin = it.origin.copy(prerelease = on), moved = true) }
    fun own(p: CustomPatch) = draft { d -> d.copy(own = if (d.own.any { it.id == p.id }) d.own.map { if (it.id == p.id) p else it } else d.own + p) }
    /** An app is built with one tool. A patch file for the other one takes the app there. */
    fun switchFor(p: CustomPatch) {
        val d = ui.value.draft ?: return
        // of the lists for that tool, the one that knows the app best
        val s = choices(d).firstOrNull { it.first.tool == bundleTool(p.url) }?.first ?: return
        own(p)
        source(s)
    }
    fun dropOwn(p: CustomPatch) = draft { d -> d.copy(own = d.own.filter { it.id != p.id }) }
    fun pin(version: String?) = draft { it.copy(pin = version) }
    fun companion(on: Boolean) = draft { it.copy(companion = on) }

    /** null goes back to what the patch does by itself */
    fun option(p: Patch, o: Option, value: JsonElement?) = draft { d ->
        val now = d.chosen[p.name] ?: NONE
        d.copy(chosen = d.chosen + (p.name to JsonObject(if (value == null || value == o.default) now - o.key else now + (o.key to value))))
    }

    /** Follows renames and drops what no longer exists. */
    fun mend() = draft { d ->
        val i = ui.value.index(d.source) ?: return@draft d
        d.copy(chosen = d.chosen.entries.mapNotNull { (n, o) -> (i.find(n, d.pkg)?.name ?: i.renamed(n, d.pkg))?.let { it to o } }.toMap())
    }

    fun save() {
        if (ui.value.saving) return
        model.look.handing?.takeIf { it.isActive }?.let { j -> model.viewModelScope.launch { j.join(); save() }; return }
        var d = ui.value.draft ?: return
        val config = model.ui.value.snapshot?.config
        val extra = if (d.companion) missingCompanion(d.tool, d.chosen.keys, config?.apps.orEmpty()) else null
        val newList = d.source?.let { s -> !s.builtin && config?.patchSources.orEmpty().none { it.id == s.id } } == true
        model.viewModelScope.launch {
            ui.update { it.copy(saving = true, saveProblem = null) }
            try {
                d.upload?.let { file ->
                    val repo = model.ui.value.repo ?: return@let
                    if (!file.exists()) throw Problem("The APK is no longer on the phone. Choose it again.")
                    val id = freeId(d, config?.apps.orEmpty())
                    fun plain(s: String) = s.replace(Regex("[^\\w.-]"), "_")
                    val v = d.origin.version ?: "upload"
                    val url = model.hub.upload(repo, "source-$id-${plain(v)}", "Source upload: ${d.name} $v", plain("${d.pkg}-$v.apk"), file) { part -> ui.update { it.copy(sending = part) } }
                    d = d.copy(origin = d.origin.copy(url = url))
                    ui.update { it.copy(sending = null) }
                }
                val done = model.change("relevance: ${if (d.id == null) "add" else "update"} ${d.title}") { c, files -> save(c, d, extra, files) }
                d.upload?.delete()
                val building = done.id in done.build
                ui.update { it.copy(saving = false, saved = Saved(done.id!!, building, extra?.name)) }
                val repo = model.ui.value.repo ?: return@launch
                // a build publishes the store by itself. Without one, new texts wouldn't get there.
                runCatching { if (!building) model.hub.publish(repo) else if (newList) { forgetLists(); model.hub.check(repo, done.id!!) } }
            } catch (e: Problem) {
                ui.update { it.copy(saving = false, sending = null, saveProblem = e.message) }
            }
        }
    }

    private fun forgetLists() {
        loading = null
        ui.update { it.copy(lists = null) }
    }

    private companion object {
        val NONE = JsonObject(emptyMap())
    }
}
