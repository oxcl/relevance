package pw.digga.relevance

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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import pw.digga.relevance.data.AppState
import pw.digga.relevance.data.Change
import pw.digga.relevance.data.Config
import pw.digga.relevance.data.GitHub
import pw.digga.relevance.data.Hosts
import pw.digga.relevance.data.Item
import pw.digga.relevance.data.Kind
import pw.digga.relevance.data.Prefs
import pw.digga.relevance.data.Problem
import pw.digga.relevance.data.Release
import pw.digga.relevance.data.Run
import pw.digga.relevance.data.SignIn
import pw.digga.relevance.data.Snapshot
import pw.digga.relevance.data.Step
import pw.digga.relevance.data.json
import pw.digga.relevance.data.remove
import pw.digga.relevance.data.repoFrom
import pw.digga.relevance.install.Installs
import pw.digga.relevance.install.Progress
import pw.digga.relevance.install.items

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
)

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

    /** Apps also come and go through F-Droid, the website and Android's settings. */
    private val packages = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = look()
    }

    init {
        val snap = prefs.snapshot
        ui.value = Ui(prefs.repo, prefs.login, prefs.avatar, snap, snap?.let(app::items).orEmpty(), autoUpdate = prefs.autoUpdate, notify = prefs.notify)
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
        val may = runCatching { hub.canEdit(repo) }.getOrNull() ?: return
        ui.update { if (it.repo == repo) it.copy(canEdit = may) else it }
    }

    /** Follows running builds while the app is on the screen. Needs a sign-in, because GitHub limits anonymous requests. */
    private fun watch(expect: String? = null) {
        val repo = ui.value.repo ?: return
        if (!hub.signedIn) return
        watching?.cancel()
        watching = viewModelScope.launch {
            var waiting = if (expect != null) 12 else 0
            while (visible) {
                val before = ui.value.running
                try {
                    val now = hub.builds(repo).filter { it.running && it.appId != null }.associateBy { it.appId!! }
                    val steps = now.mapValues { (_, r) -> hub.steps(repo, r.id) }
                    if (expect in now) waiting = 0
                    val keep = if (waiting > 0 && expect != null && expect !in now) before.filterKeys { it == expect } else emptyMap()
                    ui.update { it.copy(running = now + keep, steps = steps) }
                    if (before.keys.any { it !in now && it !in keep }) {
                        val s = hub.store(repo)
                        prefs.snapshot = s
                        ui.update { it.copy(snapshot = s, items = app.items(s)) }
                    }
                    if (now.isEmpty() && waiting <= 0) return@launch
                } catch (e: Problem) {
                    ui.update { it.copy(error = e.message) }
                    if (e.code == 401) return@launch
                }
                waiting--
                delay(5000)
            }
        }
    }

    fun build(item: Item) = build(listOf(item.app.id))

    private fun build(ids: List<String>) {
        val repo = ui.value.repo ?: return
        viewModelScope.launch {
            ui.update { it.copy(running = it.running + ids.associateWith { Run(0, status = "queued") }) }
            for (id in ids) try {
                hub.build(repo, id)
            } catch (e: Problem) {
                ui.update { it.copy(running = it.running - id, message = e.message) }
            }
            watch(expect = ids.lastOrNull { it in ui.value.running })
        }
    }

    /** Saves a change of the store, shows it at once, and starts the builds it needs. */
    suspend fun change(message: String, edit: (JsonObject, List<String>) -> Change): Change {
        val repo = ui.value.repo ?: throw Problem("No store is open.")
        val done = hub.change(repo, message, edit)
        val config = json.decodeFromJsonElement(Config.serializer(), done.config)
        val before = ui.value.snapshot
        val s = Snapshot(repo, config, config.apps.associate { it.id to (before?.states?.get(it.id) ?: AppState(it.id)) }, System.currentTimeMillis())
        prefs.snapshot = s
        ui.update { it.copy(snapshot = s, items = app.items(s)) }
        if (done.build.isNotEmpty()) build(done.build)
        return done
    }

    fun remove(item: Item) = viewModelScope.launch {
        val id = item.app.id
        try {
            change("relevance: remove $id") { c, files -> remove(c, id, files.filter { it == ".relevance/state/$id.json" || it.startsWith(".relevance/apps/$id/") }) }
            say("${item.app.title} is no longer in your store.")
            hub.publish(ui.value.repo ?: return@launch)
        } catch (e: Problem) {
            say(e.message!!)
        }
    }

    // ---- installing ----

    fun install(item: Item, release: Release? = item.state.current) = release?.let { Installs.start(app, item.app.id, it.tag) }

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
                ui.update { it.copy(repo = repo, snapshot = s, items = app.items(s), stores = null, running = emptyMap(), canEdit = null) }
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
        ui.update { it.copy(repo = null, snapshot = null, items = emptyList(), running = emptyMap(), error = null, canEdit = null) }
        if (hub.signedIn) findStores()
    }

    fun signIn(context: Context) {
        val secret = ByteArray(32).also { SecureRandom().nextBytes(it) }.url()
        prefs.verifier = secret
        val challenge = MessageDigest.getInstance("SHA-256").digest(secret.toByteArray()).url()
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("${Hosts.site}/api/auth/login?challenge=$challenge")))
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

    private fun findStores() {
        viewModelScope.launch {
            ui.update { it.copy(loading = true) }
            try {
                val found = hub.stores().map { it.full_name }
                if (found.size == 1) choose(found[0])
                else ui.update { it.copy(stores = found, error = if (found.isEmpty()) "Your account has no store yet. Create one at relevance.digga.pw." else null) }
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
        ui.update { it.copy(login = null, avatar = null, running = emptyMap(), stores = null, canEdit = null) }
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
