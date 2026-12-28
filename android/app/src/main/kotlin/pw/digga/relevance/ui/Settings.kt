package pw.digga.relevance.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pw.digga.relevance.AppModel
import pw.digga.relevance.At
import pw.digga.relevance.BuildConfig
import pw.digga.relevance.R
import pw.digga.relevance.Saved
import pw.digga.relevance.Ui
import pw.digga.relevance.data.Build
import pw.digga.relevance.data.GitHub
import pw.digga.relevance.data.Hosts
import pw.digga.relevance.data.Patch
import pw.digga.relevance.data.Problem
import pw.digga.relevance.data.Signing
import pw.digga.relevance.data.SigningKey
import pw.digga.relevance.data.Tell
import pw.digga.relevance.data.fdroidUrl

@Composable
fun Settings(ui: Ui, model: AppModel, onBack: () -> Unit, go: (String) -> Unit, onLink: (String) -> Unit) {
    val c = C
    val context = LocalContext.current
    val edit = ui.login != null && ui.canEdit != false
    val config = ui.snapshot?.config
    Page("Settings", null, onBack) {
        Card {
            Text("Store", Modifier.padding(horizontal = 6.dp), style = T.name, color = c.ink)
            Text(ui.repo.orEmpty(), Modifier.padding(horizontal = 6.dp), color = c.text2)
            Spacer(Modifier.height(6.dp))
            Line(R.drawable.ic_storefront, "Store page and F-Droid", more = config?.settings?.store?.title) { go(At.STORE) }
            Line(R.drawable.ic_extension, "Patch lists") { go(At.LISTS) }
            if (ui.login != null) Line(R.drawable.ic_build, "Builds") { go(At.BUILDS) }
            if (edit) Line(R.drawable.ic_stars, "Write a patch with an agent") { go(At.AGENT) }
            if (edit) Line(R.drawable.ic_mail, "How the store tells you about problems") { go(At.NOTICES) }
            if (edit) Line(R.drawable.ic_key, "Signing key") { go(At.KEY) }
            Line(R.drawable.ic_swap, "Use another store") { model.leave() }
        }
        Card {
            Text("This phone", Modifier.padding(horizontal = 6.dp), style = T.name, color = c.ink)
            Toggle("Update apps by itself", if (android.os.Build.VERSION.SDK_INT >= 31) "On Wi-Fi, for apps you installed with Relevance" else "Needs Android 12. On this phone you confirm each update.", ui.autoUpdate, set = model::autoUpdate)
            Toggle("Tell me about updates and problems", null, ui.notify, set = model::notify)
            Text("Colors", Modifier.padding(start = 6.dp, top = 8.dp, bottom = 8.dp), style = T.strong)
            Choice(listOf("Like the phone", "Light", "Dark"), when (ui.dark) { null -> 0; false -> 1; true -> 2 }) { model.dark(listOf(null, false, true)[it]) }
        }
        Card {
            if (ui.login != null) {
                Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    AsyncImage(ui.avatar, null, Modifier.size(44.dp).clip(CircleShape).background(c.container))
                    Column(Modifier.weight(1f)) {
                        Text(ui.login, style = T.name, color = c.ink)
                        Text("Signed in with GitHub", style = T.small, color = c.muted)
                    }
                    Pill("Sign out", model::signOut, tone = Tone.QUIET)
                }
                Sure(R.drawable.ic_delete, "Delete your Relevance account", "Relevance keeps nothing about you. This signs you out everywhere and takes its access to GitHub away. ${ui.repo.orEmpty()} stays as it is, and your apps keep building.", "Delete it") { model.revoke() }
            } else {
                Text("GitHub", style = T.name, color = c.ink)
                Text("Sign in to start builds and watch them, and to use a private store.", color = c.text2)
                Pill("Sign in with GitHub", { model.signIn(context) }, Modifier.padding(top = 12.dp).fillMaxWidth(), icon = R.drawable.ic_person, big = true, enabled = !ui.signingIn)
            }
        }
        Server(ui, model)
        Text("Relevance ${BuildConfig.VERSION_NAME}${if (BuildConfig.FDROID) " from F-Droid" else ""}, free software under the GPL 3", Modifier.padding(horizontal = 6.dp), style = T.small, color = c.muted)
    }
}

/** The server in between can be the user's own: its source is part of Relevance. */
@Composable
private fun Server(ui: Ui, model: AppModel) {
    val c = C
    var open by rememberSaveable { mutableStateOf(false) }
    var address by rememberSaveable(ui.site) { mutableStateOf(if (ui.site == Hosts.SITE) "" else ui.site) }
    Card {
        Line(R.drawable.ic_public, "Relevance server", more = ui.site.removePrefix("https://")) { open = !open }
        AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.padding(top = 6.dp), Arrangement.spacedBy(12.dp)) {
                Field(address, { address = it.trim() }, Hosts.SITE, R.drawable.ic_link, back = c.container, clear = true)
                Text(ui.siteProblem ?: "It signs you in, finds apps and passes on live logs. You can run your own; the README of Relevance says how. Changing it signs you out.", Modifier.padding(horizontal = 6.dp), style = T.small, color = if (ui.siteProblem != null) c.error else c.muted)
                Pill(if ("site" in ui.busy) "Looking for it" else "Use this server", { model.server(address) }, Modifier.fillMaxWidth(), Tone.SOFT, enabled = "site" !in ui.busy && address.trim().trimEnd('/').ifEmpty { Hosts.SITE } != ui.site)
            }
        }
    }
}

/** Before the first install of the F-Droid version: these apps didn't go through F-Droid. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Agree(ui: Ui, model: AppModel) {
    val c = C
    ModalBottomSheet({ model.agree(false) }, sheetState = rememberModalBottomSheetState(true), containerColor = c.bg) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp), Arrangement.spacedBy(12.dp)) {
            Text("Install apps from this store?", style = T.section, color = c.ink)
            Text("They come from ${ui.repo.orEmpty()} on GitHub, not from F-Droid. F-Droid didn't build or check them, and they may contain code that isn't free software.", color = c.text2)
            Text("Relevance checks that each file is the one the store published. Only go on if you trust whoever runs the store.", color = c.text2)
            Pill("Install from this store", { model.agree(true) }, Modifier.padding(top = 6.dp).fillMaxWidth(), big = true)
            Pill("Don't install", { model.agree(false) }, Modifier.fillMaxWidth(), Tone.SOFT, big = true)
        }
    }
}

/** Something that can't be undone: asks once more in place. */
@Composable
fun Sure(@DrawableRes icon: Int, text: String, why: String, yes: String, enabled: Boolean = true, more: (@Composable () -> Unit)? = null, onYes: () -> Unit) {
    var sure by rememberSaveable(text) { mutableStateOf(false) }
    AnimatedContent(sure, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "sure") { asked ->
        if (!asked) Line(icon, text, enabled) { sure = true }
        else Column(Modifier.padding(6.dp), Arrangement.spacedBy(10.dp)) {
            Text(why, color = C.text2)
            more?.invoke()
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Pill(yes, { sure = false; onYes() }, tone = Tone.WARN)
                Pill("Keep it", { sure = false }, tone = Tone.QUIET)
            }
        }
    }
}

/** The store as others see it: its page, its name, and the way into F-Droid. */
@Composable
fun StorePage(ui: Ui, model: AppModel, onBack: () -> Unit, onLink: (String) -> Unit) {
    val c = C
    val repo = ui.repo ?: return
    val config = ui.snapshot?.config
    val store = config?.settings?.store ?: return
    val page = "${Hosts.site}/store/$repo"
    val fdroid = fdroidUrl(config, repo)
    val edit = ui.login != null && ui.canEdit != false
    Page(store.title.ifBlank { repo.substringAfter('/') }, store.description, onBack, c.oliveC) {
        if (ui.private) Notice("This store is private", "Only you can use it, and only in this app. The store page and F-Droid need a public repository.", icon = R.drawable.ic_lock)
        else {
            var code by rememberSaveable { mutableStateOf(0) }
            Card {
                Choice(listOf("Store page", "F-Droid"), code) { code = it }
                AnimatedContent(code, transitionSpec = { (scaleIn(spring(.7f, 300f), .9f) + fadeIn()) togetherWith fadeOut() }, label = "code") { k ->
                    Column(Modifier.padding(top = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                        Code(if (k == 0) page else fdroid, Modifier.widthIn(max = 280.dp).fillMaxWidth())
                        Text(if (k == 0) "Everyone with this address can see and install your apps." else "Add this address in F-Droid, and your apps show up there with their updates.", style = T.small, color = c.muted, textAlign = TextAlign.Center)
                        Copyable(if (k == 0) page else fdroid)
                        Pill(if (k == 0) "Open it" else "Add it to F-Droid", { onLink(if (k == 0) page else fdroid.replaceFirst("https://", "fdroidrepos://")) }, Modifier.fillMaxWidth(), icon = R.drawable.ic_open, big = true)
                    }
                }
            }
        }
        if (edit) Card {
            var title by rememberSaveable { mutableStateOf(store.title) }
            var text by rememberSaveable { mutableStateOf(store.description) }
            var domain by rememberSaveable { mutableStateOf(store.domain.orEmpty()) }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Name and address", style = T.name, color = c.ink)
                Field(title, { title = it }, "Name of the store", R.drawable.ic_storefront, back = c.container, sentences = true)
                Field(text, { text = it }, "A sentence about it", R.drawable.ic_edit, back = c.container, lines = 3, sentences = true)
                Field(domain, { domain = it.trim() }, "Domain of your own, if you have one", R.drawable.ic_public, back = c.container)
                if (domain.isNotBlank()) Text("Set a CNAME record for $domain that points to ${repo.substringBefore('/').lowercase()}.github.io.", style = T.small, color = c.muted)
                val changed = title != store.title || text != store.description || domain != store.domain.orEmpty()
                val good = title.isNotBlank() && (domain.isBlank() || Regex("^([a-z0-9-]+\\.)+[a-z]{2,}$", RegexOption.IGNORE_CASE).matches(domain.removePrefix("https://").trimEnd('/')))
                Pill(if ("store" in ui.busy) "Saving" else "Save", { model.saveStore(title, text, domain) }, enabled = changed && good && "store" !in ui.busy)
            }
        }
        Card {
            Line(R.drawable.ic_open, "The repository on GitHub") { onLink("https://github.com/$repo") }
            if (edit) Line(R.drawable.ic_update, "Publish the store again", "publish" !in ui.busy) { model.publish() }
            if (edit) {
                val save = rememberSaver("${repo.substringAfter('/')}-fdroid.zip") { model.write("zip", it) { out -> model.hub.export(repo, out) } }
                Line(R.drawable.ic_folder_zip, if ("zip" in ui.busy) "Downloading" else "Save everything as a ZIP file", "zip" !in ui.busy) { save() }
            }
        }
    }
}

@Composable
fun Notices(ui: Ui, model: AppModel, onBack: () -> Unit) {
    val s = ui.snapshot?.config?.settings ?: return
    Page("Problems", "How your store tells you when a build fails, or an update needs you", onBack, C.amberC) {
        Card {
            @Composable fun way(key: String, name: String, text: String, icon: Int, on: Boolean) = Toggle(name, text, on, "tell:$key" !in ui.busy, icon) { model.tell(key, it) }
            way("email", "Mail", s.emailHint?.let { "To $it" } ?: "To the address of your GitHub account", R.drawable.ic_mail, s.notifications.email)
            way("issue", "Issue on GitHub", "Opens an issue in your repository", R.drawable.ic_bug_report, s.notifications.issue)
            way("inApp", "On the website", "A note at the bell", R.drawable.ic_public, s.notifications.inApp)
            way("fdroid", "In F-Droid", "A warning at the top of the app's description", R.drawable.ic_storefront, s.notifications.fdroid)
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = C.outline)
            Toggle("On this phone", "Notifications of this app", ui.notify, icon = R.drawable.ic_bell, set = model::notify)
        }
    }
}

/** A key that is there: with its backup, which is the only copy the user can have. */
@Composable
fun KeyCard(key: SigningKey?, making: Boolean, saved: Boolean, onSaved: () -> Unit, onKey: (SigningKey) -> Unit, make: () -> Unit, model: AppModel) {
    val c = C
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var file by remember { mutableStateOf<ByteArray?>(null) }
    var password by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { file = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }.takeIf { it.size < 1 shl 20 } }.getOrNull() }
            problem = if (file == null) "The file can't be read." else null
            // a copy that Relevance saved knows its password
            file?.let { f -> withContext(Dispatchers.Default) { runCatching { SigningKey.restore(f) }.getOrNull() } }?.let { file = null; onKey(it) }
        }
    }
    val backup = rememberSaver("relevance-signing-key.zip") { uri ->
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openOutputStream(uri)!!.use { it.write(key!!.backup()) } }.isSuccess }
            if (ok) onSaved() else model.say("The file can't be written.")
        }
    }
    AnimatedContent(if (key != null) 2 else if (making) 1 else 0, transitionSpec = { (scaleIn(spring(.75f, 300f), .95f) + fadeIn()) togetherWith fadeOut() }, label = "key") { at ->
        when (at) {
            2 -> Card(back = c.oliveC) {
                if (key == null) return@Card
                Text(if (key.own) "Your key is ready" else "A new key is ready", style = T.name, color = c.onOliveC)
                Text(key.fingerprint.chunked(4).joinToString(" "), Modifier.padding(vertical = 8.dp), style = T.small.copy(fontFamily = FontFamily.Monospace), color = c.onOliveC)
                if (!key.own) {
                    Text("Keep a copy somewhere safe. Without it, apps can't be updated any more if you ever lose the store.", Modifier.padding(bottom = 10.dp), style = T.small, color = c.onOliveC)
                    Pill(if (saved) "Saved" else "Save a copy", { backup() }, icon = if (saved) R.drawable.ic_check else R.drawable.ic_download, tone = if (saved) Tone.QUIET else Tone.MAIN)
                }
            }
            1 -> Card(back = c.oliveC) {
                Text("Growing a key", style = T.name, color = c.onOliveC)
                Text("This takes the phone a few seconds.", style = T.small, color = c.onOliveC)
                Vine(null, Modifier.fillMaxWidth().padding(top = 8.dp).height(28.dp))
            }
            else -> Card {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (file == null) {
                        Pill("Make a new key", make, Modifier.fillMaxWidth(), icon = R.drawable.ic_key, big = true)
                        Pill("Use a key I have", { open.open(context, arrayOf("*/*")) }, Modifier.fillMaxWidth(), Tone.SOFT, R.drawable.ic_upload, big = true)
                    } else {
                        Text("The password of the file", style = T.strong)
                        Field(password, { password = it }, "Password", R.drawable.ic_lock, back = c.container, secret = true)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Pill("Open it", { scope.launch { try { onKey(withContext(Dispatchers.Default) { SigningKey.read(file!!, password) }); problem = null } catch (e: Problem) { problem = e.message } } })
                            Pill("Cancel", { file = null; password = ""; problem = null }, tone = Tone.QUIET)
                        }
                    }
                    if (problem != null) Text(problem!!, style = T.small, color = c.error)
                }
            }
        }
    }
}

@Composable
fun KeyPage(ui: Ui, model: AppModel, onBack: () -> Unit) {
    val c = C
    val repo = ui.repo ?: return
    val s = ui.snapshot?.config?.settings ?: return
    var missing by remember { mutableStateOf(false) }
    val making by model.key.collectAsState()
    var change by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(repo) { runCatching { missing = !model.hub.secrets(repo).containsAll(listOf("RELEVANCE_KEYSTORE", "RELEVANCE_KEYSTORE_PASSWORD")) } }
    DisposableEffect(Unit) { onDispose { model.dropKey() } }
    Page("Signing key", "Android only updates an app when it is signed with the same key as before", onBack, c.oliveC) {
        if (missing) Notice("GitHub doesn't have the key any more", "Nothing can be built without it. Put your copy in place again, or make a new key.", Modifier, c.errorC, c.error, R.drawable.ic_error)
        Card {
            Text(if (s.signing.mode == "custom") "Your own key" else "Made by Relevance", style = T.name, color = c.ink)
            Text("It is kept in the secrets of your repository, where only your builds can read it.", Modifier.padding(vertical = 6.dp), style = T.small, color = c.muted)
            Copyable(s.signing.fingerprint?.chunked(4)?.joinToString(" ") ?: "Not known")
        }
        if (!change && !missing) Pill("Replace the key", { change = true }, Modifier.fillMaxWidth(), Tone.WARN, big = true)
        AnimatedVisibility(change || missing, enter = expandVertically(spring(.8f, 300f)) + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Notice("Everyone has to install the apps again", "With another key, apps that are on a phone already can't be updated. They have to be removed first, and their data goes with them.", icon = R.drawable.ic_warning)
                KeyCard(making.key, making.busy, making.saved, model::keySaved, model::useKey, { model.makeKey() }, model)
                making.key?.let { k ->
                    Pill(if ("key" in ui.busy) "Storing it" else "Use this key from now on", { model.replaceKey(k) { change = false; missing = false; model.dropKey() } }, Modifier.fillMaxWidth(), Tone.WARN, big = true, enabled = (making.saved || k.own) && "key" !in ui.busy)
                    if (!making.saved && !k.own) Text("Save a copy first.", Modifier.padding(horizontal = 6.dp), style = T.small, color = c.muted)
                }
            }
        }
    }
}
