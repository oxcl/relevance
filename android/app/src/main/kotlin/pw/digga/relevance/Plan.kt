package pw.digga.relevance

import android.app.Application
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import androidx.lifecycle.viewModelScope
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import pw.digga.relevance.data.App
import pw.digga.relevance.data.BUILTIN
import pw.digga.relevance.data.Draft
import pw.digga.relevance.data.Option
import pw.digga.relevance.data.Origin
import pw.digga.relevance.data.Patch
import pw.digga.relevance.data.PatchIndex
import pw.digga.relevance.data.PatchSource
import pw.digga.relevance.data.Patchable
import pw.digga.relevance.data.Problem
import pw.digga.relevance.data.SourceInfo
import pw.digga.relevance.data.apkpure
import pw.digga.relevance.data.assetPattern
import pw.digga.relevance.data.bestAsset
import pw.digga.relevance.data.draftOf
import pw.digga.relevance.data.find
import pw.digga.relevance.data.isPackage
import pw.digga.relevance.data.missingCompanion
import pw.digga.relevance.data.open
import pw.digga.relevance.data.patchable
import pw.digga.relevance.data.recommended
import pw.digga.relevance.data.renamed
import pw.digga.relevance.data.save
import pw.digga.relevance.install.archive
import pw.digga.relevance.install.whole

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
    /** The app that was just saved */
    val saved: String? = null,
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

    /** The lists that know the app, the one with the most patches first. Xposed modules only when nothing else fits. */
    fun choices(d: Draft, lists: List<Pair<PatchSource, PatchIndex>>? = ui.value.lists): List<Pair<PatchSource, Int>> =
        lists.orEmpty().map { (s, i) -> s to i.patches.count { it.fits(d.pkg) } }.filter { it.second > 0 || it.first.id == d.source?.id }
            .sortedByDescending { (s, n) -> if (s.tool == "lspatch") 0 else n }

    private fun recommended(d: Draft, s: PatchSource?, lists: List<Pair<PatchSource, PatchIndex>>?): Map<String, JsonObject> =
        lists?.find { it.first.id == s?.id }?.second?.patches.orEmpty().filter { it.fits(d.pkg) && it.recommended }.associate { it.name to (d.chosen[it.name] ?: NONE) }

    /** Gives a new draft its first choice, as soon as the lists are here. */
    private fun settle(d: Draft, lists: List<Pair<PatchSource, PatchIndex>>?): Draft {
        if (lists == null || d.id != null) return d
        if (d.source != null) return d
        val s = choices(d, lists).firstOrNull()?.first ?: return d
        return d.copy(source = s, chosen = recommended(d, s, lists))
    }

    private fun begin(d: Draft) {
        asking?.cancel()
        ui.update { it.copy(draft = settle(d, it.lists), findProblem = null, finding = null, asking = false, sourceProblem = null, saveProblem = null, saving = false, saved = null) }
        load()
    }

    fun pick(p: Patchable) {
        val o = apkpure(p.pkg)
        begin(Draft(pkg = p.pkg, name = p.name, origin = o))
        ask(p.pkg, o, needed = true)
    }

    fun edit(app: App) {
        val d = draftOf(app, BUILTIN + model.ui.value.snapshot?.config?.patchSources.orEmpty())
        begin(d)
        if (d.origin.type != "url" && d.origin.type != "upload") ask(d.pkg, d.origin, needed = false)
    }

    fun retry() = ui.value.draft?.let { ask(it.pkg, it.origin, needed = it.id == null) }

    private fun ask(pkg: String, o: Origin, needed: Boolean) {
        asking?.cancel()
        asking = model.viewModelScope.launch {
            ui.update { it.copy(asking = true, sourceProblem = null) }
            try {
                val info = model.hub.source(o)
                ui.update { u -> u.copy(draft = u.draft?.let { d -> if (d.pkg != pkg) d else if (d.id != null) d.copy(info = info) else d.copy(info = info, name = info.name?.ifBlank { null } ?: d.name, iconUrl = info.iconUrl) }) }
            } catch (e: Problem) {
                if (needed) ui.update { it.copy(sourceProblem = e.message) }
            }
            ui.update { it.copy(asking = false) }
        }
    }

    /** Looks up a pasted link. Then `ready` is called, unless the user has moved on. */
    fun find(o: Origin, ready: () -> Unit) {
        asking?.cancel()
        asking = model.viewModelScope.launch {
            ui.update { it.copy(finding = "Looking it up", findProblem = null) }
            try {
                val info = if (o.type == "url") SourceInfo() else model.hub.source(o)
                val d = if (info.packageName != null && isPackage(info.packageName)) Draft(pkg = info.packageName, name = info.name?.ifBlank { null } ?: info.packageName, iconUrl = info.iconUrl, origin = o, info = info)
                else inspect(o, info)
                begin(d)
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

    /** GitHub and plain links don't say which app they hold, so the APK itself is read. */
    private suspend fun inspect(o: Origin, info: SourceInfo): Draft = withContext(Dispatchers.IO) {
        val repo = o.url.substringAfterLast('/')
        val asset = if (o.type == "github") bestAsset(info.assets.map { it.name }, repo)?.let { n -> info.assets.first { it.name == n } } ?: throw Problem("The newest release of that repository has no APK file.") else null
        val file = File(context.cacheDir, "look.apk")
        try {
            val c = open(asset?.url ?: o.url)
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
            val p = context.archive(file.path) ?: throw Problem("The file behind this link is not an Android app.")
            val a = p.applicationInfo!!.apply { sourceDir = file.path; publicSourceDir = file.path }
            val pm = context.packageManager
            val icon = runCatching { ByteArrayOutputStream().also { a.loadIcon(pm).whole(256).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray() }.getOrNull()
            val label = runCatching { a.loadLabel(pm).toString() }.getOrNull()?.takeIf { it.isNotBlank() && it != p.packageName }
            Draft(pkg = p.packageName, name = label ?: info.name ?: p.packageName, iconFile = icon, origin = o.copy(pattern = asset?.let { assetPattern(it.name) }), info = info.copy(latest = info.latest ?: p.versionName))
        } catch (e: IOException) {
            throw Problem("The file could not be downloaded.")
        } finally {
            file.delete()
        }
    }

    // ---- choosing ----

    private fun draft(change: (Draft) -> Draft) = ui.update { u -> if (u.saving || u.saved != null) u else u.copy(draft = u.draft?.let(change), saveProblem = null) }

    /** Null builds the app as it is. */
    fun source(s: PatchSource?) = draft { d -> if (d.source?.id == s?.id) d else d.copy(source = s, own = 0, pin = null, chosen = emptyMap()).let { it.copy(chosen = recommended(it, s, ui.value.lists)) } }
    fun toggle(p: Patch) = draft { d -> d.copy(chosen = if (p.name in d.chosen) d.chosen - p.name else d.chosen + (p.name to NONE)) }
    fun all(patches: List<Patch>) = draft { d -> d.copy(chosen = d.chosen + patches.associate { it.name to (d.chosen[it.name] ?: NONE) }) }
    fun recommended() = draft { d -> d.copy(chosen = recommended(d, d.source, ui.value.lists)) }
    fun none() = draft { it.copy(chosen = emptyMap()) }
    fun rename(name: String) = draft { it.copy(rename = name.take(60)) }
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
        val d = ui.value.draft ?: return
        if (ui.value.saving) return
        val apps = model.ui.value.snapshot?.config?.apps.orEmpty()
        val extra = if (d.companion) missingCompanion(d.tool, d.chosen.keys, apps) else null
        model.viewModelScope.launch {
            ui.update { it.copy(saving = true, saveProblem = null) }
            try {
                val done = model.change("relevance: ${if (d.id == null) "add" else "update"} ${d.title}") { c, _ -> save(c, d, extra) }
                ui.update { it.copy(saving = false, saved = done.build.last()) }
            } catch (e: Problem) {
                ui.update { it.copy(saving = false, saveProblem = e.message) }
            }
        }
    }

    private companion object {
        val NONE = JsonObject(emptyMap())
    }
}
