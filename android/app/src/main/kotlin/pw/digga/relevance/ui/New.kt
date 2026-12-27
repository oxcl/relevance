package pw.digga.relevance.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import pw.digga.relevance.AppModel
import pw.digga.relevance.Making
import pw.digga.relevance.R
import pw.digga.relevance.Ui
import pw.digga.relevance.data.Change
import pw.digga.relevance.data.GitHub
import pw.digga.relevance.data.Repo
import pw.digga.relevance.data.Signing

/** A new store: where it lives, its key, and then it grows. */
@Composable
fun New(ui: Ui, model: AppModel, onBack: () -> Unit) {
    val c = C
    val context = LocalContext.current
    val making by model.making.collectAsState()
    val key by model.key.collectAsState()
    var name by rememberSaveable { mutableStateOf("apps") }
    var old by rememberSaveable { mutableStateOf(0) }
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    var private by rememberSaveable { mutableStateOf(false) }
    var agreed by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var repos by remember { mutableStateOf<List<Repo>?>(null) }
    LaunchedEffect(ui.login) { if (ui.login != null) repos = runCatching { model.hub.repositories() }.getOrNull() ?: emptyList() }
    LaunchedEffect(Unit) { if (making?.done != true && "create" !in ui.busy) model.forgetMaking() }
    // the store is open now, so this page has done its work
    LaunchedEffect(ui.repo) { if (ui.repo != null) onBack() }
    val m = making
    if (m != null) return Growing(m, onRetry = model::retryMaking, onOpen = { model.choose(m.repo!!) }, onBack = { model.forgetMaking() })

    val taken = old == 0 && repos.orEmpty().any { it.name.equals(name, true) }
    val good = if (old == 0) Regex("^[A-Za-z0-9._-]{1,100}$").matches(name) && name != "." && name != ".." && !taken else picked != null
    val k = key.key
    Page("A store of your own", "It lives in your GitHub account. GitHub builds the apps there, for free.", onBack, c.oliveC, if (ui.login == null) null else ({
        val hint = when { !good -> if (old == 0) "Give it a free name" else "Choose a repository"; k == null -> "Make a key first"; !k.own && !key.saved -> "Save a copy of the key"; !agreed -> "Confirm the last point"; else -> "Plant the store" }
        Pill(hint, { model.create(name, if (old == 1) repos?.find { it.full_name == picked } else null, private, k!!) }, Modifier.fillMaxWidth(), icon = if (hint == "Plant the store") R.drawable.ic_sprout else null, big = true, enabled = hint == "Plant the store")
    })) {
        if (ui.login == null) {
            Pill("Sign in with GitHub", { model.signIn(context) }, Modifier.fillMaxWidth(), icon = R.drawable.ic_person, big = true, enabled = !ui.signingIn)
            return@Page
        }
        Heading("Where")
        Choice(listOf("New repository", "One I have"), old) { old = it }
        AnimatedContent(old, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "where") { o ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (o == 0) {
                    Field(name, { name = it.trim() }, "Name", R.drawable.ic_layers)
                    Text(if (taken) "You already have a repository with this name." else "${ui.login}/$name", Modifier.padding(horizontal = 6.dp), style = T.small, color = if (taken) c.error else c.muted)
                } else {
                    Field(query, { query = it }, "Search your repositories", R.drawable.ic_search, clear = true)
                    val shown = repos.orEmpty().filter { query.trim().lowercase() in it.full_name.lowercase() }.take(12)
                    if (repos == null) Vine(null, Modifier.fillMaxWidth().padding(12.dp).height(28.dp))
                    shown.forEach { r ->
                        val on = picked == r.full_name
                        Card(back = if (on) c.oliveC else c.surface, onClick = { picked = r.full_name; private = r.private }) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(r.name, Modifier.weight(1f), style = T.strong, color = if (on) c.onOliveC else c.ink)
                                if (r.private) Icon(painterResource(R.drawable.ic_lock), "Private", Modifier.size(20.dp), c.muted)
                                Bud(on)
                            }
                        }
                    }
                }
            }
        }
        Heading("Who can see it")
        Choice(listOf("Everyone with the address", "Only me"), if (private) 1 else 0) { private = it == 1 }
        Text(
            if (private) "Apps can only be installed with this app then. F-Droid and the store page need a public repository, and GitHub's free builds are limited to 2,000 minutes a month."
            else "Builds are free without a limit. People who have the address can see your apps and install them. " + if (old == 1) "Everything else in the repository becomes public too." else "",
            Modifier.padding(horizontal = 6.dp), style = T.small, color = c.muted,
        )
        Heading("Signing key")
        Text("Your apps are signed with it, so that phones know that updates come from you.", Modifier.padding(horizontal = 6.dp), color = c.text2)
        KeyCard(k, key.busy, key.saved, model::keySaved, model::useKey, { model.makeKey() }, model)
        Card {
            Row(Modifier.fillMaxWidth().toggleable(agreed, role = Role.Checkbox) { agreed = it }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Bud(agreed)
                Text("I only patch and share apps I'm allowed to change. What I publish is my own responsibility.", Modifier.weight(1f), color = c.text2)
            }
        }
    }
}

/** The new store on its way, step by step along a stem. */
@Composable
private fun Growing(m: Making, onRetry: () -> Unit, onOpen: () -> Unit, onBack: () -> Unit) {
    val c = C
    val names = listOf("Make the repository", "Put the build engine in", "Lock the key away", "Turn on GitHub Pages", "Publish the empty store")
    val part by animateFloatAsState(if (m.done) 1f else m.step / 5f, spring(.8f, 60f), label = "part")
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(c.oliveC.copy(alpha = if (c.dark) .6f else 1f), c.bg))).verticalScroll(rememberScrollState()).systemBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(36.dp))
        Sprout({ .12f + part * .88f }, Modifier.size(170.dp))
        AnimatedContent(if (m.done) "Your store is planted" else if (m.problem != null) "Something is in the way" else "Your store is growing", transitionSpec = { (slideInVertically { it / 2 } + fadeIn()) togetherWith (slideOutVertically { -it / 2 } + fadeOut()) }, label = "title") {
            Text(it, Modifier.padding(top = 18.dp, bottom = 20.dp), style = T.title.copy(textAlign = TextAlign.Center), color = c.ink)
        }
        Card {
            names.forEachIndexed { i, n ->
                val done = i < m.step || m.done
                val now = i == m.step && !m.done
                Row(Modifier.padding(vertical = 7.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    if (now && m.problem != null) Icon(painterResource(R.drawable.ic_error), "Failed", Modifier.size(36.dp).padding(6.dp), c.error) else Bud(done)
                    Column(Modifier.weight(1f)) {
                        Text(n, style = T.strong, color = if (done || now) c.ink else c.muted)
                        val note = if (now && m.problem != null) m.problem else m.notes[i]
                        if (note != null) Text(note, style = T.small, color = if (now) c.error else c.muted)
                        if (now && m.problem == null) Vine(null, Modifier.fillMaxWidth().padding(top = 4.dp).height(24.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        // once the key is in place the store can be used, even while GitHub is still publishing
        if (m.repo != null && (m.done || m.step >= 4)) Pill(if (m.done) "Open the store" else "Open it already", onOpen, Modifier.fillMaxWidth(), if (m.done) Tone.MAIN else Tone.SOFT, big = true)
        if (m.problem != null) {
            Pill("Try again", onRetry, Modifier.padding(top = 10.dp).fillMaxWidth(), big = true)
            Pill("Change something", onBack, Modifier.padding(top = 10.dp).fillMaxWidth(), Tone.QUIET, big = true)
        }
    }
}
