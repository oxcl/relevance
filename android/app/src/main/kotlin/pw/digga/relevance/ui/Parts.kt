package pw.digga.relevance.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil3.compose.SubcomposeAsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import java.time.Instant
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import pw.digga.relevance.AppModel
import pw.digga.relevance.R
import pw.digga.relevance.Ui
import pw.digga.relevance.data.Build
import pw.digga.relevance.data.Hosts
import pw.digga.relevance.data.Item
import pw.digga.relevance.data.set
import pw.digga.relevance.install.whole

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalShared = compositionLocalOf<SharedTransitionScope?> { null }
val LocalPage = compositionLocalOf<AnimatedVisibilityScope?> { null }

/** Lets a part fly from one page to the other. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.flies(key: String): Modifier {
    val shared = LocalShared.current ?: return this
    val page = LocalPage.current ?: return this
    return with(shared) { this@flies.sharedElement(rememberSharedContentState(key), page, boundsTransform = { _, _ -> spring(.82f, 380f) }) }
}

/** Lets a button open up into a whole page, and close again. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.becomes(key: String, round: Dp = 28.dp): Modifier {
    val shared = LocalShared.current ?: return this
    val page = LocalPage.current ?: return this
    return with(shared) {
        this@becomes.sharedBounds(
            rememberSharedContentState(key), page, fadeIn(spring(1f, 600f)), fadeOut(spring(1f, 600f)), boundsTransform = { _, _ -> spring(.86f, 340f) },
            clipInOverlayDuringTransition = OverlayClip(RoundedCornerShape(round)),
        )
    }
}

enum class Tone { MAIN, SOFT, QUIET, WARN }

/** The button of the app: gives way under the finger. */
@Composable
fun Pill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, tone: Tone = Tone.MAIN, @DrawableRes icon: Int? = null, big: Boolean = false, enabled: Boolean = true) {
    val c = C
    val press = remember { MutableInteractionSource() }
    val down by press.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down) .93f else 1f, spring(.45f, Spring.StiffnessMedium), label = "press")
    val round by animateFloatAsState(if (down) .3f else .5f, spring(.6f, Spring.StiffnessMedium), label = "round")
    val back by animateColorAsState(when (tone) { Tone.MAIN -> c.olive; Tone.SOFT -> c.oliveC; Tone.QUIET -> c.container; Tone.WARN -> c.terraC }, label = "back")
    val front by animateColorAsState(when (tone) { Tone.MAIN -> c.onOlive; Tone.SOFT -> c.onOliveC; Tone.QUIET -> c.text2; Tone.WARN -> c.onTerraC }, label = "front")
    val haptic = LocalHapticFeedback.current
    Row(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (enabled) 1f else .5f }
            .clip(RoundedCornerShape(percent = (round * 100).toInt()))
            .background(back)
            .clickable(press, ripple(color = front), enabled, role = Role.Button) { haptic.performHapticFeedback(HapticFeedbackType.ContextClick); onClick() }
            .defaultMinSize(minHeight = if (big) 56.dp else 44.dp)
            .padding(horizontal = if (big) 26.dp else 18.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.size(20.dp), front)
        AnimatedContent(text, transitionSpec = { (slideInVertically { it / 2 } + fadeIn()) togetherWith (slideOutVertically { -it / 2 } + fadeOut()) }, label = "text") {
            Text(it, style = if (big) T.button else T.button.copy(fontSize = 14.5.sp), color = front, maxLines = 1)
        }
    }
}

@Composable
fun RoundButton(@DrawableRes icon: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, back: Color = C.surface) {
    val press = remember { MutableInteractionSource() }
    val down by press.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down) .86f else 1f, spring(.4f, Spring.StiffnessMedium), label = "press")
    Box(
        modifier.size(48.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape).background(back).clickable(press, ripple(), role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(painterResource(icon), label, Modifier.size(23.dp), C.text2) }
}

/** MicroG-RE's icon has moved, but stores still have the old address. Same as in shared/companions.ts. */
private val MICROG_OLD = Regex("^https://raw\\.githubusercontent\\.com/MorpheApp/MicroG-RE/.*/ic_app\\.png$")

/** A picture that is a file of the store's repository */
private fun stored(context: Context, repo: String, token: String?, path: String, stamp: String): ImageRequest = ImageRequest.Builder(context).apply {
    if (token != null) {
        data("${Hosts.api}/repos/$repo/contents/$path?v=$stamp")
        httpHeaders(NetworkHeaders.Builder().set("Authorization", "Bearer $token").set("Accept", "application/vnd.github.raw+json").build())
    } else data("${Hosts.raw}/$repo/HEAD/$path?v=$stamp")
}.build()

@Composable
fun storeImage(ui: Ui, model: AppModel, path: String): Any {
    val context = LocalContext.current
    return remember(path, model.token) { if (path.startsWith("http")) path else stored(context, ui.repo.orEmpty(), model.token, path, "") }
}

@Composable
fun AppIcon(i: Item, repo: String, token: String?, size: Dp, modifier: Modifier = Modifier) {
    val app = i.app
    val shape = RoundedCornerShape(size * .27f)
    // an icon is either an address or a file in the store's repository
    val url = app.customize.icon?.path?.ifBlank { null } ?: app.iconUrl?.replace(MICROG_OLD, "${Hosts.site}/companions/microg-re.png")
    val custom = url?.takeIf { !it.startsWith("http") }
    val context = LocalContext.current
    val request = remember(url, app.updatedAt, token) { if (custom != null) stored(context, repo, token, custom, app.updatedAt) else ImageRequest.Builder(context).data(url).build() }
    Box(modifier.size(size).clip(shape).background(C.container), contentAlignment = Alignment.Center) {
        // no picture in the store: the installed app has the same one
        val own = remember(i.pkg, i.installed) { i.installed?.let { runCatching { context.packageManager.getApplicationIcon(i.pkg).whole().asImageBitmap() }.getOrNull() } }
        val letter: @Composable () -> Unit = { Box(Modifier.size(size), Alignment.Center) { Text(app.title.take(1).uppercase(), style = T.title.copy(fontSize = (size.value * .42f).sp), color = C.olive) } }
        SubcomposeAsyncImage(request, null, Modifier.size(size), contentScale = ContentScale.Crop, error = { if (own != null) Image(own, null, Modifier.size(size)) else letter() })
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, back: Color = C.surface, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val press = remember { MutableInteractionSource() }
    val down by press.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down) .975f else 1f, spring(.55f, Spring.StiffnessMediumLow), label = "press")
    Column(
        modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale }.clip(RoundedCornerShape(26.dp)).background(back)
            .then(if (onClick != null) Modifier.clickable(press, ripple(), onClick = onClick) else Modifier).padding(16.dp),
        content = content,
    )
}

/** A colored note with an icon: something to know or to do. */
@Composable
fun Notice(title: String, text: String?, modifier: Modifier = Modifier, back: Color = C.amberC, front: Color = C.onAmberC, @DrawableRes icon: Int, onClick: (() -> Unit)? = null, more: (@Composable ColumnScope.() -> Unit)? = null) {
    Card(modifier, back, onClick) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(painterResource(icon), null, Modifier.size(24.dp), front)
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                Text(title, style = T.strong, color = front)
                if (!text.isNullOrBlank()) Text(text, style = T.small, color = front.copy(alpha = .86f), maxLines = if (onClick != null) 3 else 14, overflow = TextOverflow.Ellipsis)
                more?.invoke(this)
            }
        }
    }
}

fun ago(iso: String?): String = runCatching {
    val t = Instant.parse(iso).toEpochMilli()
    if (System.currentTimeMillis() - t < 60_000) "just now" else DateUtils.getRelativeTimeSpanString(t, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
}.getOrDefault("")

@Composable
fun bytes(n: Long): String = Formatter.formatShortFileSize(LocalContext.current, n)

/** Runs only while the page can be seen. */
@Composable
fun WhileShown(vararg keys: Any?, work: suspend CoroutineScope.() -> Unit) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(*keys) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { work() } }
}

/** A page with a colored head that opens softly. */
@Composable
fun Page(title: String, text: String?, onBack: () -> Unit, color: Color = C.oliveC, foot: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val c = C
    Box(Modifier.fillMaxSize().background(c.bg)) {
        val scroll = rememberScrollState()
        Column(Modifier.fillMaxSize().underClock { scroll.moved() }.verticalScroll(scroll).imePadding()) {
            PageHead(title, text, onBack, color)
            Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), content = content)
            Spacer(Modifier.height(if (foot != null) 130.dp else 28.dp).navigationBarsPadding())
        }
        if (foot != null) Foot(Modifier.align(Alignment.BottomCenter), foot)
    }
}

@Composable
fun PageHead(title: String, text: String?, onBack: () -> Unit, color: Color = C.oliveC) {
    val c = C
    Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(color.copy(alpha = if (c.dark) .55f else 1f), c.bg))).statusBarsPadding().padding(16.dp, 8.dp)) {
        RoundButton(R.drawable.ic_back, "Back", onBack)
        Text(title, Modifier.padding(start = 6.dp, top = 16.dp).semantics { heading() }, style = T.title, color = c.ink)
        if (text != null) Text(text, Modifier.padding(start = 6.dp, end = 6.dp, top = 4.dp), color = c.text2)
        Spacer(Modifier.height(8.dp))
    }
}

/** Fades out what scrolls below the clock, so both can be read. */
@Composable
fun Modifier.underClock(scrolled: () -> Boolean): Modifier {
    val bg = C.bg
    val bar = WindowInsets.statusBars.getTop(LocalDensity.current).toFloat()
    val there by remember { derivedStateOf(scrolled) }
    val strong = animateFloatAsState(if (there) 1f else 0f, spring(1f, 400f), label = "clock")
    return drawWithContent {
        drawContent()
        val end = bar + 18.dp.toPx()
        if (strong.value > 0f && bar > 0f) drawRect(Brush.verticalGradient(0f to bg, bar / end to bg.copy(alpha = .94f), 1f to bg.copy(alpha = 0f), endY = end), size = Size(size.width, end), alpha = strong.value)
    }
}
fun ScrollState.moved() = value > 24
fun LazyListState.moved() = firstVisibleItemIndex > 0 || firstVisibleItemScrollOffset > 24

/** The page fades out completely above what stays at the lower edge. */
@Composable
fun Modifier.fadesAbove(): Modifier {
    val bg = C.bg
    return drawBehind { drawRect(Brush.verticalGradient(listOf(bg.copy(alpha = 0f), bg), 0f, 28.dp.toPx())) }
}

/** What stays at the lower edge, over a page that fades out below it */
@Composable
fun Foot(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().fadesAbove().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 30.dp, bottom = 14.dp), content = content)
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) = Text(text, modifier.padding(start = 6.dp, top = 10.dp).semantics { heading() }, style = T.section, color = C.ink)

@Composable
fun Chip(text: String, on: Boolean, onClick: () -> Unit) {
    val c = C
    val back by animateColorAsState(if (on) c.olive else c.container, label = "back")
    val round by animateFloatAsState(if (on) 13f else 22f, spring(.5f, 400f), label = "round")
    Text(text, Modifier.clip(RoundedCornerShape(round.dp)).background(back).toggleable(on, role = Role.RadioButton) { onClick() }.padding(horizontal = 16.dp, vertical = 10.dp), style = T.strong, color = if (on) c.onOlive else c.text2)
}

@Composable
fun Chips(content: @Composable RowScope.() -> Unit) = Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), content = content)

/** One of a few, with a leaf-green piece that slides below the chosen one. */
@Composable
fun Choice(names: List<String>, at: Int, modifier: Modifier = Modifier, onPick: (Int) -> Unit) {
    val c = C
    val x by animateFloatAsState(at.toFloat(), spring(.68f, 420f), label = "x")
    Box(modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(25.dp)).background(c.container).drawBehind {
        val w = (size.width - 8.dp.toPx()) / names.size
        // it stretches on its way
        val pull = kotlin.math.abs(at - x).coerceAtMost(1f) * w * .12f
        drawRoundRect(c.surface, Offset(4.dp.toPx() + w * x - pull / 2, 4.dp.toPx()), Size(w + pull, size.height - 8.dp.toPx()), CornerRadius(21.dp.toPx()))
    }) {
        Row(Modifier.fillMaxSize().padding(4.dp)) {
            names.forEachIndexed { i, n ->
                Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(21.dp)).toggleable(i == at, role = Role.Tab) { onPick(i) }, Alignment.Center) {
                    Text(n, style = T.strong, color = if (i == at) c.ink else c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun Toggle(title: String, text: String?, on: Boolean, enabled: Boolean = true, @DrawableRes icon: Int? = null, set: (Boolean) -> Unit) {
    val c = C
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).toggleable(on, enabled, role = Role.Switch, onValueChange = set).padding(6.dp, 9.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.size(22.dp), c.muted)
        Column(Modifier.weight(1f)) {
            Text(title, style = T.strong)
            if (text != null) Text(text, style = T.small, color = c.muted)
        }
        Switch(on, null, enabled = enabled, colors = SwitchDefaults.colors(checkedTrackColor = c.olive, checkedThumbColor = c.onOlive, uncheckedTrackColor = c.container, uncheckedBorderColor = c.outline, uncheckedThumbColor = c.muted))
    }
}

@Composable
fun Fact(name: String, value: String?) {
    if (!value.isNullOrBlank()) Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), Arrangement.spacedBy(12.dp)) {
        Text(name, Modifier.width(118.dp), color = C.muted)
        SelectionContainer(Modifier.weight(1f)) { Text(value, color = C.text2) }
    }
}

fun copy(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Relevance", text))
    // newer phones show themselves what was copied
    if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
}

fun share(context: Context, text: String, title: String? = null) {
    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    if (title != null) i.putExtra(Intent.EXTRA_SUBJECT, title)
    runCatching { context.startActivity(Intent.createChooser(i, null)) }.onFailure { copy(context, text) }
}

/** Text to give to somebody: copy or share it. */
@Composable
fun Copyable(text: String, modifier: Modifier = Modifier, mono: Boolean = true) {
    val c = C
    val context = LocalContext.current
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.container).clickable(onClickLabel = "Copy") { copy(context, text) }.padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f).padding(vertical = 6.dp), style = if (mono) T.small.copy(fontFamily = FontFamily.Monospace) else T.small, color = c.text2)
        Icon(painterResource(R.drawable.ic_content_copy), null, Modifier.padding(horizontal = 6.dp).size(19.dp), c.muted)
        RoundButton(R.drawable.ic_share, "Share", { share(context, text) }, back = Color.Transparent)
    }
}

/** Asks for a place to save a file, then calls back with it. */
@Composable
fun rememberSaver(name: String, onPlace: (Uri) -> Unit): () -> Unit {
    val l = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { if (it != null) onPlace(it) }
    val context = LocalContext.current
    return {
        // without a file picker it goes straight to the downloads
        if (runCatching { l.launch(name) }.isFailure) runCatching {
            val to = if (android.os.Build.VERSION.SDK_INT >= 29) context.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, android.content.ContentValues().apply { put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name) })!!
            else Uri.fromFile(java.io.File(context.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS), name))
            onPlace(to)
        }.onFailure { Toast.makeText(context, "This phone has no app to pick files with", Toast.LENGTH_LONG).show() }
    }
}

/** Opens a picker, if the phone has one. */
fun <I> androidx.activity.result.ActivityResultLauncher<I>.open(context: Context, input: I) {
    runCatching { launch(input) }.onFailure { Toast.makeText(context, "This phone has no app to pick files with", Toast.LENGTH_LONG).show() }
}

/** A code to scan, drawn as seeds with leaves for corners. */
@Composable
fun Code(text: String, modifier: Modifier = Modifier) {
    val bits = remember(text) { Encoder.encode(text, ErrorCorrectionLevel.M).matrix }
    val grown = rememberGrowth(900)
    Canvas(modifier.clip(RoundedCornerShape(24.dp)).background(Color(0xFFFFFAF0)).padding(18.dp).aspectRatio(1f).semantics { contentDescription = "QR code" }) {
        val n = bits.width
        val s = size.width / n
        val dark = Color(0xFF38200F)
        fun finder(x: Int, y: Int) = x < 7 && y < 7 || x >= n - 7 && y < 7 || x < 7 && y >= n - 7
        for (y in 0 until n) for (x in 0 until n) if (bits[x, y].toInt() == 1 && !finder(x, y)) {
            val p = (grown() * 2 - (x + y).toFloat() / (2 * n)).coerceIn(0f, 1f)
            drawCircle(dark, s * .47f * p, Offset((x + .5f) * s, (y + .5f) * s))
        }
        for ((x, y) in listOf(0 to 0, n - 7 to 0, 0 to n - 7)) {
            drawRoundRect(dark, Offset((x + .5f) * s, (y + .5f) * s), Size(6 * s, 6 * s), CornerRadius(2 * s), style = Stroke(s))
            drawRoundRect(Color(0xFF6B7028), Offset((x + 2) * s, (y + 2) * s), Size(3 * s, 3 * s), CornerRadius(1.1f * s))
        }
    }
}

/** A short word at the bottom about what just happened */
@Composable
fun Said(text: String) {
    val c = C
    Row(Modifier.padding(16.dp, 12.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(c.ink).padding(18.dp, 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ic_sprout), null, Modifier.size(22.dp), c.bg)
        Text(text, Modifier.weight(1f), c.bg, style = T.body.copy(fontSize = 15.sp))
    }
}
