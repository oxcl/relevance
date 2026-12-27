package pw.digga.relevance.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.text.format.DateUtils
import android.text.format.Formatter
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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import coil3.compose.SubcomposeAsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import java.time.Instant
import pw.digga.relevance.data.Hosts
import pw.digga.relevance.data.Item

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

/** An app's own icon without the phone's mask, because it gets this app's shape. */
private fun Drawable.whole(size: Int = 192): Bitmap {
    if (this !is AdaptiveIconDrawable) return toBitmap(size, size)
    val edge = size / 4 // the layers are 108 wide, of which 72 are shown
    return createBitmap(size, size).also { b ->
        val canvas = Canvas(b)
        for (layer in listOfNotNull(background, foreground)) {
            layer.setBounds(-edge, -edge, size + edge, size + edge)
            layer.draw(canvas)
        }
    }
}

@Composable
fun AppIcon(i: Item, repo: String, token: String?, size: Dp, modifier: Modifier = Modifier) {
    val app = i.app
    val shape = RoundedCornerShape(size * .27f)
    // an icon is either an address or a file in the store's repository
    val url = app.customize.icon?.path?.ifBlank { null } ?: app.iconUrl?.replace(MICROG_OLD, "${Hosts.site}/companions/microg-re.png")
    val custom = url?.takeIf { !it.startsWith("http") }
    val context = LocalContext.current
    val request = remember(url, app.updatedAt, token) {
        ImageRequest.Builder(context).apply {
            if (custom != null && token != null) {
                data("${Hosts.api}/repos/$repo/contents/$custom?v=${app.updatedAt}")
                httpHeaders(NetworkHeaders.Builder().set("Authorization", "Bearer $token").set("Accept", "application/vnd.github.raw+json").build())
            } else data(if (custom != null) "${Hosts.raw}/$repo/HEAD/$custom?v=${app.updatedAt}" else url)
        }.build()
    }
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
