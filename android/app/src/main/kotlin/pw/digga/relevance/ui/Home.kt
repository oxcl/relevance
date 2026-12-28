package pw.digga.relevance.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.max
import pw.digga.relevance.AppModel
import pw.digga.relevance.At
import pw.digga.relevance.R
import pw.digga.relevance.Ui
import pw.digga.relevance.data.Build
import pw.digga.relevance.data.ENDED
import pw.digga.relevance.data.GitHub
import pw.digga.relevance.data.Installed
import pw.digga.relevance.data.Item
import pw.digga.relevance.data.Kind
import pw.digga.relevance.install.Installs
import pw.digga.relevance.install.Progress
import pw.digga.relevance.install.item
import pw.digga.relevance.install.items

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Home(ui: Ui, installs: Map<String, Progress>, model: AppModel, list: LazyListState, go: (String) -> Unit, onOpen: (Item) -> Unit) {
    val c = C
    val pull = rememberPullToRefreshState()
    val onApp = go
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    val words = query.trim().lowercase()
    val found = remember(ui.items, words) { if (words.isEmpty()) ui.items else ui.items.filter { words in it.app.title.lowercase() || words in it.pkg.lowercase() || words in it.app.listing.summary.lowercase() } }
    val updates = found.filter { it.kind == Kind.UPDATE }
    val attention = found.filter { it.state.attention != null && it.app.enabled }
    val here = found.filter { it.kind == Kind.CURRENT || it.kind == Kind.FOREIGN }
    val missing = found.filter { it.kind == Kind.MISSING }
    val unbuilt = found.filter { it.kind == Kind.UNBUILT }
    PullToRefreshBox(
        ui.loading, model::refresh, Modifier.fillMaxSize().background(c.bg), pull,
        indicator = {
            // pulling grows the plant
            val f = { if (ui.loading) 1f else pull.distanceFraction }
            Box(
                Modifier.align(Alignment.TopCenter).statusBarsPadding()
                    .graphicsLayer { val p = f().coerceIn(0f, 1.3f); translationY = (p * 54 - 60).dp.toPx(); alpha = (p * 2).coerceIn(0f, 1f); scaleX = .7f + .3f * p.coerceAtMost(1f); scaleY = scaleX }
                    .shadow(8.dp, CircleShape).clip(CircleShape).background(c.surface).size(56.dp),
                Alignment.Center,
            ) { Sprout(f, Modifier.size(36.dp)) }
        },
    ) {
        LazyColumn(
            Modifier.fillMaxSize().underClock { list.moved() }, list,
            contentPadding = PaddingValues(bottom = 104.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
        ) {
            item("hero") { Hero(ui, ui.items.filter { it.kind == Kind.UPDATE }, installs, model, list, go) }
            if (ui.items.size > 7) item("search") { Field(query, { query = it }, "Search your apps", R.drawable.ic_search, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), clear = true) }
            if (words.isNotEmpty() && found.isEmpty()) item("none") { Text("Nothing matches “$query”.", Modifier.padding(22.dp), color = c.muted) }
            ui.error?.let { e -> item("error") { Notice("The store couldn't be refreshed", e, Modifier.animateItem().padding(horizontal = 16.dp, vertical = 6.dp), c.errorC, c.error, R.drawable.ic_error) {
                if (e == ENDED) Pill(if (ui.signingIn) "Signing in" else "Sign in again", { model.signIn(context) }, Modifier.padding(top = 8.dp), Tone.MAIN, enabled = !ui.signingIn)
            } } }
            if (ui.own != null) item("own") {
                val p = installs[Installs.SELF]
                Notice("A new version of this app is ready", null, Modifier.animateItem().padding(horizontal = 16.dp, vertical = 6.dp), c.plumC, c.plum, R.drawable.ic_update) {
                    Working(p, Installs.SELF, model)
                    if (p == null || p is Progress.Failed) Pill("Update Relevance", { model.updateSelf() }, Modifier.padding(top = 8.dp), Tone.MAIN)
                }
            }
            if (attention.isNotEmpty()) {
                title("Needs attention")
                items(attention, "a") { i ->
                    Notice(i.app.title, i.state.attention!!.message, Modifier.animateItem().padding(horizontal = 16.dp, vertical = 5.dp), icon = R.drawable.ic_warning, onClick = { onApp(i.app.id) })
                }
            }
            rows("Updates", updates, ui, installs, model, onApp, onOpen)
            rows("On your phone", here, ui, installs, model, onApp, onOpen)
            rows("Not installed", missing, ui, installs, model, onApp, onOpen)
            rows("Not built yet", unbuilt, ui, installs, model, onApp, onOpen)
            if (ui.snapshot != null && ui.items.isEmpty()) item("empty") {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(painterResource(R.drawable.art_empty), null, Modifier.size(240.dp))
                    Text("No apps in this store yet", style = T.section, color = c.ink)
                    Text("Add one, and GitHub patches and builds it for you.", color = c.muted)
                }
            }
        }
        // small while the list moves down, whole again as soon as it goes back up
        if (ui.snapshot != null && ui.canEdit != false) AddButton(list, { go(At.ADDING) }, Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(18.dp))
    }
}

@Composable
private fun AddButton(list: LazyListState, onClick: () -> Unit, modifier: Modifier) {
    val c = C
    val wide by remember(list) {
        var last = 0
        derivedStateOf { val now = list.firstVisibleItemIndex * 10_000 + list.firstVisibleItemScrollOffset; (now <= last || now < 40).also { last = now } }
    }
    val press = remember { MutableInteractionSource() }
    val down by press.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down) .9f else 1f, spring(.45f, 700f), label = "press")
    val turn by animateFloatAsState(if (down) 90f else 0f, spring(.5f, 300f), label = "turn")
    Row(
        modifier.becomes(ADD, 22.dp).graphicsLayer { scaleX = scale; scaleY = scale }.shadow(10.dp, RoundedCornerShape(22.dp)).clip(RoundedCornerShape(22.dp)).background(c.olive)
            .clickable(press, ripple(color = c.onOlive), role = Role.Button, onClickLabel = "Add an app", onClick = onClick).height(60.dp).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_add), "Add an app", Modifier.size(25.dp).graphicsLayer { rotationZ = turn }, c.onOlive)
        AnimatedVisibility(wide, enter = expandHorizontally(spring(.75f, 380f)) + fadeIn(), exit = shrinkHorizontally(spring(.9f, 380f)) + fadeOut()) { Text("Add app", Modifier.padding(start = 10.dp, end = 4.dp), style = T.button, color = c.onOlive, maxLines = 1) }
    }
}

private fun LazyListScope.items(list: List<Item>, kind: String, row: @Composable androidx.compose.foundation.lazy.LazyItemScope.(Item) -> Unit) =
    items(list.size, { "$kind:${list[it].app.id}" }, { kind }) { row(list[it]) }

private fun LazyListScope.title(text: String) = item("t:$text", "title") {
    Text(text, Modifier.animateItem().padding(start = 22.dp, top = 22.dp, bottom = 8.dp).semantics { heading() }, style = T.section, color = C.ink)
}

private fun LazyListScope.rows(name: String, list: List<Item>, ui: Ui, installs: Map<String, Progress>, model: AppModel, onApp: (String) -> Unit, onOpen: (Item) -> Unit) {
    if (list.isEmpty()) return
    title(name)
    // one kind of key for all sections, so that an app glides from "Updates" to "On your phone"
    items(list, "app") { AppRow(it, ui, installs[it.app.id], model, { onApp(it.app.id) }, { onOpen(it) }, Modifier.animateItem(placementSpec = spring(.78f, 260f)).padding(horizontal = 16.dp, vertical = 5.dp)) }
}

@Composable
private fun Hero(ui: Ui, updates: List<Item>, installs: Map<String, Progress>, model: AppModel, list: LazyListState, go: (String) -> Unit) {
    val c = C
    Box(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(290.dp).clipToBounds()) { Image(
            painterResource(R.drawable.art_hills), null,
            Modifier.fillMaxWidth().height(290.dp).graphicsLayer {
                val y = if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset.toFloat() else 0f
                translationY = y * .45f
                alpha = (if (c.dark) .42f else .95f) * (1 - y / 900f).coerceIn(0f, 1f)
                scaleX = 1.12f + y / 5000f
                scaleY = scaleX
            },
            contentScale = ContentScale.Crop, alignment = Alignment.BottomCenter,
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to c.bg.copy(alpha = if (c.dark) 1f else .35f), .15f to c.bg.copy(alpha = if (c.dark) .9f else .26f), .4f to c.bg.copy(alpha = .1f), .94f to c.bg, 1f to c.bg))) }
        Column(Modifier.statusBarsPadding().padding(start = 22.dp, end = 16.dp, top = 10.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Sprout(rememberGrowth(), Modifier.size(42.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (ui.login != null) Box {
                        RoundButton(R.drawable.ic_build, "Builds", { go(At.BUILDS) })
                        // a bud that opens while something is built
                        val live by animateFloatAsState(if (ui.running.isEmpty()) 0f else 1f, spring(.4f, 300f), label = "live")
                        Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(12.dp).graphicsLayer { scaleX = live; scaleY = live }.clip(CircleShape).background(c.plum))
                    }
                    RoundButton(R.drawable.ic_settings, "Settings", { go(At.SETTINGS) })
                }
            }
            Spacer(Modifier.height(66.dp))
            Text(ui.snapshot?.config?.settings?.store?.title?.ifBlank { null } ?: ui.repo.orEmpty().substringAfter('/'), Modifier.semantics { heading() }, style = T.title, color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val busy = installs.values.count { it !is Progress.Failed }
            val line = when {
                busy > 0 -> if (busy == 1) "Installing one app" else "Installing $busy apps"
                updates.isNotEmpty() -> if (updates.size == 1) "One update is ready" else "${updates.size} updates are ready"
                ui.running.isNotEmpty() -> if (ui.running.size == 1) "One app is being built" else "${ui.running.size} apps are being built"
                ui.items.any { it.installed != null } -> "Everything on your phone is up to date"
                ui.items.isEmpty() -> "Room for your first app"
                ui.items.none { it.state.current != null } -> "Nothing to install yet"
                else -> "Pick an app to install"
            }
            AnimatedContent(line, transitionSpec = { (slideInVertically { it } + fadeIn()) togetherWith (slideOutVertically { -it } + fadeOut()) }, label = "line") { Text(it, style = T.body, color = c.text2) }
            AnimatedVisibility(updates.count { installs[it.app.id].let { p -> p == null || p is Progress.Failed } } > 1, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Pill("Update all", model::updateAll, Modifier.padding(top = 14.dp), icon = R.drawable.ic_download, big = true)
            }
        }
    }
}

/** The state of an install: a growing vine with a word about it. */
@Composable
fun Working(p: Progress?, id: String, model: AppModel) {
    val c = C
    AnimatedVisibility(p != null, enter = expandVertically(spring(.8f, 300f)) + fadeIn(), exit = shrinkVertically(spring(.9f, 300f)) + fadeOut()) {
        // the last state stays visible while it folds away
        val shown = androidx.compose.runtime.remember { arrayOf(p) }.also { if (p != null) it[0] = p }[0]
        Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
            if (shown is Progress.Failed) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(shown.why, Modifier.weight(1f), style = T.small, color = c.error)
                RoundButton(R.drawable.ic_close, "Dismiss", { model.dismiss(id) }, back = androidx.compose.ui.graphics.Color.Transparent)
            } else {
                Vine(
                    when (shown) { is Progress.Loading -> shown.part * .92f; Progress.Checking -> .95f; Progress.Installing, is Progress.Confirm -> 1f; else -> null },
                    Modifier.fillMaxWidth().height(28.dp),
                )
                Text(
                    when (shown) {
                        is Progress.Loading -> "Downloading, ${(shown.part * 100).toInt()} %"
                        Progress.Checking -> "Checking the file"
                        Progress.Installing -> "Installing"
                        is Progress.Confirm -> "Waiting for your confirmation"
                        else -> "Waiting"
                    },
                    style = T.small, color = c.muted,
                )
            }
        }
    }
}

/** Install, Update, Open, Confirm or Cancel: whatever makes sense now. */
@Composable
fun MainAction(i: Item, p: Progress?, model: AppModel, onOpen: () -> Unit, modifier: Modifier = Modifier, big: Boolean = false, onForeign: () -> Unit) {
    val what = when {
        p is Progress.Confirm -> "Confirm"
        p == null || p is Progress.Failed -> when (i.kind) {
            Kind.UPDATE -> "Update"
            Kind.MISSING -> "Install"
            Kind.CURRENT -> "Open"
            Kind.FOREIGN -> if (big) "Remove the other app" else "Replace"
            Kind.UNBUILT -> return
        }
        p is Progress.Waiting || p is Progress.Loading -> "Cancel"
        else -> return
    }
    Pill(
        what,
        {
            when (what) {
                "Confirm" -> Installs.ask?.invoke((p as Progress.Confirm).intent)
                "Update", "Install" -> model.install(i)
                "Open" -> onOpen()
                "Cancel" -> model.cancel(i.app.id)
                else -> onForeign()
            }
        },
        modifier,
        when (what) { "Update", "Install", "Confirm" -> Tone.MAIN; "Open" -> Tone.SOFT; "Cancel" -> Tone.QUIET; else -> Tone.WARN },
        big = big,
    )
}

@Composable
private fun AppRow(i: Item, ui: Ui, p: Progress?, model: AppModel, onClick: () -> Unit, onOpen: () -> Unit, modifier: Modifier) {
    val c = C
    Card(modifier, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            AppIcon(i, ui.repo.orEmpty(), model.token, 54.dp, Modifier.flies("icon:${i.app.id}"))
            Column(Modifier.weight(1f)) {
                Text(i.app.title, style = T.name, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val v = i.state.current?.version
                if (!i.app.enabled) Text("Automatic builds are off", style = T.small, color = c.terra)
                Text(
                    when (i.kind) {
                        Kind.UPDATE -> if (i.installed!!.version == v) "$v, new build" else "${i.installed.version} → $v"
                        Kind.FOREIGN -> "Installed from elsewhere"
                        Kind.UNBUILT -> if (i.state.status == "failed") "The build failed" else "No version to install yet"
                        else -> v.orEmpty()
                    },
                    style = T.small, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                AnimatedVisibility(i.app.id in ui.running, enter = fadeIn() + scaleIn(initialScale = .8f) + expandVertically(), exit = fadeOut() + scaleOut() + shrinkVertically()) {
                    val steps = ui.steps[i.app.id].orEmpty()
                    Text(steps.find { it.status == "in_progress" }?.title?.let { "Building: $it" } ?: "Build is starting", Modifier.padding(top = 2.dp).widthIn(max = 220.dp), style = T.small, color = c.plum, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            MainAction(i, p, model, onOpen, onForeign = onClick)
        }
        Working(p, i.app.id, model)
    }
}
