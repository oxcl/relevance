package pw.digga.relevance.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import kotlin.math.abs
import kotlin.math.min
import pw.digga.relevance.AppModel
import pw.digga.relevance.At
import pw.digga.relevance.R
import pw.digga.relevance.Ui
import pw.digga.relevance.data.Attention
import pw.digga.relevance.data.BUILTIN
import pw.digga.relevance.data.Build
import pw.digga.relevance.data.Change
import pw.digga.relevance.data.GitHub
import pw.digga.relevance.data.Hosts
import pw.digga.relevance.data.Item
import pw.digga.relevance.data.Kind
import pw.digga.relevance.data.Origin
import pw.digga.relevance.data.Recipe
import pw.digga.relevance.data.missingCompanion
import pw.digga.relevance.data.recipeOf
import pw.digga.relevance.data.remove
import pw.digga.relevance.data.toolName
import pw.digga.relevance.data.versionSuspected
import pw.digga.relevance.install.Progress

@Composable
fun Detail(i: Item, ui: Ui, p: Progress?, model: AppModel, onBack: () -> Unit, go: (String) -> Unit, onOpen: () -> Unit, onRemove: () -> Unit, onLink: (String) -> Unit) {
    val c = C
    val current = i.state.current
    val context = LocalContext.current
    val edit = ui.login != null && ui.canEdit != false
    val onEdit = { model.plan.edit(i.app); go(At.PLANTING) }
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize().background(c.bg).underClock { scroll.moved() }.verticalScroll(scroll)) {
        Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(if (c.dark) c.oliveC.copy(alpha = .55f) else c.oliveC, c.bg)))) {
            Column(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    RoundButton(R.drawable.ic_back, "Back", onBack)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (edit) RoundButton(R.drawable.ic_edit, "Change ${i.app.title}", onEdit)
                        if (!ui.private) RoundButton(R.drawable.ic_share, "Share ${i.app.title}", { share(context, "${Hosts.site}/store/${ui.repo}/${i.app.id}", i.app.title) })
                    }
                }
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
                Notice(if (a.versionSuspected) "The patches don't seem to fit this version" else "Needs attention", a.message, icon = R.drawable.ic_warning) {
                    if (a.details.joinToString(" ") != a.message) a.details.take(8).forEach { Text("• $it", style = T.small, color = c.onAmberC) }
                    if (edit) Settle(a, i, ui, model, onEdit, go)
                }
            }
            AnimatedVisibility(i.app.id in ui.running, enter = expandVertically(spring(.8f, 300f)) + fadeIn(), exit = shrinkVertically() + fadeOut()) { Building(ui, i) { ui.running[i.app.id]?.id?.takeIf { it > 0 }?.let { go(At.RUN + it) } } }

            missingCompanion(i.app.tool, i.app.patches.map { it.name }, ui.items.map { it.app })?.takeIf { edit }?.let { m ->
                Notice("${i.app.title} needs ${m.name}", "Without it, signing in to Google doesn't work.", Modifier, c.plumC, c.plum, R.drawable.ic_extension) { Pill("Add it", { model.companion(m) }, Modifier.padding(top = 8.dp), enabled = "companion" !in ui.busy) }
            }
            About(i, ui, model, onLink)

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
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(ui.login != null && b.runId > 0) { go(At.RUN + b.runId) }.padding(vertical = 8.dp), Arrangement.spacedBy(12.dp)) {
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
                if (edit) {
                    if (i.app.source?.type != "url" && i.app.source?.type != "upload") Line(R.drawable.ic_update, "Look for a new version", "check" !in ui.busy) { model.check(i) }
                    Line(R.drawable.ic_tune, "Change patches, icon and texts", onClick = onEdit)
                    Line(R.drawable.ic_layers, "Make a second one of it") { model.plan.copy(i.app); go(At.PLANTING) }
                }
                Line(R.drawable.ic_science, "Share how it's built", more = "Others can build the same with their own key") {
                    val sources = pw.digga.relevance.data.BUILTIN + ui.snapshot?.config?.patchSources.orEmpty()
                    share(context, "${Hosts.site}/recipe#${recipeOf(i.app, sources)}", "Recipe for ${i.app.title}")
                }
                if (edit) Toggle("Build new versions by itself", if (i.app.enabled) null else "Only when you start a build", i.app.enabled, "enable" !in ui.busy, R.drawable.ic_play_arrow) { model.enable(i, it) }
                if (i.installed != null && i.kind != Kind.FOREIGN) Line(R.drawable.ic_remove, "Remove from this phone", onClick = onRemove)
                if (edit) {
                    var files by rememberSaveable { mutableStateOf(false) }
                    Sure(R.drawable.ic_delete, "Take it out of the store", "Take ${i.app.title} out of your store? It gets no more updates. A copy on your phone stays.", "Take it out", "remove" !in ui.busy, {
                        Toggle("Delete its files on GitHub too", "All versions that were built", files) { files = it }
                    }) { model.remove(i, files) }
                }
            }
            Spacer(Modifier.height(24.dp).navigationBarsPadding())
        }
    }
}

@Composable
fun Line(@DrawableRes icon: Int, text: String, enabled: Boolean = true, more: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(enabled, onClick = onClick).graphicsLayer { alpha = if (enabled) 1f else .5f }.padding(horizontal = 6.dp, vertical = 13.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), null, Modifier.size(22.dp), C.muted)
        Column(Modifier.weight(1f)) {
            Text(text, style = T.strong)
            if (!more.isNullOrBlank()) Text(more, style = T.small, color = C.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** What can be done about a notice */
@Composable
private fun Settle(a: Attention, i: Item, ui: Ui, model: AppModel, onEdit: () -> Unit, go: (String) -> Unit) {
    val free = "settle" !in ui.busy
    var trust by rememberSaveable { mutableStateOf(false) }
    var versions by rememberSaveable { mutableStateOf(false) }
    if (versions) VersionSheet(i, model, { versions = false })
    if (trust) {
        Text("Only go on if you know that the developer really changed the key, for example from their own announcement. The next download then counts as the original.", Modifier.padding(top = 8.dp), style = T.small, color = C.onAmberC)
        Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
            Pill("Trust it and build", { trust = false; model.settle(i, trust = true) }, tone = Tone.WARN, enabled = free)
            Pill("Cancel", { trust = false }, tone = Tone.QUIET)
        }
        return
    }
    Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        when (a.kind) {
            "build-failed" -> {
                val other: @Composable (Tone) -> Unit = { if (i.canChange) Pill("Try another version", { versions = true }, tone = it, enabled = i.app.id !in ui.running) }
                if (a.versionSuspected) other(Tone.MAIN)
                Pill("Try again", { model.build(i) }, tone = if (a.versionSuspected && i.canChange) Tone.QUIET else Tone.MAIN, enabled = i.app.id !in ui.running)
                if (!a.versionSuspected) other(Tone.QUIET)
            }
            "signature-changed" -> Pill("Trust the new key", { trust = true })
            "check-failed" -> Pill("Look again", { model.check(i) }, enabled = "check" !in ui.busy)
            else -> Pill("Look at the patches", onEdit)
        }
        i.state.history.maxByOrNull { it.at }?.runId?.takeIf { it > 0 && a.kind == "build-failed" }?.let { run -> Pill("What happened", { go(At.RUN + run) }, tone = Tone.QUIET) }
        Pill("Put it away", { model.settle(i) }, tone = Tone.QUIET, enabled = free)
    }
}

/** What the store says about the app, and where it comes from */
@Composable
private fun About(i: Item, ui: Ui, model: AppModel, onLink: (String) -> Unit) {
    val c = C
    val l = i.app.listing
    if (l.summary.isNotBlank()) Text(l.summary, Modifier.padding(horizontal = 6.dp), color = c.text2)
    if (l.screenshots.isNotEmpty()) {
        var big by remember { mutableStateOf<Int?>(null) }
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
            l.screenshots.forEachIndexed { n, s ->
                AsyncImage(storeImage(ui, model, s), "Picture ${n + 1}", Modifier.height(230.dp).widthIn(min = 90.dp).clip(RoundedCornerShape(20.dp)).background(c.container).clickable { big = n }, contentScale = ContentScale.FillHeight)
            }
        }
        big?.let { n -> Shots(l.screenshots, n, ui, model) { big = null } }
    }
    if (l.description.isNotBlank()) Fold("Description", R.drawable.ic_edit) {
        Rich(l.description)
        if (!l.website.isNullOrBlank() && l.website.startsWith("http")) Pill("Website", { onLink(l.website) }, Modifier.padding(top = 10.dp), Tone.QUIET, R.drawable.ic_open)
    }
    Fold("Source and updates", R.drawable.ic_download) {
        val s = i.app.source
        val origin = Origin(s?.type.orEmpty(), s?.url.orEmpty())
        Fact("From", origin.place)
        Fact("Category", l.category)
        Fact("Built with", toolName(i.app.tool) + (i.state.current?.patchVersion?.let { " $it" } ?: ""))
        Fact("Newest there", i.state.latestAvailable)
        Fact("Built next", i.app.pin?.ifBlank { null }?.let { "$it, always" } ?: i.state.targetVersion)
        Fact("Last looked", ago(i.state.checkedAt))
        Fact("Package", i.pkg)
        Fact("Original key", i.state.sourceCert?.sha256?.firstOrNull()?.take(16)?.chunked(4)?.joinToString(" ")?.uppercase()?.let { "$it, known since ${ago(i.state.sourceCert.firstSeen)}" } ?: "Remembered at the first build")
        if (origin.type != "upload" && origin.url.startsWith("https://")) Pill("Open the source", { onLink(origin.url) }, Modifier.padding(top = 8.dp), Tone.QUIET, R.drawable.ic_open)
    }
}

/** The pictures of an app over the whole screen */
@Composable
private fun Shots(all: List<String>, at: Int, ui: Ui, model: AppModel, onClose: () -> Unit) = Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    val pager = rememberPagerState(at) { all.size }
    HorizontalPager(pager, Modifier.fillMaxSize().background(Color(0xF01B1612)), pageSpacing = 16.dp) { n ->
        Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = onClose), Alignment.Center) {
            AsyncImage(
                storeImage(ui, model, all[n]), "Picture ${n + 1}",
                Modifier.fillMaxSize().padding(18.dp, 60.dp).graphicsLayer { val off = ((pager.currentPage - n) + pager.currentPageOffsetFraction).coerceIn(-1f, 1f); val s = 1 - kotlin.math.abs(off) * .12f; scaleX = s; scaleY = s; rotationZ = off * -3f },
                contentScale = ContentScale.Fit,
            )
        }
    }
}

/** The steps of a running build, with a vine that has grown as far as the build has come. */
@Composable
private fun Building(ui: Ui, i: Item, onClick: () -> Unit) {
    val c = C
    val steps = ui.steps[i.app.id].orEmpty()
    val done = steps.count { it.status == "completed" }
    Card(back = c.plumC, onClick = onClick) {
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
