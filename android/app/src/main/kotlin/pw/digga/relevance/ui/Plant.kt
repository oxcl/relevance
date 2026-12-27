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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import pw.digga.relevance.AppModel
import pw.digga.relevance.PlanUi
import pw.digga.relevance.R
import pw.digga.relevance.Ui
import pw.digga.relevance.data.Draft
import pw.digga.relevance.data.Option
import pw.digga.relevance.data.Patch
import pw.digga.relevance.data.missingCompanion
import pw.digga.relevance.data.newestFirst
import pw.digga.relevance.data.recommended
import pw.digga.relevance.data.target

/** Step two: which patches? The recommended ones are on already, so that one tap is enough. Also changes an app of the store. */
@Composable
fun Plant(ui: Ui, plan: PlanUi, model: AppModel, onBack: () -> Unit, onDone: (String) -> Unit) {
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
    var options by remember { mutableStateOf<Patch?>(null) }
    val shown = remember(patches, query) { patches.filter { it.has(query) } }
    val others = remember(universal, query) { universal.filter { it.has(query) } }
    val count = d.chosen.size + d.own
    val ready = plan.lists != null && !target.clash && gone.isEmpty() && plan.sourceProblem == null && (d.source == null || count > 0) && !(plan.asking && d.id == null)

    Box(Modifier.fillMaxSize().background(c.bg)) {
        LazyColumn(Modifier.fillMaxSize().imePadding(), rememberLazyListState(), contentPadding = PaddingValues(bottom = 200.dp)) {
            item("head") {
                Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(c.oliveC.copy(alpha = if (c.dark) .55f else 1f), c.bg)))) {
                    Column(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        RoundButton(R.drawable.ic_back, "Back", onBack)
                        Row(Modifier.padding(start = 6.dp, end = 6.dp, top = 18.dp, bottom = 10.dp), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
                            val item = d.id?.let { id -> ui.items.find { it.app.id == id } }
                            if (item != null) AppIcon(item, ui.repo.orEmpty(), model.token, 92.dp, Modifier.flies("icon:${d.id}")) else PickIcon(d.pkg, d.name, d.iconUrl, d.iconFile, 92.dp, Modifier.flies("pick:${d.pkg}"))
                            Column(Modifier.weight(1f)) {
                                Text(d.title, Modifier.semantics { heading() }, style = T.title.copy(fontSize = T.section.fontSize * 1.35f, lineHeight = T.section.lineHeight * 1.25f), color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(d.pkg, style = T.small, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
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
                    for ((s, n) in choices) Tool(s.name, "$n ${if (s.tool == "lspatch") "modules" else "patches"}", toolIcon(s.id), d.source?.id == s.id) { p.source(s) }
                    Tool("Unchanged", "No patches", R.drawable.ic_sprout, d.source == null) { p.source(null) }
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
            if (plan.lists != null) item("version") { Version(d, target.version, target.supported, plan.asking, p::pin, p::rename, Modifier.animateItem()) }

            if (patches.isNotEmpty()) item("bar") {
                Column(Modifier.animateItem().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp), Arrangement.spacedBy(12.dp)) {
                    if (patches.size > 8) Field(query, { query = it }, "Search ${patches.size + universal.size} ${if (d.tool == "lspatch") "modules" else "patches"}", R.drawable.ic_search, clear = true)
                    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                        val best = patches.filter { it.recommended }.map { it.name }.toSet()
                        if (best.isNotEmpty()) Chip("Recommended", d.chosen.keys == best, p::recommended)
                        Chip("All", d.chosen.size >= patches.size && patches.all { it.name in d.chosen }) { p.all(patches) }
                        Chip("None", d.chosen.isEmpty(), p::none)
                    }
                }
            }
            items(shown.size, { "s:${shown[it].name}" }, { "patch" }) { PatchRow(shown[it], d.chosen[shown[it].name], p::toggle) { options = it } }
            if (patches.isNotEmpty() && shown.isEmpty() && others.isEmpty()) item("nothing") { Text("Nothing matches “$query”.", Modifier.animateItem().padding(22.dp), color = c.muted) }
            if (d.own > 0) item("own") { Text(if (d.own == 1) "One patch of your own is added on top. You can change it on the website." else "${d.own} patches of your own are added on top. You can change them on the website.", Modifier.animateItem().padding(horizontal = 22.dp, vertical = 10.dp), style = T.small, color = c.muted) }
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
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(0f to c.bg.copy(alpha = 0f), .2f to c.bg.copy(alpha = .94f), 1f to c.bg)).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 26.dp, bottom = 14.dp)) {
            AnimatedVisibility(plan.saveProblem != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Notice("It couldn't be saved", plan.saveProblem, Modifier.padding(bottom = 10.dp), c.errorC, c.error, R.drawable.ic_error)
            }
            if (d.source != null && patches.isNotEmpty() || plan.saving) Vine(if (plan.saving) null else (d.chosen.size.toFloat() / patches.size).coerceIn(0f, 1f), Modifier.fillMaxWidth().padding(horizontal = 6.dp).height(28.dp))
            Row(Modifier.padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (d.source != null) {
                    AnimatedContent(count, transitionSpec = {
                        val up = targetState > initialState
                        (slideInVertically { if (up) it else -it } + fadeIn()) togetherWith (slideOutVertically { if (up) -it else it } + fadeOut())
                    }, label = "count") { Text("$it", style = T.strong, color = c.ink) }
                    Text(" ${if (count == 1) word else if (word == "patch") "patches" else "modules"}", style = T.strong, color = c.ink)
                } else Text("Exactly as its developer made it", style = T.strong, color = c.ink)
                Text(target.version?.let { "Version $it" }.orEmpty(), Modifier.weight(1f), style = T.small, color = c.muted, textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val hint = when {
                plan.saving -> "Saving to your store"
                plan.lists == null || plan.asking && d.id == null -> "One moment"
                d.source != null && count == 0 -> "Turn on at least one $word"
                else -> if (d.id == null) "Add and build" else "Save and build"
            }
            Pill(hint, p::save, Modifier.fillMaxWidth(), icon = if (ready && !plan.saving) R.drawable.ic_sprout else null, big = true, enabled = ready && !plan.saving)
        }
        plan.saved?.let { id -> Planted(d.title, d.id != null, companion?.name.takeIf { d.companion }) { onDone(id) } }
    }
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
        Image(painterResource(icon), null, Modifier.padding(bottom = 6.dp).size(34.dp).graphicsLayer { rotationZ = lift * -7f; scaleX = 1 + lift * .14f; scaleY = scaleX }, colorFilter = if (own) ColorFilter.tint(if (on) c.onOliveC else c.muted) else null)
        Text(name, style = T.strong, color = if (on) c.onOliveC else c.ink)
        Text(text, style = T.small, color = if (on) c.onOliveC.copy(alpha = .8f) else c.muted)
    }
}

@Composable
private fun Chip(text: String, on: Boolean, onClick: () -> Unit) {
    val c = C
    val back by animateColorAsState(if (on) c.olive else c.container, label = "back")
    val round by animateFloatAsState(if (on) 13f else 22f, spring(.5f, 400f), label = "round")
    Text(text, Modifier.clip(RoundedCornerShape(round.dp)).background(back).toggleable(on, role = Role.RadioButton) { onClick() }.padding(horizontal = 16.dp, vertical = 10.dp), style = T.strong, color = if (on) c.onOlive else c.text2)
}

/** A switch that buds: closed it is a ring, on it fills and puts out two leaves. */
@Composable
private fun Bud(on: Boolean, color: Color = C.olive) {
    val c = C
    val p by animateFloatAsState(if (on) 1f else 0f, spring(.42f, 260f), label = "bud")
    Canvas(Modifier.size(36.dp)) {
        val r = 13.dp.toPx()
        drawCircle(c.outline, r, style = Stroke(2.2.dp.toPx()), alpha = (1 - p).coerceIn(0f, 1f))
        drawCircle(color, r * p.coerceAtLeast(0f))
        if (p > .15f) {
            val front = if (c.dark) c.bg else Color(0xFFFFFAF0)
            val foot = Offset(center.x, center.y + 5.5.dp.toPx())
            leaf(foot, 11.dp.toPx() * p, -112f, front)
            leaf(foot, 9.dp.toPx() * ((p - .15f) / .85f), -34f, front)
        }
    }
}

@Composable
private fun LazyItemScope.PatchRow(p: Patch, options: JsonObject?, onToggle: (Patch) -> Unit, onOptions: (Patch) -> Unit) {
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
            if (!p.description.isNullOrBlank()) Text(p.description, style = T.small, color = c.muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        AnimatedVisibility(on && p.options.isNotEmpty(), enter = scaleIn(spring(.5f, 500f)) + fadeIn(), exit = scaleOut() + fadeOut()) {
            RoundButton(R.drawable.ic_tune, "Options of ${p.name}", { onOptions(p) }, back = if (options.isNullOrEmpty()) Color.Transparent else c.amberC)
        }
    }
}

@Composable
private fun Version(d: Draft, picked: String?, supported: List<String>?, asking: Boolean, pin: (String?) -> Unit, rename: (String) -> Unit, modifier: Modifier) {
    val c = C
    var open by rememberSaveable { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) 180f else 0f, spring(.6f, 300f), label = "turn")
    Card(modifier.padding(horizontal = 16.dp, vertical = 5.dp).animateContentSize(spring(.85f, 320f))) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { open = !open }.padding(4.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Version and name", style = T.strong, color = c.ink)
                val what = when {
                    d.pin != null -> "Stays on ${d.pin}"
                    supported != null && picked != null -> "$picked, the newest that fits the patches"
                    picked != null -> "$picked, always the newest"
                    asking -> "Looking for versions"
                    else -> "Always the newest"
                }
                Text(if (d.rename.isBlank() || d.rename == d.name) what else "$what, called ${d.rename}", style = T.small, color = c.muted)
            }
            Icon(painterResource(R.drawable.ic_more), null, Modifier.size(22.dp).graphicsLayer { rotationZ = turn }, c.muted)
        }
        if (open) Column(Modifier.padding(top = 12.dp), Arrangement.spacedBy(12.dp)) {
            Field(d.rename, rename, "Called ${d.name}", R.drawable.ic_sprout, back = c.container, clear = true)
            val all = remember(supported, d.info, d.pin) { newestFirst((if (d.info?.versions != null && supported != null) supported.filter { it in d.info.versions }.ifEmpty { supported } else supported ?: d.info?.versions.orEmpty()) + listOfNotNull(d.pin)).take(20) }
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Chip("Newest", d.pin == null) { pin(null) }
                all.forEach { v -> Chip(v, d.pin == v) { pin(v) } }
            }
            Text(if (d.pin == null) "New versions are built by themselves." else "The app stays on this version until you choose another.", style = T.small, color = c.muted)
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
private fun Planted(name: String, changed: Boolean, companion: String?, onDone: () -> Unit) {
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
            Text(if (companion != null) "GitHub is building it now, and $companion with it." else "GitHub is building it now.", Modifier.padding(top = 8.dp), color = c.onOliveC, textAlign = TextAlign.Center)
        }
    }
}
