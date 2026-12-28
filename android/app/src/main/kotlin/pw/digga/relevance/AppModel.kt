package pw.digga.relevance

import pw.digga.relevance.data.App
import pw.digga.relevance.data.BUILTIN
import pw.digga.relevance.data.Choices
import pw.digga.relevance.data.Origin
import pw.digga.relevance.data.Tried
import pw.digga.relevance.data.choices
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.util.Base64
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import pw.digga.relevance.data.AppState
import pw.digga.relevance.data.Change
import pw.digga.relevance.data.Companion
import pw.digga.relevance.data.Config
import pw.digga.relevance.data.GitHub
import pw.digga.relevance.data.Hosts
import pw.digga.relevance.data.Item
import pw.digga.relevance.data.Kind
import pw.digga.relevance.data.PUBLISH
import pw.digga.relevance.data.PatchSource
import pw.digga.relevance.data.Prefs
import pw.digga.relevance.data.Problem
import pw.digga.relevance.data.Release
import pw.digga.relevance.data.Repo
import pw.digga.relevance.data.Run
import pw.digga.relevance.data.SignIn
import pw.digga.relevance.data.SigningKey
import pw.digga.relevance.data.Snapshot
import pw.digga.relevance.data.Step
import pw.digga.relevance.data.addCompanion
import pw.digga.relevance.data.addSource
import pw.digga.relevance.data.compareVersions
import pw.digga.relevance.data.json
import pw.digga.relevance.data.newStore
import pw.digga.relevance.data.print
import pw.digga.relevance.data.remove
import pw.digga.relevance.data.removeSource
import pw.digga.relevance.data.repoFrom
import pw.digga.relevance.data.set
import pw.digga.relevance.data.setApp
import pw.digga.relevance.data.settled
import pw.digga.relevance.data.signing
import pw.digga.relevance.data.slug
import pw.digga.relevance.install.Installs
import pw.digga.relevance.install.Progress
import pw.digga.relevance.install.items
import pw.digga.relevance.ui.Builds
import pw.digga.relevance.ui.New
import pw.digga.relevance.ui.copy

data class Ui(
    val repo: String? = null,
    val login: String? = null,
    val avatar: String? = null,
    val snapshot: Snapshot? = null,
    val items: List<Item> = emptyList(),
    /** Builds that run right now, by app */
    val running: Map<String, Run> = emptyMap(),
    val steps: Map<String, List<Step>> = emptyMap(),
    val loading: Boolean = false,
    val signingIn: Boolean = false,
    val error: String? = null,
    /** Several stores to choose from after a sign-in */
    val stores: List<String>? = null,
    val autoUpdate: Boolean = true,
    val notify: Boolean = true,
    /** Tag of a newer version of this app */
    val own: String? = null,
    val message: String? = null,
    /** May the account change this store? null until GitHub has said so. */
    val canEdit: Boolean? = null,
    val private: Boolean = false,
    /** null follows the phone */
    val dark: Boolean? = null,
    /** What is being done right now, for buttons that wait for it */
    val busy: Set<String> = emptySet(),
    /** Installs that wait until the user has agreed to installing from a store at all */
    val agree: List<Pair<String, String>> = emptyList(),
    val site: String = Hosts.site,
    val siteProblem: String? = null,
)

/** A new store that is being made. `step` is under way, everything before it is done. */
data class Making(val step: Int = 0, val notes: Map<Int, String> = emptyMap(), val problem: String? = null, val done: Boolean = false, val repo: String? = null)

/** A signing key that isn't used yet. `saved`: the user has a copy of it. */
data class NewKey(val key: SigningKey? = null, val busy: Boolean = false, val saved: Boolean = false)

class AppModel(private val app: Application) : AndroidViewModel(app) {
    private val prefs = Prefs(app)
    var hub = GitHub(prefs.token)
        private set
    val ui = MutableStateFlow(Ui())
    private var loading: Job? = null
    private var watching: Job? = null
    private var visible = false

    val token get() = prefs.token
    val plan = Plan(app, this)
    val look = Looks(app, this)

    /** Apps also come and go through F-Droid, the website and Android's settings. */
    private val packages = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = look()
    }

    init {
        prefs.site?.let { Hosts.site = it }
        val snap = prefs.snapshot
        ui.value = Ui(prefs.repo, prefs.login, prefs.avatar, snap, snap?.let(app::items).orEmpty(), autoUpdate = prefs.autoUpdate, notify = prefs.notify, dark = prefs.dark)
        viewModelScope.launch { Installs.changes.drop(1).collect { look() } }
        val f = IntentFilter().apply { addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REMOVED); addAction(Intent.ACTION_PACKAGE_REPLACED); addDataScheme("package") }
        ContextCompat.registerReceiver(app, packages, f, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onCleared() = app.unregisterReceiver(packages)

    /** Reads again what is installed on the phone. */
    private fun look() = ui.update { u -> u.copy(items = u.snapshot?.let(app::items).orEmpty()) }

    fun shown() {
        visible = true
        look()
        // the app was away while an install was waiting for the user's answer
        if (System.currentTimeMillis() - (ui.value.snapshot?.at ?: 0) > 60_000) refresh() else watch()
    }

    fun hidden() {
        visible = false
        watching?.cancel()
    }

    fun refresh() {
        val repo = ui.value.repo ?: return
        if (loading?.isActive == true) return
        loading = viewModelScope.launch {
            ui.update { it.copy(loading = true, error = null) }
            try {
                val s = hub.store(repo)
                if (ui.value.repo != repo) return@launch
                prefs.snapshot = s
                ui.update { it.copy(snapshot = s, items = app.items(s)) }
                lookForSelf()
                lookForRights(repo)
            } catch (e: Problem) {
                ui.update { it.copy(error = e.message) }
            } finally {
                ui.update { it.copy(loading = false) }
            }
            watch()
        }
    }

    private suspend fun lookForSelf() = runCatching { hub.newerSelf() }.getOrNull()?.let { tag -> ui.update { it.copy(own = tag) } }

    private suspend fun lookForRights(repo: String) {
        val r = if (hub.signedIn) runCatching { hub.about(repo) }.getOrNull() ?: return else null
        ui.update { if (it.repo == repo) it.copy(canEdit = r?.permissions?.push == true, private = r?.private == true) else it }
    }

    /** Follows running builds while the app is on the screen. Needs a sign-in, because GitHub limits anonymous requests. */
    private fun watch(expect: String? = null) {
        val repo = ui.value.repo ?: return
        if (!hub.signedIn) return
        watching?.cancel()
        watching = viewModelScope.launch {
            var waiting = if (expect != null) 12 else 0
            var said: String? = null
            while (visible) {
                val before = ui.value.running
                try {
                    val now = hub.builds(repo).filter { it.running && it.appId != null }.associateBy { it.appId!! }
                    val steps = now.mapValues { (_, r) -> hub.steps(repo, r.id) }
                    if (expect in now) waiting = 0
                    val keep = if (waiting > 0 && expect != null && expect !in now) before.filterKeys { it == expect } else emptyMap()
                    // it works again, so what went wrong a moment ago is over
                    ui.update { it.copy(running = now + keep, steps = steps, error = it.error.takeIf { e -> e != said }) }
                    said = null
                    if (before.keys.any { it !in now && it !in keep }) {
                        val s = hub.store(repo)
                        prefs.snapshot = s
                        ui.update { it.copy(snapshot = s, items = app.items(s)) }
                    }
                    if (now.isEmpty() && waiting <= 0) return@launch
                } catch (e: Problem) {
                    said = e.message
                    // nobody follows the build any more, so it must not look as if it went on
                    ui.update { if (e.code == 401) it.copy(error = said, running = emptyMap(), steps = emptyMap()) else it.copy(error = said) }
                    if (e.code == 401) return@launch
                }
                waiting--
                delay(5000)
            }
        }
    }

    fun build(item: Item) = build(listOf(item.app.id))

    /** What else a failed app could be built from */
    suspend fun choices(app: App, tried: List<Tried>): Choices = coroutineScope {
        val repo = ui.value.repo ?: throw Problem("No store is open.")
        val source = (BUILTIN + ui.value.snapshot?.config?.patchSources.orEmpty()).run { find { it.id == app.patchSourceId } ?: find { it.tool == app.tool } }
        // without the list of patches there is still something to choose from
        val index = async { if (source == null || app.tool == "lspatch") null else try { hub.index(repo, source) } catch (e: Problem) { null } }
        val s = app.source ?: throw Problem("This app has no source.")
        choices(app, hub.source(Origin(s.type, s.url, s.assetPattern, s.prerelease), dates = true), index.await(), tried)
    }

    /** Builds an app from this version, and stays with it. */
    fun build(item: Item, version: String) = act("version") {
        change("relevance: try ${item.app.id} $version") { c, _ -> setApp(c, item.app.id, "pin", JsonPrimitive(version)).let { Change(it.config, listOf(item.app.id)) } }
    }

    private fun build(ids: List<String>) {
        val repo = ui.value.repo ?: return
        viewModelScope.launch {
            ui.update { it.copy(running = it.running + ids.associateWith { Run(0, status = "queued") }) }
            for (id in ids) try {
                // a store that was made a while ago gets the newest build engine first
                if (engine(repo).isNotEmpty()) change("relevance: update build engine") { c, _ -> Change(c) }
                hub.build(repo, id)
            } catch (e: Problem) {
                ui.update { it.copy(running = it.running - id, message = e.message) }
            }
            watch(expect = ids.lastOrNull { it in ui.value.running })
        }
    }

    /** The store whose build engine was the newest one, and when that was looked up */
    private var current: String? = null
        set(v) { field = v; lookedAt = android.os.SystemClock.elapsedRealtime() }
    private var lookedAt = 0L

    /** The files of a newer build engine, when the store still has an old one. The website does the same. */
    private suspend fun engine(repo: String): Map<String, ByteArray?> {
        if (current == repo && android.os.SystemClock.elapsedRealtime() - lookedAt < 5 * 60_000) return emptyMap()
        val have = hub.file(repo, ".relevance/engine.version")?.trim()
        // without the website the old engine does it too
        val newest = runCatching { hub.server().engineVersion }.getOrNull()?.ifBlank { null } ?: return emptyMap()
        if (have != null && compareVersions(have, newest) >= 0) {
            current = repo
            return emptyMap()
        }
        return runCatching { hub.engine(repo) }.getOrNull()?.files.orEmpty().mapValues { it.value.toByteArray() }
    }

    /** Saves a change of the store, shows it at once, and starts the builds it needs. */
    suspend fun change(message: String, edit: (JsonObject, List<String>) -> Change): Change {
        val repo = ui.value.repo ?: throw Problem("No store is open.")
        val engine = engine(repo)
        val done = hub.change(repo, message) { c, files -> edit(c, files).let { if (engine.isEmpty()) it else Change(it.config, it.build, it.files + engine, it.copies, it.id) } }
        if (engine.isNotEmpty()) current = repo
        val config = json.decodeFromJsonElement(Config.serializer(), done.config)
        val before = ui.value.snapshot
        val s = Snapshot(repo, config, config.apps.associate { it.id to (before?.states?.get(it.id) ?: AppState(it.id)) }, System.currentTimeMillis())
        prefs.snapshot = s
        ui.update { it.copy(snapshot = s, items = app.items(s)) }
        if (done.build.isNotEmpty()) build(done.build)
        return done
    }

    /** Does something that takes a moment. `key` marks the button that started it. */
    fun act(key: String, done: String? = null, work: suspend (repo: String) -> Unit) {
        val repo = ui.value.repo ?: return
        if (key in ui.value.busy) return
        viewModelScope.launch {
            ui.update { it.copy(busy = it.busy + key) }
            try {
                work(repo)
                if (done != null) say(done)
            } catch (e: Problem) {
                say(e.message!!)
            } finally {
                ui.update { it.copy(busy = it.busy - key) }
            }
        }
    }

    fun remove(item: Item, releases: Boolean) = act("remove", "${item.app.title} is no longer in your store.") { repo ->
        val id = item.app.id
        change("relevance: remove $id") { c, files -> remove(c, id, files.filter { it == ".relevance/state/$id.json" || it.startsWith(".relevance/apps/$id/") }) }
        if (releases) hub.deleteReleases(repo, id, ui.value.items.map { it.app.id })
        hub.publish(repo)
    }

    fun enable(item: Item, on: Boolean) = act("enable") { change("relevance: ${if (on) "enable" else "disable"} ${item.app.id}") { c, _ -> setApp(c, item.app.id, "enabled", JsonPrimitive(on)) } }

    /** Looks for new versions of one app, or of all. */
    fun check(item: Item? = null) = act("check", if (item == null) "GitHub is looking for updates of all apps." else "GitHub is looking for a new version of ${item.app.title}.") { hub.check(it, item?.app?.id.orEmpty()) }

    fun publish() = act("publish", "Your store is being published again.") { hub.publish(it) }

    /** Puts the notice about an app away. `trust`: the key of the next download is the right one, and it is built now. */
    fun settle(item: Item, trust: Boolean = false) = act("settle") { repo ->
        val id = item.app.id
        val path = ".relevance/state/$id.json"
        val state = json.decodeFromString<JsonObject>(hub.file(repo, path) ?: return@act)
        val next = settled(state, trust)
        change("relevance: ${if (trust) "trust a new signing key" else "dismiss notice"} for $id") { c, _ -> Change(c, files = mapOf(path to print(next).toByteArray())) }
        ui.value.snapshot?.let { s -> show(s.copy(states = s.states + (id to json.decodeFromJsonElement(AppState.serializer(), next)))) }
        if (trust) build(item)
    }

    private fun show(s: Snapshot) {
        prefs.snapshot = s
        ui.update { it.copy(snapshot = s, items = app.items(s)) }
    }

    fun companion(c: Companion) = act("companion", "${c.name} is being built. Install it on your phone too.") { change("relevance: add ${c.name}") { config, _ -> addCompanion(config, c) } }

    // ---- lists of patches ----

    fun addSource(name: String, tool: String, url: String, done: () -> Unit) = act("source", "Added. GitHub reads its patches now, which takes a few minutes.") { repo ->
        val s = PatchSource("${slug(name)}-${System.currentTimeMillis().toString(36).takeLast(4)}", tool, name.trim(), url = url.trim())
        change("relevance: add patch source ${s.name}") { c, _ -> addSource(c, s) }
        plan.forget()
        done()
        hub.check(repo)
    }

    fun removeSource(s: PatchSource) = act("source") { change("relevance: remove patch source ${s.name}") { c, _ -> removeSource(c, s.id) }; plan.forget() }

    // ---- settings of the store ----

    fun saveStore(title: String, description: String, domain: String) = act("store", "Saved. The store is published again in a few minutes.") { repo ->
        val name = domain.trim().removePrefix("https://").removePrefix("http://").trimEnd('/')
        change("relevance: update store settings") { c, _ ->
            val next = c.set("settings/store/title", JsonPrimitive(title.trim())).set("settings/store/description", JsonPrimitive(description.trim())).set("settings/store/domain", name.ifEmpty { null }?.let(::JsonPrimitive))
            Change(next, files = if (name.isEmpty()) emptyMap() else mapOf("CNAME" to "$name\n".toByteArray()))
        }
        if (name.isNotEmpty()) runCatching { hub.domain(repo, name) }
        hub.publish(repo)
    }

    /** Which ways the store uses to tell its owner about problems. Mail needs the server's word for the address first. */
    fun tell(way: String, on: Boolean) = act("tell:$way") { repo ->
        val mail = if (way == "email" && on && ui.value.snapshot?.config?.settings?.emailToken == null) hub.email(repo) else null
        change("relevance: ${if (on) "enable" else "disable"} $way notifications") { c, _ ->
            var next = c.set("settings/notifications/$way", JsonPrimitive(on))
            if (mail != null) next = next.set("settings/emailToken", JsonPrimitive(mail.token)).set("settings/emailHint", JsonPrimitive(mail.hint))
            Change(next)
        }
        if (mail != null) say("Mails go to ${mail.hint}")
    }

    fun replaceKey(key: SigningKey, done: () -> Unit) = act("key", "New builds are signed with the new key.") { repo ->
        store(repo, key)
        change("relevance: replace signing key") { c, _ -> Change(signing(c, key), files = mapOf(".relevance/signing-cert.pem" to key.pem.toByteArray())) }
        done()
    }

    private suspend fun store(repo: String, key: SigningKey) {
        hub.secret(repo, "RELEVANCE_KEYSTORE", Base64.encodeToString(key.file, Base64.NO_WRAP))
        hub.secret(repo, "RELEVANCE_KEYSTORE_PASSWORD", key.password)
    }

    /** Writes into a file the user has chosen. */
    fun write(key: String, to: Uri, work: suspend (java.io.OutputStream) -> Unit) = act(key, "Saved.") {
        withContext(Dispatchers.IO) { app.contentResolver.openOutputStream(to)?.use { work(it) } ?: throw Problem("The file can't be written.") }
    }

    /** Ends the account: Relevance loses its access to GitHub everywhere. The store itself stays. */
    fun revoke() {
        viewModelScope.launch {
            hub.revoke()
            signOut()
            leave()
            say("Relevance has no access to your GitHub account any more. Your store there is untouched.")
        }
    }

    // ---- a new store ----

    val making = MutableStateFlow<Making?>(null)
    val key = MutableStateFlow(NewKey())
    private var again: (() -> Unit)? = null

    fun makeKey() {
        if (key.value.busy) return
        key.value = NewKey(busy = true)
        viewModelScope.launch { key.value = NewKey(withContext(Dispatchers.Default) { SigningKey.make(ui.value.login ?: "Someone") }) }
    }
    fun useKey(k: SigningKey) { key.value = NewKey(k, saved = true) }
    fun keySaved() = key.update { it.copy(saved = true) }
    fun dropKey() { key.value = NewKey() }

    fun forgetMaking() { making.value = null }
    fun retryMaking() { again?.invoke() }

    fun create(name: String, existing: Repo?, private: Boolean, key: SigningKey) {
        if ("create" in ui.value.busy) return
        again = { create(name, existing, private, key) }
        viewModelScope.launch {
            ui.update { it.copy(busy = it.busy + "create") }
            making.value = Making(repo = existing?.full_name ?: "${ui.value.login}/$name")
            try {
                val repo = plant(name, existing, private, key) { step, note -> making.update { m -> m?.copy(step = step, notes = if (note != null) m.notes + (step to note) else m.notes) } }
                making.update { it?.copy(repo = repo, done = true) }
                dropKey()
            } catch (e: Problem) {
                making.update { it?.copy(problem = e.message) }
            } finally {
                ui.update { it.copy(busy = it.busy - "create") }
            }
        }
    }

    /**
     * Makes a repository ready to build and publish. `told` hears which step is under way, and with what result.
     * Everything can be done twice, so that a second try picks up where the first one ended.
     */
    private suspend fun plant(name: String, existing: Repo?, private: Boolean, key: SigningKey, told: (Int, String?) -> Unit): String {
        val me = hub.me()
        told(0, null)
        val repo = existing ?: hub.repositories().find { it.full_name.equals("${me.login}/$name", true) } ?: hub.create(name, private)
        val full = repo.full_name
        if (repo.private != private) hub.visibility(full, private)
        runCatching { hub.mark(full) }
        told(1, null)
        if (existing == null) delay(1500) // GitHub needs a moment before the first commit is there
        val engine = hub.engine(full)
        val mail = runCatching { if (hub.server().email) hub.email(full) else null }.getOrNull()
        hub.change(full, "relevance: set up repository", fresh = true) { c, files ->
            var next = if ("apps" in c) c.set("settings/relevanceUrl", JsonPrimitive(Hosts.site)) else newStore(me.login, me.name?.ifBlank { null } ?: me.login, Hosts.site)
            if (mail != null && "apps" !in c) next = next.set("settings/emailToken", JsonPrimitive(mail.token)).set("settings/emailHint", JsonPrimitive(mail.hint))
            val texts = engine.files + (".relevance/signing-cert.pem" to key.pem) + if (existing == null || "README.md" !in files) mapOf("README.md" to engine.readme) else emptyMap()
            Change(signing(next, key), files = texts.mapValues { it.value.toByteArray() })
        }
        told(2, null)
        store(full, key)
        told(3, null)
        val pages = try {
            hub.pages(full)
        } catch (e: Problem) {
            told(3, if (private) "GitHub Pages needs a public repository on free plans. In this app the store works anyway." else e.message)
            null
        }?.trimEnd('/')
        told(4, null)
        delay(1500)
        if (pages == null) return full
        hub.publish(full)
        val since = System.currentTimeMillis()
        while (System.currentTimeMillis() - since < 8 * 60_000) {
            delay(5000)
            val run = hub.runs(full, PUBLISH, 1).firstOrNull()
            if (run != null && !run.running && run.conclusion != "success") throw Problem("GitHub couldn't publish the store. You can publish it again later, under Builds.")
            if (run != null && !run.running && hub.fdroidAnswers(pages)) return full
        }
        throw Problem("GitHub is still publishing. That can take a few minutes for a new repository.")
    }

    // ---- installing ----

    fun install(item: Item, release: Release? = item.state.current) {
        val tag = release?.tag ?: return
        if (prefs.agreed) Installs.start(app, item.app.id, tag) else ui.update { it.copy(agree = it.agree + (item.app.id to tag)) }
    }

    /** The answer to the question before the first install. */
    fun agree(yes: Boolean) {
        val waiting = ui.value.agree
        ui.update { it.copy(agree = emptyList()) }
        if (!yes) return
        prefs.agreed = true
        waiting.forEach { (id, tag) -> Installs.start(app, id, tag) }
    }

    /** Uses another Relevance server, or the usual one when [address] is empty. Access to GitHub was given to the old one, so it ends. */
    fun server(address: String) {
        val new = address.trim().trimEnd('/').ifEmpty { Hosts.SITE }.let { if ("://" in it) it else "https://$it" }
        if (new == Hosts.site || "site" in ui.value.busy) return
        viewModelScope.launch {
            ui.update { it.copy(busy = it.busy + "site", siteProblem = null) }
            try {
                if (!hub.serves(new)) throw Problem("")
                val had = ui.value.login != null
                if (had) signOut()
                Hosts.site = new
                prefs.site = new.takeIf { it != Hosts.SITE }
                current = null
                ui.update { it.copy(site = new) }
                say(if (had) "The server is changed. Sign in again to go on." else "The server is changed.")
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                ui.update { it.copy(siteProblem = "There is no Relevance server at $new.") }
            } finally {
                ui.update { it.copy(busy = it.busy - "site") }
            }
        }
    }

    fun updateAll() = ui.value.items.filter { it.kind == Kind.UPDATE && Installs.state.value[it.app.id].let { p -> p == null || p is Progress.Failed } }.forEach { install(it) }

    fun updateSelf() = ui.value.own?.let { Installs.start(app, Installs.SELF, it) }

    // ---- store and account ----

    fun choose(input: String) {
        val repo = repoFrom(input)
        if (repo == null) {
            ui.update { it.copy(error = "Enter the address of your store page, or the repository as owner/name.") }
            return
        }
        viewModelScope.launch {
            ui.update { it.copy(loading = true, error = null) }
            try {
                val s = hub.store(repo)
                prefs.repo = repo
                prefs.told = emptySet()
                prefs.snapshot = s
                ui.update { it.copy(repo = repo, snapshot = s, items = app.items(s), stores = null, running = emptyMap(), canEdit = null, private = false) }
                plan.forget()
                watch()
                lookForSelf()
                lookForRights(repo)
            } catch (e: Problem) {
                ui.update { it.copy(error = e.message) }
            } finally {
                ui.update { it.copy(loading = false) }
            }
        }
    }

    fun leave() {
        watching?.cancel()
        prefs.repo = null
        prefs.snapshot = null
        ui.update { it.copy(repo = null, snapshot = null, items = emptyList(), running = emptyMap(), error = null, canEdit = null, private = false) }
        // left on purpose, so the only store there is isn't opened again by itself
        if (hub.signedIn) findStores(open = false)
    }

    fun signIn(context: Context) {
        val secret = ByteArray(32).also { SecureRandom().nextBytes(it) }.url()
        prefs.verifier = secret
        val challenge = MessageDigest.getInstance("SHA-256").digest(secret.toByteArray()).url()
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("${Hosts.site}/api/auth/login?challenge=$challenge"))) }.onFailure { say("Signing in needs a browser on this phone.") }
    }

    private fun ByteArray.url() = Base64.encodeToString(this, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

    fun opened(uri: Uri) {
        when (uri.host) {
            "auth" -> finish(uri.getQueryParameter("code") ?: return, uri.getQueryParameter("seal") ?: return)
            // a link must not silently replace the store that is in use
            "store" -> if (ui.value.repo == null) choose(uri.toString()) else ui.update { it.copy(message = "You already use a store. Leave it in the settings to open another.") }
        }
    }

    private fun finish(code: String, seal: String) {
        val verifier = prefs.verifier ?: return
        prefs.verifier = null
        viewModelScope.launch {
            ui.update { it.copy(signingIn = true, error = null) }
            try {
                signedIn(SignIn.finish(code, seal, verifier))
            } catch (e: Problem) {
                ui.update { it.copy(error = e.message, message = if (it.repo != null) e.message else null) }
            } finally {
                ui.update { it.copy(signingIn = false) }
            }
        }
    }

    suspend fun signedIn(token: String) {
        val next = GitHub(token)
        val me = next.me()
        prefs.token = token
        prefs.login = me.login
        prefs.avatar = me.avatar_url
        hub = next
        ui.update { it.copy(login = me.login, avatar = me.avatar_url) }
        if (ui.value.repo == null) findStores() else refresh()
    }

    private fun findStores(open: Boolean = true) {
        viewModelScope.launch {
            ui.update { it.copy(loading = true) }
            try {
                val found = hub.stores().map { it.full_name }
                if (found.size == 1 && open) choose(found[0]) else ui.update { it.copy(stores = found) }
            } catch (e: Problem) {
                ui.update { it.copy(error = e.message) }
            } finally {
                ui.update { it.copy(loading = false) }
            }
        }
    }

    fun signOut() {
        watching?.cancel()
        prefs.token = null
        prefs.login = null
        prefs.avatar = null
        hub = GitHub(null)
        ui.update { it.copy(login = null, avatar = null, running = emptyMap(), stores = null, canEdit = null, private = false) }
    }

    fun dark(on: Boolean?) {
        prefs.dark = on
        ui.update { it.copy(dark = on) }
    }

    fun autoUpdate(on: Boolean) {
        prefs.autoUpdate = on
        ui.update { it.copy(autoUpdate = on) }
    }

    fun notify(on: Boolean) {
        prefs.notify = on
        ui.update { it.copy(notify = on) }
    }

    /** Android's question is closed. A yes brings an answer once the app is installed, a no brings one at once. */
    fun answered() {
        val open = Installs.state.value.filterValues { it is Progress.Confirm }
        for ((id, question) in open) {
            Installs.set(id, Progress.Installing)
            viewModelScope.launch {
                delay(90_000)
                if (Installs.state.value[id] == Progress.Installing) Installs.set(id, question)
            }
        }
    }

    fun cancel(id: String) = Installs.cancel(app, id)
    fun dismiss(id: String) = Installs.set(id, null)
    fun say(text: String) = ui.update { it.copy(message = text) }
    fun read() = ui.update { it.copy(message = null) }
}
