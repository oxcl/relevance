package pw.digga.relevance.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

private fun path(d: String) = PathParser().parsePathString(d).toPath()
private val stem = path("M31.5 57c0-9 .2-14 .9-20")
private val left = path("M30.6 40.5C15.8 41.3 7.4 31.6 8.6 14.6c15.4-.9 24.6 8.4 22 25.9z")
private val right = path("M33.6 35.2C35 18.6 44.4 8.2 58.4 7.6c.9 16.6-8.2 27.4-24.8 27.6z")
private val stemLength = PathMeasure().run { setPath(stem, false); length }

/** 0 before from, 1 after to, with a little overshoot, as if it snapped open */
private fun unfold(p: Float, from: Float, to: Float): Float {
    val t = ((p - from) / (to - from)).coerceIn(0f, 1f)
    val s = 1.9f
    val u = t - 1
    return if (t <= 0f) 0f else u * u * ((s + 1) * u + s) + 1
}

/** The logo, grown as far as the progress. Moves in the wind while it is alive. */
@Composable
fun Sprout(progress: () -> Float, modifier: Modifier = Modifier, alive: Boolean = true) {
    val c = C
    val wind by rememberInfiniteTransition(label = "wind").animateFloat(-1f, 1f, infiniteRepeatable(tween(1900), RepeatMode.Reverse), label = "wind")
    Canvas(modifier) {
        val p = progress().coerceIn(0f, 1f)
        val k = size.minDimension / 64f
        val sway = if (alive) wind * 3.5f * p else 0f
        withTransform({ scale(k, k, Offset.Zero) }) {
            rotate(sway * .5f, Offset(31.5f, 57f)) {
                val part = Path()
                PathMeasure().apply { setPath(stem, false); getSegment(0f, stemLength * (p / .45f).coerceIn(0f, 1f), part, true) }
                if (p > 0) drawPath(part, c.stem, style = Stroke(3.2f, cap = StrokeCap.Round))
                val l = unfold(p, .3f, .72f)
                val r = unfold(p, .52f, 1f)
                if (l > 0) rotate(sway, Offset(30.6f, 40.5f)) { scale(l, l, Offset(30.6f, 40.5f)) { drawPath(left, if (c.dark) c.terra else Color(0xFFC96B4B)) } }
                if (r > 0) rotate(-sway, Offset(33.6f, 35.2f)) { scale(r, r, Offset(33.6f, 35.2f)) { drawPath(right, if (c.dark) Color(0xFF9DAA5A) else Color(0xFF6F7D36)) } }
            }
        }
    }
}

fun DrawScope.leaf(at: Offset, size: Float, angle: Float, color: Color) {
    val leaf = Path().apply {
        moveTo(0f, 0f)
        cubicTo(size * .15f, -size * .62f, size * .7f, -size * .62f, size, -size * .12f)
        cubicTo(size * .72f, size * .3f, size * .25f, size * .3f, 0f, 0f)
    }
    withTransform({ translate(at.x, at.y); rotate(angle, Offset.Zero) }) { drawPath(leaf, color) }
}

/** A progress bar that grows: a vine along the line, with a leaf for every bit that is done. */
@Composable
fun Vine(progress: Float?, modifier: Modifier = Modifier, color: Color = C.olive, second: Color = C.terra, track: Color = C.high) {
    val shown by animateFloatAsState(progress ?: 0f, spring(stiffness = Spring.StiffnessVeryLow), label = "vine")
    val time by rememberInfiniteTransition(label = "vine").animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "time")
    Canvas(modifier.semantics { progressBarRangeInfo = if (progress == null) ProgressBarRangeInfo.Indeterminate else ProgressBarRangeInfo(progress, 0f..1f) }) {
        val y = size.height / 2
        val wave = 2.2.dp.toPx()
        val turn = 46.dp.toPx()
        fun at(x: Float) = Offset(x, y + sin(x / turn * 2 * PI).toFloat() * wave)
        fun line(from: Float, to: Float) = Path().apply {
            var x = from
            at(x).let { moveTo(it.x, it.y) }
            while (x < to) {
                x = (x + 4.dp.toPx()).coerceAtMost(to)
                at(x).let { lineTo(it.x, it.y) }
            }
        }
        val thick = Stroke(3.dp.toPx(), cap = StrokeCap.Round)
        val edge = 3.dp.toPx()
        drawPath(line(edge, size.width - edge), track, style = thick)
        if (progress == null) {
            // no measure yet: a shoot that wanders along
            val head = (size.width * 1.35f) * time
            val from = (head - size.width * .32f).coerceIn(edge, size.width - edge)
            val to = head.coerceIn(edge, size.width - edge)
            if (to > from) drawPath(line(from, to), color, style = thick)
            return@Canvas
        }
        val head = edge + (size.width - 2 * edge) * shown
        if (shown > 0) drawPath(line(edge, head), color, style = thick)
        val gap = 21.dp.toPx()
        var i = 0
        var x = gap * .7f
        while (x < size.width - gap * .5f) {
            val open = unfold(head, x, x + gap * 1.3f)
            if (open > 0) {
                val up = i % 2 == 0
                val sway = sin((time + i * .17f) * 2 * PI).toFloat() * 4f
                leaf(at(x), 11.dp.toPx() * open, (if (up) -48f else 42f) + sway, if (i % 5 == 3) second else color)
            }
            x += gap
            i++
        }
    }
}

/** Runs once from 0 to 1 when it first appears */
@Composable
fun rememberGrowth(millis: Int = 1300): () -> Float {
    val a = remember { Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) { a.animateTo(1f, tween(millis)) }
    return { a.value }
}
