package pw.digga.relevance.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import kotlinx.serialization.json.put
import pw.digga.relevance.AppModel
import pw.digga.relevance.PlanUi
import pw.digga.relevance.R
import pw.digga.relevance.Ui
import pw.digga.relevance.data.Badge
import pw.digga.relevance.data.CATEGORIES
import pw.digga.relevance.data.Draft
import pw.digga.relevance.data.GitHub
import pw.digga.relevance.data.IconEdit
import pw.digga.relevance.data.Kind
import pw.digga.relevance.data.Label
import pw.digga.relevance.data.Listing
import pw.digga.relevance.data.find
import pw.digga.relevance.data.open
import pw.digga.relevance.data.originFrom
import pw.digga.relevance.data.toHtml
import pw.digga.relevance.data.toMarkup
import pw.digga.relevance.install.items

// The pages that belong to an app while it is added or changed: its icon, its page in the store, and where it comes from.

private val PRESETS = listOf("text:RV", "bolt", "science", "workspace_premium", "settings", "favorite")
private val FRONTS = listOf("#ffffff", "#36271d", "#bf6447", "#e39a3b", "#8a9a45", "#4f7fb0")
private val BACKS = listOf("#ffffff", "#f5d9cc", "#bf6447", "#8a9a45", "#5d5a55", "#2b2420")

/** The icon editor of the website: colors, a badge and a line of text, drawn at once. */
@Composable
fun IconPage(plan: PlanUi, model: AppModel, onBack: () -> Unit) {
    val c = C
    val kept = remember { arrayOfNulls<Draft>(1) }
    val d = (plan.draft ?: kept[0] ?: return).also { kept[0] = it }
    LaunchedEffect(Unit) { model.look.open(d) }
    val ui by model.look.ui.collectAsState()
    val e = ui.edit
    val set: (IconEdit) -> Unit = { model.look.change(d.title, it) }
    var part by rememberSaveable { mutableStateOf(0) }
    val context = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) model.look.picture(it, d.title) }
    Column(Modifier.fillMaxSize().background(c.bg)) {
        // the icon stays in sight while the controls below it move
        Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(c.amberC.copy(alpha = if (c.dark) .7f else 1f), c.bg))).statusBarsPadding().padding(16.dp, 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                RoundButton(R.drawable.ic_back, "Back", onBack)
                AnimatedVisibility(ui.changed, enter = scaleIn(spring(.5f, 500f)) + fadeIn(), exit = scaleOut() + fadeOut()) { Pill("Original icon", { model.look.reset(d) }, tone = Tone.QUIET, icon = R.drawable.ic_history) }
            }
            Row(Modifier.padding(top = 4.dp, bottom = 14.dp), Arrangement.spacedBy(22.dp), Alignment.CenterVertically) {
                val b = ui.drawn?.asImageBitmap()
                val pop = remember { Animatable(1f) }
                LaunchedEffect(e.badge.icon, e.badge.corner, e.text.position, ui.upload) { if (ui.drawn != null) { pop.snapTo(.94f); pop.animateTo(1f, spring(.35f, 420f)) } }
                Box(Modifier.size(148.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }.shadow(16.dp, RoundedCornerShape(40.dp)).clip(RoundedCornerShape(40.dp)).background(c.container), Alignment.Center) {
                    if (b != null) Image(b, "Icon preview", Modifier.fillMaxSize()) else Sprout(rememberGrowth(1500), Modifier.size(56.dp))
                }
                if (b != null) Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(b, null, Modifier.size(60.dp).clip(CircleShape))
                    Image(b, null, Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)))
                    Image(b, null, Modifier.size(22.dp).clip(RoundedCornerShape(6.dp)))
                }
            }
            Choice(listOf("Picture", "Badge", "Text"), part) { part = it }
        }
        AnimatedContent(part, Modifier.weight(1f), transitionSpec = { val s = if (targetState > initialState) 1 else -1; (slideInHorizontally(spring(.85f, 380f)) { it / 4 * s } + fadeIn()) togetherWith (slideOutHorizontally { -it / 4 * s } + fadeOut()) }, label = "part") { at ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(16.dp, 10.dp), Arrangement.spacedBy(12.dp)) {
                when (at) {
                    0 -> {
                        Card {
                            Slide("Hue", e.hue, -180..180, "°", (0..6).map { Color.hsv(it * 60f % 360, .55f, .85f) }) { set(e.copy(hue = it)) }
                            Slide("Brightness", e.brightness, -60..60) { set(e.copy(brightness = it)) }
                            Slide("Saturation", e.saturation, -100..100) { set(e.copy(saturation = it)) }
                            Slide("Contrast", e.contrast, -60..60) { set(e.copy(contrast = it)) }
                        }
                        Pill(if (ui.upload) "Choose another picture" else "Use a picture of your own", { pick.open(context, PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Modifier.fillMaxWidth(), Tone.SOFT, R.drawable.ic_image, big = true)
                    }
                    1 -> BadgePart(e.badge) { set(e.copy(badge = it)) }
                    else -> TextPart(e.text) { set(e.copy(text = it)) }
                }
                Spacer(Modifier.height(20.dp).navigationBarsPadding())
            }
        }
    }
}

@Composable
private fun BadgePart(b: Badge, set: (Badge) -> Unit) {
    val c = C
    val context = LocalContext.current
    Card { Toggle("Show a badge", "A small sign in a corner of the icon", b.enabled) { set(b.copy(enabled = it)) } }
    AnimatedVisibility(b.enabled, enter = expandVertically(spring(.85f, 320f)) + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            var all by rememberSaveable { mutableStateOf(false) }
            Card(Modifier.animateContentSize(spring(.9f, 320f))) {
                Text("Sign", style = T.strong, color = c.ink)
                Row(Modifier.padding(vertical = 10.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    (PRESETS + listOf(b.icon).filter { it !in PRESETS && !it.startsWith("text:") }).forEach { p -> Shape(p, if (p.startsWith("text:")) b.icon.startsWith("text:") else b.icon == p) { set(b.copy(icon = if (p.startsWith("text:") && b.icon.startsWith("text:")) b.icon else p)) } }
                }
                if (b.icon.startsWith("text:")) Field(b.icon.drop(5), { set(b.copy(icon = "text:" + it.take(3))) }, "Up to 3 letters", R.drawable.ic_text_fields, Modifier.padding(bottom = 10.dp), back = c.container)
                if (!all) Pill("More signs", { all = true }, tone = Tone.QUIET, icon = R.drawable.ic_search)
                else {
                    var query by rememberSaveable { mutableStateOf("") }
                    Field(query, { query = it }, "Search the signs", R.drawable.ic_search, clear = true, back = c.container)
                    val names = remember(query) { val q = query.trim().lowercase().replace(' ', '_'); Shapes.names(context).filter { q in it } }
                    LazyVerticalGrid(GridCells.Adaptive(52.dp), Modifier.padding(top = 10.dp).height(250.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(names.size, { names[it] }) { Shape(names[it], b.icon == names[it], Modifier.animateItem()) { set(b.copy(icon = names[it])) } }
                    }
                }
            }
            Card {
                Colors("Sign", b.fg, FRONTS) { set(b.copy(fg = it)) }
                Colors("Background", b.bg, BACKS) { set(b.copy(bg = it)) }
                Slide("Size", b.size, 20..56) { set(b.copy(size = it)) }
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Corner", style = T.strong)
                    val all4 = listOf("tl", "tr", "bl", "br")
                    Places(2, all4.indexOf(b.corner), 2) { set(b.copy(corner = all4[it])) }
                }
            }
            Card {
                Toggle("Ring around the badge", null, b.circleBorder) { set(b.copy(circleBorder = it)) }
                if (b.circleBorder) Colors(null, b.circleBorderColor, FRONTS) { set(b.copy(circleBorderColor = it)) }
                Toggle("Outline of the sign", null, b.iconBorder) { set(b.copy(iconBorder = it)) }
                if (b.iconBorder) Colors(null, b.iconBorderColor, FRONTS) { set(b.copy(iconBorderColor = it)) }
            }
        }
    }
}

@Composable
private fun TextPart(t: Label, set: (Label) -> Unit) {
    val c = C
    Card { Toggle("Show text", "A short word over the icon", t.enabled) { set(t.copy(enabled = it)) } }
    AnimatedVisibility(t.enabled, enter = expandVertically(spring(.85f, 320f)) + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card {
                Field(t.value, { set(t.copy(value = it.take(12))) }, "Up to 12 letters", R.drawable.ic_text_fields, back = c.container, clear = true)
                Slide("Size", t.size, 0..100) { set(t.copy(size = it)) }
                Colors("Text", t.fg, FRONTS) { set(t.copy(fg = it)) }
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Place", style = T.strong)
                    Places(3, t.position, 3) { set(t.copy(position = it)) }
                }
            }
            Card {
                Toggle("Box behind the text", null, t.bgEnabled) { set(t.copy(bgEnabled = it)) }
                if (t.bgEnabled) Colors(null, t.bg, BACKS) { set(t.copy(bg = it)) }
                Toggle("Border of the box", null, t.boxBorder) { set(t.copy(boxBorder = it)) }
                if (t.boxBorder) Colors(null, t.boxBorderColor, FRONTS) { set(t.copy(boxBorderColor = it)) }
                Toggle("Outline of the letters", null, t.textBorder) { set(t.copy(textBorder = it)) }
                if (t.textBorder) Colors(null, t.textBorderColor, FRONTS) { set(t.copy(textBorderColor = it)) }
            }
        }
    }
}

@Composable
private fun Shape(name: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = C
    val context = LocalContext.current
    val back by animateColorAsState(if (on) c.olive else c.container, label = "back")
    val round by animateFloatAsState(if (on) 24f else 15f, spring(.45f, 380f), label = "round")
    Box(modifier.size(48.dp).clip(RoundedCornerShape(round.dp)).background(back).toggleable(on, role = Role.RadioButton) { onClick() }.semantics { contentDescription = name.removePrefix("text:").replace('_', ' ') }, Alignment.Center) {
        val front = if (on) c.onOlive else c.text2
        if (name.startsWith("text:")) Text("Abc", style = T.strong, color = front)
        else {
            val p = remember(name) { Shapes.path(context, name)?.asComposePath() }
            if (p != null) Canvas(Modifier.size(25.dp)) { withTransform({ scale(size.width / 960, size.width / 960, Offset.Zero); translate(0f, 960f) }) { drawPath(p, front) } }
        }
    }
}

@Composable
private fun Slide(name: String, value: Int, range: IntRange, unit: String = " %", colors: List<Color>? = null, set: (Int) -> Unit) {
    val c = C
    Column(Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(name, style = T.strong)
            Text((if (range.first < 0 && value > 0) "+" else "") + value + unit, color = c.muted)
        }
        val haptic = LocalHapticFeedback.current
        val now by rememberUpdatedState { x: Float ->
            // nothing at all holds on a little, so that it is easy to find again
            val n = (range.first + x.coerceIn(0f, 1f) * (range.last - range.first)).roundToInt().let { if (range.first < 0 && abs(it) < (range.last - range.first) / 40) 0 else it }
            if (n != value) { if (n == 0) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); set(n) }
        }
        var held by remember { mutableStateOf(false) }
        val grip by animateFloatAsState(if (held) 1f else 0f, spring(.4f, 420f), label = "grip")
        // a tap glides there, a finger is followed at once
        val at by animateFloatAsState((value - range.first).toFloat() / (range.last - range.first), if (held) snap() else spring(.7f, 420f), label = "at")
        val rest = if (range.first < 0) -range.first.toFloat() / (range.last - range.first) else 0f
        Canvas(
            Modifier.fillMaxWidth().height(44.dp)
                .semantics { contentDescription = name; progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), range.first.toFloat()..range.last.toFloat()); setProgress { set(it.roundToInt().coerceIn(range)); true } }
                .pointerInput(Unit) { val r = 15.dp.toPx(); detectTapGestures { now((it.x - r) / (size.width - 2 * r)) } }
                .pointerInput(Unit) { val r = 15.dp.toPx(); detectHorizontalDragGestures({ held = true }, { held = false }, { held = false }) { change, _ -> change.consume(); now((change.position.x - r) / (size.width - 2 * r)) } },
        ) {
            val r = 15.dp.toPx()
            val y = center.y
            fun x(p: Float) = r + (size.width - 2 * r) * p
            if (colors != null) drawLine(Brush.horizontalGradient(colors), Offset(x(0f), y), Offset(x(1f), y), 8.dp.toPx(), StrokeCap.Round)
            else {
                drawLine(c.high, Offset(x(0f), y), Offset(x(1f), y), 6.dp.toPx(), StrokeCap.Round)
                drawLine(c.olive, Offset(x(rest), y), Offset(x(at), y), 6.dp.toPx(), StrokeCap.Round)
            }
            if (rest > 0) drawCircle(c.muted, 2.5.dp.toPx(), Offset(x(rest), y + 15.dp.toPx()), alpha = .6f)
            // the bud opens its leaves while it is held
            val p = Offset(x(at), y)
            if (grip > .02f) { leaf(p + Offset(0f, -9.dp.toPx()), 17.dp.toPx() * grip, -135f, c.terra); leaf(p + Offset(0f, -9.dp.toPx()), 17.dp.toPx() * grip, -42f, c.olive) }
            drawCircle(c.surface, r * (.86f + .14f * grip), p)
            drawCircle(c.olive, r * (.66f + .14f * grip), p)
        }
    }
}

@Composable
private fun Colors(name: String?, value: String, presets: List<String>, set: (String) -> Unit) {
    val c = C
    var own by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 6.dp, vertical = 8.dp).animateContentSize(spring(.85f, 340f)), Arrangement.spacedBy(8.dp)) {
        if (name != null) Text(name, style = T.strong)
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
            presets.forEach { p -> Drop(Color(color(p)), value.equals(p, true) && !own, p) { own = false; set(p) } }
            val free = presets.none { it.equals(value, true) }
            Box(Modifier.size(40.dp).clip(CircleShape).background(Brush.sweepGradient(listOf(0xFFE5484D, 0xFFF5C542, 0xFF5BB45B, 0xFF3FA7D6, 0xFF8A5BD6, 0xFFE5484D).map { Color(it) })).clickable(onClickLabel = "Mix a color") { own = !own }, Alignment.Center) {
                if (free || own) Box(Modifier.size(24.dp).clip(CircleShape).background(Color(color(value))))
            }
        }
        if (own) {
            val hsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(color(value), it) } }
            var h by remember { mutableStateOf(hsv[0]) }
            var s by remember { mutableStateOf(hsv[1]) }
            var v by remember { mutableStateOf(hsv[2]) }
            fun mix(a: Float = h, b: Float = s, d: Float = v) = android.graphics.Color.HSVToColor(floatArrayOf(a, b, d))
            fun use() = set(hex(mix()))
            Band((0..6).map { Color(mix(it * 60f % 360, 1f, 1f)) }, h / 360, "Hue") { h = it * 359.9f; if (s < .05f) s = .7f; if (v < .1f) v = .8f; use() }
            Band(listOf(Color(mix(b = 0f)), Color(mix(b = 1f))), s, "Strength") { s = it; use() }
            Band(listOf(Color.Black, Color(mix(d = 1f))), v, "Brightness") { v = it; use() }
        }
    }
}

@Composable
private fun Drop(color: Color, on: Boolean, name: String, onClick: () -> Unit) {
    val c = C
    val ring by animateFloatAsState(if (on) 1f else 0f, spring(.45f, 420f), label = "ring")
    Canvas(Modifier.size(40.dp).clip(CircleShape).toggleable(on, role = Role.RadioButton) { onClick() }.semantics { contentDescription = name }) {
        drawCircle(color, size.minDimension / 2 * (1 - .26f * ring))
        drawCircle(c.outline, size.minDimension / 2 * (1 - .26f * ring) - .5.dp.toPx(), style = Stroke(1.dp.toPx()))
        if (ring > .05f) drawCircle(c.olive, size.minDimension / 2 - 1.5.dp.toPx(), style = Stroke(3.dp.toPx() * ring))
    }
}

/** A band of color to slide along */
@Composable
private fun Band(colors: List<Color>, at: Float, name: String, set: (Float) -> Unit) {
    val now by rememberUpdatedState(set)
    Canvas(
        Modifier.fillMaxWidth().height(34.dp).semantics { contentDescription = name }
            .pointerInput(Unit) { detectTapGestures { now((it.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) { detectHorizontalDragGestures { change, _ -> change.consume(); now((change.position.x / size.width).coerceIn(0f, 1f)) } },
    ) {
        val r = size.height / 2
        drawRoundRect(Brush.horizontalGradient(colors), Offset(0f, r * .35f), Size(size.width, r * 1.3f), CornerRadius(r))
        val x = r + (size.width - 2 * r) * at
        drawCircle(Color.White, r * .92f, Offset(x, r))
        drawCircle(Color(0x33000000), r * .92f, Offset(x, r), style = Stroke(1.dp.toPx()))
        drawCircle(colors.let { if (it.size == 2) lerp(it[0], it[1], at) else it[(at * (it.size - 1)).roundToInt()] }, r * .62f, Offset(x, r))
    }
}

/** A small picture of the icon with the places something can go */
@Composable
private fun Places(columns: Int, at: Int, rows: Int, set: (Int) -> Unit) {
    val c = C
    Column(Modifier.clip(RoundedCornerShape(18.dp)).background(c.container).padding(5.dp)) {
        repeat(rows) { y ->
            Row {
                repeat(columns) { x ->
                    val n = y * columns + x
                    val p by animateFloatAsState(if (n == at) 1f else 0f, spring(.45f, 420f), label = "place")
                    Canvas(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).toggleable(n == at, role = Role.RadioButton) { set(n) }.semantics { contentDescription = "Place ${n + 1}" }) {
                        drawCircle(c.muted, 3.dp.toPx(), alpha = .5f)
                        drawRoundRect(c.olive, Offset(size.width / 2 * (1 - .8f * p), size.height / 2 * (1 - .8f * p)), size * (.8f * p), CornerRadius(9.dp.toPx()))
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ the page in the store

@Composable
fun Texts(ui: Ui, plan: PlanUi, model: AppModel, onBack: () -> Unit) {
    val c = C
    val kept = remember { arrayOfNulls<Draft>(1) }
    val d = (plan.draft ?: kept[0] ?: return).also { kept[0] = it }
    val t = d.texts
    val set: (Listing) -> Unit = model.plan::texts
    // the text is only turned back into HTML when it was changed, so that nothing is lost by looking at it
    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(toMarkup(t.description))) }
    var preview by rememberSaveable { mutableStateOf(0) }
    val context = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { if (it.isNotEmpty()) model.look.shots(it) }
    fun put(v: TextFieldValue) { if (v.text != text.text) set(d.texts.copy(description = toHtml(v.text))); text = v }
    Page("In your store", "What people read about ${d.title}, also in F-Droid", onBack, c.plumC) {
        Card {
            Caption("One line", "${t.summary.length} of 80")
            Field(t.summary, { set(t.copy(summary = it.take(80))) }, "What is it good for?", R.drawable.ic_edit, back = c.container, sentences = true)
        }
        Card {
            Caption("Description")
            Choice(listOf("Write", "Look"), preview, Modifier.padding(bottom = 10.dp)) { preview = it }
            AnimatedContent(preview, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "text") { p ->
                if (p == 0) Column {
                    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(2.dp)) {
                        fun around(sign: String, end: String = sign) {
                            val s = text.selection
                            val inside = text.text.substring(s.min, s.max)
                            put(TextFieldValue(text.text.replaceRange(s.min, s.max, sign + inside + end), TextRange(s.min + sign.length, s.min + sign.length + inside.length)))
                        }
                        fun lines(sign: String) {
                            val from = text.text.lastIndexOf('\n', (text.selection.min - 1).coerceAtLeast(-1)).let { if (text.selection.min == 0) 0 else it + 1 }
                            val part = text.text.substring(from, text.selection.max)
                            val next = part.lines().joinToString("\n") { if (it.startsWith(sign)) it.removePrefix(sign) else sign + it }
                            put(TextFieldValue(text.text.replaceRange(from, text.selection.max, next), TextRange(from + next.length)))
                        }
                        RoundButton(R.drawable.ic_format_bold, "Bold", { around("**") }, back = Color.Transparent)
                        RoundButton(R.drawable.ic_format_italic, "Italic", { around("*") }, back = Color.Transparent)
                        RoundButton(R.drawable.ic_title, "Heading", { lines("### ") }, back = Color.Transparent)
                        RoundButton(R.drawable.ic_format_list_bulleted, "List", { lines("- ") }, back = Color.Transparent)
                        RoundButton(R.drawable.ic_format_quote, "Quote", { lines("> ") }, back = Color.Transparent)
                        RoundButton(R.drawable.ic_link, "Link", { around("[", "](https://)") }, back = Color.Transparent)
                    }
                    BasicTextField(
                        text, ::put, Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.container).defaultMinSize(minHeight = 190.dp).padding(16.dp).semantics { contentDescription = "Description" },
                        textStyle = T.body.copy(color = c.text), cursorBrush = SolidColor(c.olive), keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
                    )
                } else Rich(t.description.ifBlank { "<p>Nothing written yet.</p>" }, Modifier.padding(6.dp).defaultMinSize(minHeight = 150.dp))
            }
        }
        Card {
            Caption("Kind of app")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { CATEGORIES.forEach { k -> Chip(k, t.category == k) { set(t.copy(category = k)) } } }
        }
        Card {
            Caption("Website")
            Field(t.website.orEmpty(), { set(t.copy(website = it.trim())) }, "https://", R.drawable.ic_link, back = c.container, clear = true)
        }
        Card {
            Caption("Pictures", "${t.screenshots.size} of 10")
            Row(Modifier.horizontalScroll(rememberScrollState()).animateContentSize(), Arrangement.spacedBy(10.dp)) {
                t.screenshots.forEachIndexed { i, s ->
                    fun move(by: Int) = set(t.copy(screenshots = t.screenshots.toMutableList().apply { add((i + by).coerceIn(0, size - 1), removeAt(i)) }))
                    androidx.compose.runtime.key(s) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            AsyncImage(d.shots[s.removePrefix("new:")]?.bytes ?: storeImage(ui, model, s), "Picture ${i + 1}", Modifier.height(210.dp).widthIn(min = 80.dp, max = 260.dp).clip(RoundedCornerShape(18.dp)).background(c.container), contentScale = ContentScale.Fit)
                            Row {
                                if (i > 0) RoundButton(R.drawable.ic_chevron_left, "Move to the front", { move(-1) }, back = Color.Transparent)
                                RoundButton(R.drawable.ic_delete, "Remove", { set(t.copy(screenshots = t.screenshots - s)) }, back = Color.Transparent)
                                if (i < t.screenshots.lastIndex) RoundButton(R.drawable.ic_chevron_right, "Move to the back", { move(1) }, back = Color.Transparent)
                            }
                        }
                    }
                }
            }
            if (t.screenshots.size < 10) Pill("Add pictures", { pick.open(context, PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, tone = Tone.SOFT, icon = R.drawable.ic_image)
        }
    }
}

@Composable
fun Caption(text: String, more: String? = null) = Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, bottom = 8.dp), Arrangement.SpaceBetween) {
    Text(text, style = T.strong, color = C.ink)
    if (more != null) Text(more, style = T.small, color = C.muted)
}

/** A description of an app. Only what Android's own HTML knows is shown, so nothing in it can run. */
@Composable
fun Rich(html: String, modifier: Modifier = Modifier) {
    val c = C
    val text = remember(html, c.dark) { AnnotatedString.fromHtml(html, TextLinkStyles(SpanStyle(c.olive, textDecoration = TextDecoration.Underline))) }
    Text(text, modifier, color = c.text2)
}

// ------------------------------------------------------------------ where it comes from

@Composable
fun From(ui: Ui, plan: PlanUi, model: AppModel, onBack: () -> Unit) {
    val c = C
    val p = model.plan
    val focus = LocalFocusManager.current
    val kept = remember { arrayOfNulls<Draft>(1) }
    val d = (plan.draft ?: kept[0] ?: return).also { kept[0] = it }
    var link by rememberSaveable { mutableStateOf("") }
    val origin = remember(link) { originFrom(link) }
    val context = LocalContext.current
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) p.file(it, into = true) { link = "" } }
    DisposableEffect(Unit) { onDispose { p.stopFinding() } }
    Page("Where it comes from", "GitHub gets ${d.name} from here for every build", onBack, c.oliveC) {
        Card {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                PickIcon(d.pkg, d.name, d.iconUrl, d.iconFile, 54.dp)
                Column(Modifier.weight(1f)) {
                    Text(d.origin.place, style = T.name, color = c.ink)
                    Text(if (d.upload != null) "${d.pkg}, uploaded when you save" else d.origin.url.removePrefix("https://"), style = T.small, color = c.muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
            Fact("Newest", d.info?.latest ?: d.origin.version)
            Fact("Package", d.pkg)
            if (!d.origin.updates) Text("Relevance can't look for updates there. When there is a new version, choose it here again.", Modifier.padding(6.dp), style = T.small, color = c.muted)
        }
        plan.sourceProblem?.let { Notice("The app can't be downloaded", it, Modifier, c.errorC, c.error, R.drawable.ic_error) }
        if (d.origin.type == "github") Card {
            Toggle("Also use early versions", "Releases that are marked as pre-releases", d.origin.prerelease) { p.prerelease(it); p.find(d.origin.copy(prerelease = it), into = true) {} }
            val files = d.info?.assets.orEmpty().filter { it.name.endsWith(".apk", true) || it.name.endsWith(".apkm", true) || it.name.endsWith(".xapk", true) }
            if (files.size > 1) {
                Caption("Which file?")
                files.forEach { f ->
                    val on = d.origin.pattern != null && runCatching { Regex(d.origin.pattern, RegexOption.IGNORE_CASE).containsMatchIn(f.name) }.getOrDefault(false)
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).toggleable(on, role = Role.RadioButton) { p.asset(f) }.padding(6.dp, 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        Bud(on)
                        Text(f.name, Modifier.weight(1f), style = T.small)
                    }
                }
            }
        }
        Heading("Take it from somewhere else")
        Field(link, { link = it; p.stopFinding() }, "Paste a link", R.drawable.ic_link, clear = true)
        AnimatedVisibility(origin != null && plan.finding == null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Pill("Use ${origin?.place?.let { if (it == "A link") "this link" else it }.orEmpty()}", { focus.clearFocus(); origin?.let { o -> p.find(o, into = true) { link = "" } } }, Modifier.fillMaxWidth(), big = true)
        }
        AnimatedVisibility(plan.finding != null) {
            Card(back = c.plumC) {
                Text(plan.finding.orEmpty(), style = T.strong, color = c.plum)
                Vine(Regex("(\\d+) %").find(plan.finding.orEmpty())?.groupValues?.get(1)?.toFloat()?.div(100), Modifier.fillMaxWidth().padding(top = 8.dp).height(28.dp), c.plum, c.terra, c.plum.copy(alpha = .18f))
            }
        }
        plan.findProblem?.let { Notice("That didn't work", it, Modifier, c.errorC, c.error, R.drawable.ic_error) }
        Text("Google Play, APKPure, F-Droid, GitHub, or an address that leads to an APK.", Modifier.padding(horizontal = 6.dp), style = T.small, color = c.muted)
        Pill("Use an APK from this phone", { file.open(context, arrayOf("application/vnd.android.package-archive", "application/octet-stream")) }, Modifier.fillMaxWidth(), Tone.SOFT, R.drawable.ic_upload, big = true, enabled = plan.finding == null)
    }
}
