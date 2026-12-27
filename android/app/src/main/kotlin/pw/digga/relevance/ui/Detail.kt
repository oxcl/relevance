package pw.digga.relevance.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pw.digga.relevance.AppModel
import pw.digga.relevance.R
import pw.digga.relevance.Ui
import pw.digga.relevance.data.Hosts
import pw.digga.relevance.data.Item
import pw.digga.relevance.data.Kind
import pw.digga.relevance.install.Progress

@Composable
fun Detail(i: Item, ui: Ui, p: Progress?, model: AppModel, onBack: () -> Unit, onOpen: () -> Unit, onRemove: () -> Unit, onLink: (String) -> Unit, onEdit: () -> Unit) {
    val c = C
    val current = i.state.current
    Column(Modifier.fillMaxSize().background(c.bg).verticalScroll(rememberScrollState())) {
        Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(if (c.dark) c.oliveC.copy(alpha = .55f) else c.oliveC, c.bg)))) {
            Column(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                RoundButton(R.drawable.ic_back, "Back", onBack)
                Row(Modifier.padding(horizontal = 6.dp, vertical = 18.dp), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
                    AppIcon(i, ui.repo.orEmpty(), model.token, 92.dp, Modifier.flies("icon:${i.app.id}"))
                    Column {
                        Text(i.app.title, Modifier.semantics { heading() }, style = T.title.copy(fontSize = T.section.fontSize * 1.35f, lineHeight = T.section.lineHeight * 1.25f), color = c.ink)
                        Text(if (current != null) "${current.version}, ${bytes(current.size)}" else "Not built yet", color = c.text2)
                        if (current != null) Text("Built ${ago(current.date)}", style = T.small, color = c.muted)
                    }
                }
            }
        }
        Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
            if (i.kind == Kind.FOREIGN) Notice(
                "Another copy of this app is installed",
                "It is signed with a different key, so Android won't let the store's version replace it. Remove it first. Its data on this phone will be deleted.",
                icon = R.drawable.ic_swap, back = c.terraC, front = c.onTerraC,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MainAction(i, p, model, onOpen, Modifier.weight(1f), big = true, onForeign = onRemove)
                if (i.kind == Kind.UPDATE && p == null) Pill("Open", onOpen, tone = Tone.SOFT, big = true)
            }
            Working(p, i.app.id, model)

            i.state.attention?.let { a ->
                Notice("Needs attention", a.message, icon = R.drawable.ic_warning) {
                    a.details.take(8).forEach { Text("• $it", style = T.small, color = c.onAmberC) }
                }
            }
            AnimatedVisibility(i.app.id in ui.running, enter = expandVertically(spring(.8f, 300f)) + fadeIn(), exit = shrinkVertically() + fadeOut()) { Building(ui, i) }

            if (i.app.listing.summary.isNotBlank()) Text(i.app.listing.summary, Modifier.padding(horizontal = 6.dp), color = c.text2)

            if (current != null && current.patches.isNotEmpty()) Fold(if (current.patches.size == 1) "One patch" else "${current.patches.size} patches", R.drawable.ic_extension) {
                current.patches.forEach { Text(it, Modifier.padding(vertical = 5.dp), color = c.text2) }
            }
            val older = i.state.releases.filter { it.tag != current?.tag && it.url.isNotBlank() }
            if (older.isNotEmpty()) Fold("Older versions", R.drawable.ic_history) {
                val low = i.installed != null
                if (low) Text("Android only installs an older version after you remove the newer one.", Modifier.padding(bottom = 6.dp), style = T.small, color = c.muted)
                older.forEach { r ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(r.version, style = T.strong)
                            Text("${ago(r.date)}, ${bytes(r.size)}", style = T.small, color = c.muted)
                        }
                        val code = r.code
                        val allowed = i.kind != Kind.FOREIGN && (i.installed == null || code != null && code >= i.installed.code)
                        Pill("Install", { model.install(i, r) }, tone = Tone.SOFT, enabled = allowed && (p == null || p is Progress.Failed))
                    }
                }
            }
            if (i.state.history.isNotEmpty()) Fold("Builds", R.drawable.ic_build) {
                i.state.history.sortedByDescending { it.at }.take(12).forEach { b ->
                    val ok = b.status == "ok" || b.status == "success"
                    Row(Modifier.padding(vertical = 6.dp), Arrangement.spacedBy(12.dp)) {
                        Icon(painterResource(if (ok) R.drawable.ic_check else R.drawable.ic_error), if (ok) "Worked" else "Failed", Modifier.size(22.dp), if (ok) c.olive else c.error)
                        Column {
                            Text(listOfNotNull(b.version, ago(b.at)).joinToString(", "))
                            if (!b.error.isNullOrBlank()) Text(b.error, style = T.small, color = c.muted, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            Card {
                if (ui.login != null) Line(R.drawable.ic_build, if (i.app.id in ui.running) "A build is running" else "Build now", i.app.id !in ui.running) { model.build(i) }
                if (ui.login != null && ui.canEdit != false) Line(R.drawable.ic_tune, if (i.app.tool == "none") "Add patches" else "Change patches", onClick = onEdit)
                Line(R.drawable.ic_open, "More on the website") { onLink("${Hosts.site}/apps/${i.app.id}") }
                if (i.installed != null && i.kind != Kind.FOREIGN) Line(R.drawable.ic_remove, "Remove from this phone", onClick = onRemove)
                if (ui.login != null && ui.canEdit == true) {
                    var sure by rememberSaveable { mutableStateOf(false) }
                    AnimatedContent(sure, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "sure") { asked ->
                        if (!asked) Line(R.drawable.ic_remove, "Take it out of the store") { sure = true }
                        else Column(Modifier.padding(6.dp), Arrangement.spacedBy(10.dp)) {
                            Text("Take ${i.app.title} out of your store? It gets no more updates. A copy on your phone stays, and so do the files on GitHub.", color = c.text2)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Pill("Take it out", { sure = false; model.remove(i) }, tone = Tone.WARN)
                                Pill("Keep it", { sure = false }, tone = Tone.QUIET)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp).navigationBarsPadding())
        }
    }
}

@Composable
fun Line(@DrawableRes icon: Int, text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(enabled, onClick = onClick).graphicsLayer { alpha = if (enabled) 1f else .5f }.padding(horizontal = 6.dp, vertical = 13.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), null, Modifier.size(22.dp), C.muted)
        Text(text, style = T.strong)
    }
}

/** The steps of a running build, with a vine that has grown as far as the build has come. */
@Composable
private fun Building(ui: Ui, i: Item) {
    val c = C
    val steps = ui.steps[i.app.id].orEmpty()
    val done = steps.count { it.status == "completed" }
    Card(back = c.plumC) {
        Text("Building", style = T.name, color = c.plum)
        Text(steps.find { it.status == "in_progress" }?.title ?: "GitHub is getting ready", style = T.small, color = c.plum)
        Vine(if (steps.isEmpty()) null else (done + .5f) / steps.size, Modifier.fillMaxWidth().padding(top = 8.dp).height(28.dp), c.plum, c.terra, c.plum.copy(alpha = .18f))
    }
}

@Composable
private fun Fold(title: String, @DrawableRes icon: Int, content: @Composable () -> Unit) {
    var open by rememberSaveable(title) { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) 180f else 0f, spring(.6f, 300f), label = "turn")
    Card(Modifier.animateContentSize(spring(.85f, 320f))) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClickLabel = if (open) "Close" else "Open") { open = !open }.padding(6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Icon(painterResource(icon), null, Modifier.size(22.dp), C.muted)
            Text(title, Modifier.weight(1f), style = T.strong)
            Icon(painterResource(R.drawable.ic_more), null, Modifier.size(22.dp).graphicsLayer { rotationZ = turn }, C.muted)
        }
        if (open) Column(Modifier.padding(start = 6.dp, end = 6.dp, top = 8.dp)) { content() }
    }
}
