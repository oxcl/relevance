package pw.digga.relevance.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.hypot
import kotlin.math.min
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import pw.digga.relevance.AppModel
import pw.digga.relevance.At
import pw.digga.relevance.PlanUi
import pw.digga.relevance.R
import pw.digga.relevance.Saved
import pw.digga.relevance.Ui
import pw.digga.relevance.data.newestFirst
import pw.digga.relevance.data.together
import pw.digga.relevance.data.toolName
import pw.digga.relevance.data.bundleTool
import pw.digga.relevance.data.Change
import pw.digga.relevance.data.CustomPatch
import pw.digga.relevance.data.Draft
import pw.digga.relevance.data.GitHub
import pw.digga.relevance.data.Kind
import pw.digga.relevance.data.Option
import pw.digga.relevance.data.Patch
import pw.digga.relevance.data.isPackage
import pw.digga.relevance.data.missingCompanion
import pw.digga.relevance.data.newestFirst
import pw.digga.relevance.data.recommended
import pw.digga.relevance.data.target
import pw.digga.relevance.install.items

/** Step two: which patches? The recommended ones are on already, so that one tap is enough. Also changes an app of the store. */
@Composable
fun Plant(ui: Ui, plan: PlanUi, model: AppModel, onBack: () -> Unit, go: (String) -> Unit, onDone: (String) -> Unit) {
    val c = C
    // the page stays as it is while it slides away
    val kept = remember { arrayOfNulls<Draft>(1) }
    val d = (plan.draft ?: kept[0] ?: return).also { kept[0] = it }
    val p = model.plan
    val index = plan.index(d.source)
    val patches = remember(index, d.pkg) { plan.patches(d) }
    val universal = remember(index) { index?.patches.orEmpty().filter { it.universal && d.tool != "lspatch" } }
    val choices = remember(plan.lists, d.pkg) { p.choices(d, plan.lists) }
    val target = remember(index, d.chosen, d.info, d.pin) { target(index.takeIf { d.tool != "lspatch" }, d.pkg, d.chosen.keys, d.info?.versions, d.pin) }
    val gone = remember(index, d.chosen) { plan.gone(d) }
    val companion = remember(d.tool, d.chosen, ui.items) { missingCompanion(d.tool, d.chosen.keys, ui.items.map { it.app }) }
    val word = if (d.tool == "lspatch") "module" else "patch"
    var query by rememberSaveable { mutableStateOf("") }
    var more by rememberSaveable { mutableStateOf(false) }
    var custom by remember { mutableStateOf<CustomPatch?>(null) }
    var options by remember { mutableStateOf<Patch?>(null) }
    val every = remember(patches, d.pkg) { together(patches, d.pkg).map { it.name } }
    // patches for another version of the app than most come last, and say so
    val shown = remember(patches, query) { patches.filter { it.has(query) }.sortedBy { it.name !in every } }
    val others = remember(universal, query) { universal.filter { it.has(query) } }
    val count = d.count
    val clash = remember(ui.items, d.finalPkg) { ui.items.find { it.app.id != d.id && it.pkg == d.finalPkg } }
    val wrong = d.newPkg.isNotBlank() && !isPackage(d.newPkg)
    val same = d.id != null && !p.unsaved && plan.saved == null
    val ready = !same && clash == null && !wrong && plan.lists != null && !target.clash && gone.isEmpty() && plan.sourceProblem == null && (d.source == null || count > 0) && !(plan.asking && d.was == null)

    Box(Modifier.fillMaxSize().background(c.bg)) {
        val list = rememberLazyListState()
        LazyColumn(Modifier.fillMaxSize().underClock { list.moved() }.imePadding(), list, contentPadding = PaddingValues(bottom = 200.dp)) {
            item("head") {
                Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(c.oliveC.copy(alpha = if (c.dark) .55f else 1f), c.bg)))) {
                    Column(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        RoundButton(R.drawable.ic_back, "Back", onBack)
                        Row(Modifier.padding(start = 6.dp, end = 6.dp, top = 18.dp, bottom = 10.dp), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
                            val drawn = d.icon?.files?.whole
                            val item = (d.id ?: d.was?.id)?.takeIf { d.icon == null && !d.moved }?.let { id -> ui.items.find { it.app.id == id } }
                            if (item != null) AppIcon(item, ui.repo.orEmpty(), model.token, 92.dp, Modifier.flies("icon:${d.id}")) else PickIcon(d.pkg, d.name, d.iconUrl ?: d.info?.iconUrl, drawn ?: d.iconFile, 92.dp, Modifier.flies("pick:${d.pkg}"))
                            Column(Modifier.weight(1f)) {
                                Text(d.title, Modifier.semantics { heading() }, style = T.title.copy(fontSize = T.section.fontSize * 1.35f, lineHeight = T.section.lineHeight * 1.25f), color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(d.finalPkg, style = T.small, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            item("about") {
                Row(Modifier.animateItem().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp)) {
                    Pill("Icon", { go(At.ICON) }, tone = Tone.QUIET, icon = R.drawable.ic_palette)
                    Pill("Store page", { go(At.TEXTS) }, tone = Tone.QUIET, icon = R.drawable.ic_storefront)
                    Pill("From ${d.origin.place.let { if (it == "Your own file") "your file" else if (it == "A link") "a link" else it }}", { go(At.FROM) }, tone = Tone.QUIET, icon = R.drawable.ic_download)
                }
            }
            if (clash != null) item("taken") {
                Notice("${clash.app.title} has the same package", "Android can only have one of them. Give this one another package name, and both fit on the phone.", side().animateItem(), icon = R.drawable.ic_swap) {
                    Pill("Give it another", { p.repackage(otherPackage(d, ui)) }, Modifier.padding(top = 8.dp), Tone.WARN)
                }
            }
            if (d.source != null && !d.source.builtin && ui.snapshot?.config?.patchSources.orEmpty().none { it.id == d.source.id }) item("newlist") {
                Notice("${d.source.name} is added to your patch lists", "The patches come from ${d.source.url.removePrefix("https://")}. Only use it if you trust the people behind it.", side().animateItem(), c.plumC, c.plum, R.drawable.ic_extension)
            }
            plan.sourceProblem?.let { e ->
                item("source") { Notice("The app can't be downloaded", e, side().animateItem(), c.errorC, c.error, R.drawable.ic_error) { Pill("Try again", p::retry, Modifier.padding(top = 8.dp), Tone.QUIET) } }
            }
            if (plan.listProblem != null) item("lists") { Notice("The patches couldn't be loaded", plan.listProblem, side().animateItem(), c.errorC, c.error, R.drawable.ic_error) { Pill("Try again", p::load, Modifier.padding(top = 8.dp), Tone.QUIET) } }
            else if (plan.lists == null) item("wait") {
                Column(Modifier.animateItem().fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) { Sprout(rememberGrowth(1800), Modifier.size(80.dp)) }
            }
            if (plan.lists != null) item("tools") {
                Row(Modifier.animateItem().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(10.dp)) {
                    for ((s, n) in choices) Tool(s.name, if (n == 0) "Only your own" else "$n ${if (s.tool == "lspatch") "modules" else "patches"}", toolIcon(s.id), d.source?.id == s.id) { p.source(s) }
                    Tool("Unchanged", "No patches", R.drawable.ic_sprout, d.source == null) { p.source(null) }
                }
            }
            if (d.source?.builtin == true && d.source.by != null) item("by") {
                Text("${d.source.name} is made by ${d.source.by}, not by Relevance or ${toolName(d.tool)}. Its patches run inside ${d.name}.", Modifier.animateItem().padding(horizontal = 22.dp, vertical = 6.dp), style = T.small, color = c.muted)
            }
            d.own.find { o -> o.enabled && d.tool != "lspatch" && d.tool != "none" && bundleTool(o.url).let { it != null && it != d.tool } }?.let { o ->
                val tool = toolName(bundleTool(o.url)!!)
                item("tool") {
                    Notice("${o.name} needs $tool", "It is a patch file for $tool, and an app is built with one tool. The patches from ${toolName(d.tool)} are taken out when you switch.", side().animateItem(), icon = R.drawable.ic_swap) { Pill("Switch to $tool", { p.switchFor(o) }, Modifier.padding(top = 8.dp), Tone.WARN) }
                }
            }
            if (gone.isNotEmpty()) item("gone") {
                Notice(if (gone.size == 1) "One patch is no longer offered" else "${gone.size} patches are no longer offered", gone.joinToString(), side().animateItem(), icon = R.drawable.ic_warning) { Pill("Tidy up", p::mend, Modifier.padding(top = 8.dp), Tone.WARN) }
            }
            if (target.clash) item("clash") {
                Notice("These patches don't go together", "No version of the app works with all of them. Turn some off.", side().animateItem(), c.errorC, c.error, R.drawable.ic_error) { Pill("Use the recommended ones", p::recommended, Modifier.padding(top = 8.dp), Tone.QUIET) }
            }
            if (companion != null) item("companion") {
                Card(side().animateItem(), c.plumC) {
                    Row(Modifier.fillMaxWidth().toggleable(d.companion, role = Role.Checkbox, onValueChange = p::companion), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Also add ${companion.name}", style = T.name, color = c.plum)
                            Text("${d.name} needs it for the sign-in to Google. Install both on your phone.", style = T.small, color = c.plum)
                        }
                        Bud(d.companion, c.plum)
                    }
                }
            }
            if (plan.lists != null) item("version") { Version(d, target.version, target.supported, plan.asking, p::pin, p::rename, p::repackage, { p.repackage(otherPackage(d, ui)) }, wrong, Modifier.animateItem()) }

            if (patches.isNotEmpty()) item("bar") {
                Column(Modifier.animateItem().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp), Arrangement.spacedBy(12.dp)) {
                    if (patches.size > 8) Field(query, { query = it }, "Search ${patches.size + universal.size} ${if (d.tool == "lspatch") "modules" else "patches"}", R.drawable.ic_search, clear = true)
                    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                        val best = together(patches.filter { it.recommended }, d.pkg).map { it.name }.toSet()
                        if (best.isNotEmpty()) Chip("Recommended", d.chosen.keys == best, p::recommended)
                        Chip("All", every.all { it in d.chosen }) { p.all(patches) }
                        Chip("None", d.chosen.isEmpty(), p::none)
                    }
                }
            }
            items(shown.size, { "s:${shown[it].name}" }, { "patch" }) { PatchRow(shown[it], d.chosen[shown[it].name], p::toggle, shown[it].versions(d.pkg)?.takeIf { _ -> shown[it].name !in every }?.let { v -> newestFirst(v).first() }) { options = it } }
            if (patches.isNotEmpty() && shown.isEmpty() && others.isEmpty()) item("nothing") { Text("Nothing matches “$query”.", Modifier.animateItem().padding(22.dp), color = c.muted) }
            if (d.source != null) {
                item("own") {
                    Row(Modifier.animateItem().padding(start = 22.dp, end = 16.dp, top = 14.dp, bottom = 4.dp).fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Your own $word${if (word == "patch") "es" else "s"}", style = T.name, color = c.ink)
                            Text("From a file or a repository", style = T.small, color = c.muted)
                        }
                        RoundButton(R.drawable.ic_add, "Add your own $word", { custom = CustomPatch() })
                    }
                }
                items(d.own.size, { "o:${d.own[it].id}" }, { "own" }) { n -> val o = d.own[n]; OwnRow(o, { p.own(o.copy(enabled = it)) }) { custom = o } }
            }
            if (universal.isNotEmpty()) {
                item("more") {
                    val turn by animateFloatAsState(if (more) 180f else 0f, spring(.6f, 300f), label = "turn")
                    Row(Modifier.animateItem().padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable { more = !more }.padding(horizontal = 6.dp, vertical = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Patches for any app", style = T.name, color = c.ink)
                            Text("Not made for ${d.name}, so they may not work", style = T.small, color = c.muted)
                        }
                        Icon(painterResource(R.drawable.ic_more), null, Modifier.size(24.dp).graphicsLayer { rotationZ = turn }, c.muted)
                    }
                }
                if (more || query.isNotBlank()) items(others.size, { "u:${others[it].name}" }, { "patch" }) { PatchRow(others[it], d.chosen[others[it].name], p::toggle) { options = it } }
            }
        }

        // the vine along the bottom grows a leaf for the patches that are on
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fadesAbove().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 26.dp, bottom = 14.dp)) {
            AnimatedVisibility(plan.saveProblem != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Notice("It couldn't be saved", plan.saveProblem, Modifier.padding(bottom = 10.dp), c.errorC, c.error, R.drawable.ic_error)
            }
            if (d.source != null && patches.isNotEmpty() || plan.saving) Vine(if (plan.saving) plan.sending else (d.chosen.size.toFloat() / patches.size).coerceIn(0f, 1f), Modifier.fillMaxWidth().padding(horizontal = 6.dp).height(28.dp))
            Row(Modifier.padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (d.source != null) {
                    AnimatedContent(count, transitionSpec = {
                        val up = targetState > initialState
                        (slideInVertically { if (up) it else -it } + fadeIn()) togetherWith (slideOutVertically { if (up) -it else it } + fadeOut())
                    }, label = "count") { Text("$it", style = T.strong, color = c.ink) }
                    Text(" ${if (count == 1) word else if (word == "patch") "patches" else "modules"}", style = T.strong, color = c.ink)
                } else Text(if (d.rename.isBlank() && d.newPkg.isBlank() && d.icon?.files == null && d.was?.customize?.icon == null) "Exactly as its developer made it" else "No patches", style = T.strong, color = c.ink)
                Text(target.version?.let { "Version $it" }.orEmpty(), Modifier.weight(1f), style = T.small, color = c.muted, textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val hint = when {
                plan.sending != null -> "Uploading, ${(plan.sending * 100).toInt()} %"
                plan.saving -> "Saving to your store"
                same -> "Nothing changed yet"
                clash != null || wrong -> "It needs another package name"
                plan.lists == null || plan.asking && d.was == null -> "One moment"
                d.source != null && count == 0 -> "Turn on at least one $word"
                else -> if (d.id == null) "Add and build" else if (d.rebuilds) "Save and build" else "Save"
            }
            Pill(hint, p::save, Modifier.fillMaxWidth(), icon = if (ready && !plan.saving) R.drawable.ic_sprout else null, big = true, enabled = ready && !plan.saving)
        }
        plan.saved?.let { s -> Planted(d.title, d.id != null, s) { onDone(s.id) } }
    }
    custom?.let { o -> Own(o, d.tool, { if (bundleTool(it.url).let { t -> t == null || t == d.tool }) p.own(it) else p.switchFor(it); custom = null }, if (o.id.isEmpty()) null else ({ p.dropOwn(o); custom = null })) { custom = null } }
    options?.let { o -> Options(o, d.chosen[o.name], { k, v -> p.option(o, k, v) }) { options = null } }
}

private fun Patch.has(q: String) = q.isBlank() || q.trim().lowercase().let { it in name.lowercase() || it in description.orEmpty().lowercase() }
private fun side() = Modifier.padding(horizontal = 16.dp, vertical = 5.dp)

@Composable
private fun Tool(name: String, text: String, icon: Int, on: Boolean, onClick: () -> Unit) {
    val c = C
    val press = remember { MutableInteractionSource() }
    val down by press.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down) .94f else 1f, spring(.45f, Spring.StiffnessMedium), label = "press")
    val back by animateColorAsState(if (on) c.oliveC else c.surface, label = "back")
    val lift by animateFloatAsState(if (on) 1f else 0f, spring(.45f, 380f), label = "lift")
    Column(
        Modifier.graphicsLayer { scaleX = scale; scaleY = scale }.widthIn(min = 118.dp).clip(RoundedCornerShape(24.dp)).background(back).toggleable(on, press, ripple(), role = Role.RadioButton) { onClick() }.padding(16.dp),
        Arrangement.spacedBy(2.dp),
    ) {
        val own = icon == R.drawable.ic_extension || icon == R.drawable.ic_sprout
        Image(painterResource(icon), null, Modifier.padding(bottom = 6.dp).size(34.dp).clip(RoundedCornerShape(10.dp)).graphicsLayer { rotationZ = lift * -7f; scaleX = 1 + lift * .14f; scaleY = scaleX }, colorFilter = if (own) ColorFilter.tint(if (on) c.onOliveC else c.muted) else null)
        Text(name, style = T.strong, color = if (on) c.onOliveC else c.ink)
        Text(text, style = T.small, color = if (on) c.onOliveC.copy(alpha = .8f) else c.muted)
    }
}

/** A switch that buds: closed it is a ring, on it fills and puts out two leaves. */
@Composable
fun Bud(on: Boolean, color: Color = C.olive) {
    val c = C
    val p by animateFloatAsState(if (on) 1f else 0f, spring(.42f, 260f), label = "bud")
    Canvas(Modifier.size(36.dp)) {
        val r = 13.dp.toPx()
        drawCircle(c.outline, r, style = Stroke(2.2.dp.toPx()), alpha = (1 - p).coerceIn(0f, 1f))
        drawCircle(color, r * p.coerceAtLeast(0f))
        if (p > .15f) {
            val front = if (c.dark) c.bg else Color(0xFFFFFAF0)
            val foot = Offset(center.x, center.y + 5.5.dp.toPx())
            // two leaves on a short stem, like the logo
            drawLine(front, foot, Offset(foot.x, foot.y - 5.dp.toPx() * p), 1.7.dp.toPx(), StrokeCap.Round)
            leaf(Offset(foot.x, foot.y - 2.dp.toPx() * p), 9.5.dp.toPx() * p, -142f, front)
            leaf(Offset(foot.x, foot.y - 4.dp.toPx() * p), 9.5.dp.toPx() * ((p - .15f) / .85f), -30f, front)
        }
    }
}

@Composable
private fun LazyItemScope.PatchRow(p: Patch, options: JsonObject?, onToggle: (Patch) -> Unit, only: String? = null, onOptions: (Patch) -> Unit) {
    val c = C
    val on = options != null
    val haptic = LocalHapticFeedback.current
    val back by animateColorAsState(if (on) c.surface else c.surface.copy(alpha = .45f), label = "back")
    Row(
        Modifier.animateItem().padding(horizontal = 16.dp, vertical = 3.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(back)
            .toggleable(on, role = Role.Switch) { haptic.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff); onToggle(p) }
            .padding(start = 10.dp, end = 6.dp, top = 11.dp, bottom = 11.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
    ) {
        Bud(on)
        Column(Modifier.weight(1f)) {
            Text(p.name, style = T.strong, color = c.ink)
            if (only != null) Text("Only for version $only", style = T.small, color = c.terra)
            if (!p.description.isNullOrBlank()) Text(p.description, style = T.small, color = c.muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        AnimatedVisibility(on && p.options.isNotEmpty(), enter = scaleIn(spring(.5f, 500f)) + fadeIn(), exit = scaleOut() + fadeOut()) {
            RoundButton(R.drawable.ic_tune, "Options of ${p.name}", { onOptions(p) }, back = if (options.isNullOrEmpty()) Color.Transparent else c.amberC)
        }
    }
}

/** Another package name that is still free */
private fun otherPackage(d: Draft, ui: Ui): String {
    val base = "${d.pkg}.${d.rename.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }.take(12).let { if (it.isEmpty() || it[0].isDigit()) "mod" else it }}"
    val taken = ui.items.map { it.pkg }.toSet()
    return generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base$it" }.first { it !in taken }
}

@Composable
private fun LazyItemScope.OwnRow(o: CustomPatch, onToggle: (Boolean) -> Unit, onEdit: () -> Unit) {
    val c = C
    val back by animateColorAsState(if (o.enabled) c.surface else c.surface.copy(alpha = .45f), label = "back")
    Row(
        Modifier.animateItem().padding(horizontal = 16.dp, vertical = 3.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(back).toggleable(o.enabled, role = Role.Switch, onValueChange = onToggle).padding(start = 10.dp, end = 6.dp, top = 11.dp, bottom = 11.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
    ) {
        Bud(o.enabled)
        Column(Modifier.weight(1f)) {
            Text(o.name, style = T.strong, color = c.ink)
            Text(o.description?.ifBlank { null } ?: o.url.removePrefix("https://"), style = T.small, color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        RoundButton(R.drawable.ic_edit, "Change ${o.name}", onEdit, back = Color.Transparent)
    }
}

/** A patch or module of the user's own. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Own(o: CustomPatch, tool: String, onSave: (CustomPatch) -> Unit, onDelete: (() -> Unit)?, onClose: () -> Unit) {
    val c = C
    val module = tool == "lspatch"
    var name by remember { mutableStateOf(o.name) }
    var text by remember { mutableStateOf(o.description.orEmpty()) }
    var url by remember { mutableStateOf(o.url) }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(true), containerColor = c.bg) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 20.dp).padding(bottom = 28.dp), Arrangement.spacedBy(12.dp)) {
            Text(if (module) "Your own module" else "Your own patch", style = T.section, color = c.ink)
            Field(name, { name = it }, if (module) "Name" else "Its exact name, like in the patch file", R.drawable.ic_extension, sentences = true)
            if (!module) Field(text, { text = it }, "What it does", R.drawable.ic_edit, sentences = true)
            Field(url, { url = it.trim() }, if (module) "https://github.com/owner/module" else "https://github.com/owner/patches", R.drawable.ic_link)
            Text(if (module) "A repository with releases, or the address of an APK." else "A repository with releases, or the address of a ${if (tool == "morphe") ".mpp" else ".rvp"} file.", Modifier.padding(horizontal = 6.dp), style = T.small, color = c.muted)
            val other = bundleTool(url)?.takeIf { !module && it != tool }?.let(::toolName)
            AnimatedVisibility(other != null) { Notice("This is a patch for ${other.orEmpty()}", "An app is built with one tool. The patches from ${toolName(tool)} are taken out when you switch.", icon = R.drawable.ic_swap) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Pill(if (other != null) "Switch to $other" else "Save", { onSave(o.copy(id = o.id.ifEmpty { "c${System.currentTimeMillis().toString(36)}" }, name = name.trim(), description = text.trim().ifEmpty { null }, url = url)) }, enabled = name.isNotBlank() && url.startsWith("https://"))
                if (onDelete != null) Pill("Delete", onDelete, tone = Tone.WARN, icon = R.drawable.ic_delete)
            }
        }
    }
}

@Composable
private fun Version(d: Draft, picked: String?, supported: List<String>?, asking: Boolean, pin: (String?) -> Unit, rename: (String) -> Unit, repackage: (String) -> Unit, suggest: () -> Unit, wrong: Boolean, modifier: Modifier) {
    val c = C
    var open by rememberSaveable { mutableStateOf(d.copy) }
    val turn by animateFloatAsState(if (open) 180f else 0f, spring(.6f, 300f), label = "turn")
    Card(modifier.padding(horizontal = 16.dp, vertical = 5.dp).animateContentSize(spring(.85f, 320f))) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { open = !open }.padding(4.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Version and name", style = T.strong, color = c.ink)
                val what = when {
                    d.origin.type == "upload" -> "${d.origin.version ?: picked ?: "The version"} from your file"
                    d.pin != null -> "Stays on ${d.pin}"
                    supported != null && picked != null -> "$picked, the newest that fits the patches"
                    picked != null -> "$picked, always the newest"
                    asking -> "Looking for versions"
                    else -> "Always the newest"
                }
                Text(listOfNotNull(what, d.rename.takeIf { it.isNotBlank() && it != d.name }?.let { "called $it" }, "own package".takeIf { d.newPkg.isNotBlank() && d.newPkg != d.pkg }).joinToString(", "), style = T.small, color = c.muted)
            }
            Icon(painterResource(R.drawable.ic_more), null, Modifier.size(22.dp).graphicsLayer { rotationZ = turn }, c.muted)
        }
        if (open) Column(Modifier.padding(top = 12.dp), Arrangement.spacedBy(12.dp)) {
            Field(d.rename, rename, "Called ${d.name}", R.drawable.ic_sprout, back = c.container, clear = true, sentences = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Field(d.newPkg, repackage, d.pkg, R.drawable.ic_layers, Modifier.weight(1f), back = c.container, clear = true)
                if (d.newPkg.isBlank()) RoundButton(R.drawable.ic_stars, "Suggest another package", suggest, back = c.amberC)
            }
            Text(if (wrong) "A package name looks like com.example.app." else "With another package name the app fits next to the original one. Some apps notice that and stop working.", style = T.small, color = if (wrong) c.error else c.muted)
            val all = remember(supported, d.info, d.pin) { newestFirst((if (d.info?.versions != null && supported != null) supported.filter { it in d.info.versions }.ifEmpty { supported } else supported ?: d.info?.versions.orEmpty()) + listOfNotNull(d.pin)).distinct() }
            var find by rememberSaveable { mutableStateOf("") }
            val found = remember(all, find) { all.filter { it.startsWith(find.trim()) } }
            if (d.origin.type != "upload" && all.size > 12) Field(find, { find = it }, "Find a version", R.drawable.ic_search, back = c.container, clear = true)
            if (d.origin.type != "upload") LazyRow(state = rememberLazyListState(all.indexOf(d.pin) + 1), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (find.isBlank()) item("newest") { Chip("Newest", d.pin == null) { pin(null) } }
                items(found, { it }) { v -> Box(Modifier.animateItem()) { Chip(v, d.pin == v) { pin(v) } } }
                if (found.isEmpty() && find.isNotBlank()) item("none") { Text("There is no version ${find.trim()} to get.", Modifier.animateItem(), style = T.small, color = c.muted) }
            }
            Text(if (d.origin.type == "upload") "For another version, choose a newer file under \"From your file\"." else if (d.pin == null) "New versions are built by themselves." else "The app stays on this version until you choose another.", style = T.small, color = c.muted)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Options(p: Patch, set: JsonObject?, onSet: (Option, JsonElement?) -> Unit, onClose: () -> Unit) {
    val c = C
    val sheet = rememberModalBottomSheetState(true)
    ModalBottomSheet(onClose, sheetState = sheet, containerColor = c.bg) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 20.dp).padding(bottom = 28.dp), Arrangement.spacedBy(20.dp)) {
            Text(p.name, style = T.section, color = c.ink)
            for (o in p.options) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val v = set?.get(o.key) ?: o.default
                val on = v is JsonPrimitive && v.contentOrNull == "true"
                val switch = o.kind == Option.Kind.SWITCH
                Row(if (switch) Modifier.fillMaxWidth().toggleable(on, role = Role.Switch) { onSet(o, JsonPrimitive(it)) } else Modifier, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text((o.title ?: o.key) + if (o.required) " (required)" else "", style = T.strong, color = c.ink)
                        if (!o.description.isNullOrBlank()) Text(o.description, style = T.small, color = c.muted)
                    }
                    if (switch) Bud(on)
                }
                when (o.kind) {
                    Option.Kind.SWITCH -> {}
                    Option.Kind.CHOICE -> Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { o.values!!.forEach { (label, x) -> Chip(label, x == v) { onSet(o, x) } } }
                    else -> {
                        val number = o.kind == Option.Kind.NUMBER
                        val list = o.kind == Option.Kind.LIST
                        // what is typed stays as it was typed, also while it isn't a number yet
                        var text by rememberSaveable(p.name, o.key) { mutableStateOf(when (v) { null, JsonNull -> ""; is JsonArray -> v.joinToString("\n") { (it as? JsonPrimitive)?.contentOrNull.orEmpty() }; is JsonPrimitive -> v.content; else -> v.toString() }) }
                        Field(text, { t ->
                            text = t
                            onSet(o, when {
                                t.isBlank() -> null
                                number -> (t.trim().toLongOrNull() ?: t.trim().toDoubleOrNull())?.let(::JsonPrimitive)
                                list -> JsonArray(t.lines().filter { it.isNotBlank() }.map { JsonPrimitive(it.trim()) })
                                else -> JsonPrimitive(t)
                            })
                        }, if (list) "One per line" else "Not set", R.drawable.ic_tune, back = c.container, number = number, lines = if (list) 5 else 1)
                    }
                }
            }
        }
    }
}

/** The page is flooded from the button on, and the plant comes up. */
@Composable
private fun Planted(name: String, changed: Boolean, saved: Saved, onDone: () -> Unit) {
    val c = C
    val flood = remember { Animatable(0f) }
    val grow = remember { Animatable(0f) }
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(Unit) {
        launch { flood.animateTo(1f, spring(1f, 90f)) }
        delay(220)
        launch { grow.animateTo(1f, tween(1250)) }
        delay(700)
        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
        delay(1300)
        onDone()
    }
    Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = {}), Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val from = Offset(size.width / 2, size.height - 60.dp.toPx())
            drawCircle(c.oliveC, hypot(size.width, size.height) * flood.value, from)
        }
        Column(Modifier.padding(32.dp).graphicsLayer { alpha = (flood.value * 2 - .4f).coerceIn(0f, 1f); translationY = (1 - flood.value) * 60.dp.toPx() }, horizontalAlignment = Alignment.CenterHorizontally) {
            Sprout({ grow.value }, Modifier.size(180.dp))
            Text(if (changed) "$name is changed" else "$name is planted", Modifier.padding(top = 18.dp), style = T.title.copy(textAlign = TextAlign.Center), color = c.onOliveC)
            Text(if (!saved.building) "Your store shows it in a few minutes." else if (saved.companion != null) "GitHub is building it now, and ${saved.companion} with it." else "GitHub is building it now.", Modifier.padding(top = 8.dp), color = c.onOliveC, textAlign = TextAlign.Center)
        }
    }
}
