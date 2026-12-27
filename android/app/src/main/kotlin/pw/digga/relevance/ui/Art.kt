package pw.digga.relevance.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.PathParser
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlinx.serialization.json.Json
import pw.digga.relevance.data.IconEdit
import pw.digga.relevance.data.open
import pw.digga.relevance.data.save

// Draws a changed icon exactly like app/src/lib/iconRender.ts, because both save the same settings.

private const val S = 512

/** The shapes for the badge, by name */
object Shapes {
    private var all: Map<String, String> = emptyMap()
    private val paths = HashMap<String, Path>()
    fun names(c: Context): List<String> = load(c).keys.toList()
    @Synchronized private fun load(c: Context) = all.ifEmpty { Json.decodeFromString<Map<String, String>>(c.assets.open("badges.json").bufferedReader().readText()).also { all = it } }
    @Synchronized fun path(c: Context, name: String): Path? = paths[name] ?: load(c)[name]?.let { PathParser.createPathFromPathData(it) }?.also { paths[name] = it }
}

fun color(hex: String): Int = runCatching { android.graphics.Color.parseColor(hex) }.getOrDefault(0xFF36271D.toInt())
fun hex(argb: Int): String = "#%06x".format(argb and 0xFFFFFF)

private fun font(weight: Int) = if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.DEFAULT, weight, false) else Typeface.DEFAULT_BOLD

private fun adjusted(img: Bitmap, e: IconEdit): Bitmap {
    val b = createBitmap(S, S)
    Canvas(b).drawBitmap(img, null, RectF(0f, 0f, S.toFloat(), S.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    if (e.hue == 0 && e.brightness == 0 && e.saturation == 0 && e.contrast == 0) return b
    val px = IntArray(S * S)
    b.getPixels(px, 0, S, 0, 0, S, S)
    val turn = e.hue / 360f
    val sat = 1 + e.saturation / 100f
    val bright = e.brightness / 100f
    val con = 1 + e.contrast / 100f
    fun part(p: Float, q: Float, at: Float): Float {
        val t = if (at < 0) at + 1 else if (at > 1) at - 1 else at
        return if (t < 1 / 6f) p + (q - p) * 6 * t else if (t < .5f) q else if (t < 2 / 3f) p + (q - p) * (2 / 3f - t) * 6 else p
    }
    fun last(v: Float) = ((v - .5f) * con + .5f + bright).coerceIn(0f, 1f).let { (it * 255).toInt() }
    for (i in px.indices) {
        val c = px[i]
        if (c ushr 24 == 0) continue
        val r = (c shr 16 and 255) / 255f
        val g = (c shr 8 and 255) / 255f
        val u = (c and 255) / 255f
        val hi = max(r, max(g, u))
        val lo = min(r, min(g, u))
        val l = (hi + lo) / 2
        var h = 0f
        var s = 0f
        if (hi != lo) {
            val d = hi - lo
            s = if (l > .5f) d / (2 - hi - lo) else d / (hi + lo)
            h = when (hi) { r -> (g - u) / d + (if (g < u) 6 else 0); g -> (u - r) / d + 2; else -> (r - g) / d + 4 } / 6
        }
        h = (h + turn + 1) % 1
        s = (s * sat).coerceIn(0f, 1f)
        val q = if (l < .5f) l * (1 + s) else l + s - l * s
        val p = 2 * l - q
        px[i] = (c and 0xFF000000.toInt()) or (last(if (s == 0f) l else part(p, q, h + 1 / 3f)) shl 16) or (last(if (s == 0f) l else part(p, q, h)) shl 8) or last(if (s == 0f) l else part(p, q, h - 1 / 3f))
    }
    b.setPixels(px, 0, S, 0, 0, S, S)
    return b
}

fun drawIcon(context: Context, base: Bitmap?, e: IconEdit, label: String): Bitmap {
    val out = base?.let { adjusted(it, e) } ?: createBitmap(S, S)
    val canvas = Canvas(out)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    /** Text around a middle, like textBaseline = middle */
    fun write(t: String, x: Float, y: Float, size: Float, weight: Int, color: Int, border: Pair<Float, Int>? = null, widest: Float = Float.MAX_VALUE) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; typeface = font(weight); textAlign = Paint.Align.CENTER }
        val w = p.measureText(t)
        if (w > widest) p.textScaleX = widest / w
        val base = y - (p.ascent() + p.descent()) / 2
        if (border != null) { p.style = Paint.Style.STROKE; p.strokeJoin = Paint.Join.ROUND; p.strokeWidth = border.first; p.color = border.second; canvas.drawText(t, x, base, p) }
        p.style = Paint.Style.FILL
        p.color = color
        canvas.drawText(t, x, base, p)
    }
    if (base == null) {
        fill.shader = LinearGradient(0f, 0f, S.toFloat(), S.toFloat(), 0xFFE9D9C2.toInt(), 0xFFCDB79A.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, S.toFloat(), S.toFloat(), fill)
        fill.shader = null
        write(label.take(1).uppercase().ifEmpty { "?" }, S / 2f, S / 2f + 10, 240f, 700, 0xFF6B5440.toInt())
    }
    val t = e.text
    if (t.enabled && t.value.isNotBlank()) {
        val size = 30 + t.size / 100f * 110
        val wide = Paint().apply { textSize = size; typeface = font(800) }.measureText(t.value)
        val pad = size * .35f
        val w = min(S - 20f, wide + pad * 2)
        val h = size * 1.3f
        val edge = 26f
        val x = when (t.position % 3) { 0 -> edge; 1 -> (S - w) / 2; else -> S - edge - w }
        val y = when (t.position / 3) { 0 -> edge; 1 -> (S - h) / 2; else -> S - edge - h }
        val box = RectF(x, y, x + w, y + h)
        if (t.bgEnabled) canvas.drawRoundRect(box, h * .32f, h * .32f, fill.apply { color = color(t.bg) })
        if (t.boxBorder) canvas.drawRoundRect(box, h * .32f, h * .32f, line.apply { strokeWidth = max(4f, size * .08f); color = color(t.boxBorderColor) })
        write(t.value, x + w / 2, y + h / 2, size, 800, color(t.fg), if (t.textBorder) max(4f, size * .12f) to color(t.textBorderColor) else null, w - pad)
    }
    val b = e.badge
    if (b.enabled) {
        val r = S * (b.size / 100f) / 2
        val x = if (b.corner.endsWith("l")) 14 + r else S - 14 - r
        val y = if (b.corner.startsWith("t")) 14 + r else S - 14 - r
        canvas.drawCircle(x, y, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = color(b.bg); setShadowLayer(7f, 0f, 4f, 0x38000000) })
        if (b.circleBorder) canvas.drawCircle(x, y, r - r * .05f, line.apply { strokeWidth = r * .1f; color = color(b.circleBorderColor) })
        if (b.icon.startsWith("text:")) {
            val s = b.icon.drop(5).ifEmpty { "RV" }
            write(s, x, y, min(r * .95f, r * 1.15f / max(1f, s.length * .55f)), 900, color(b.fg), if (b.iconBorder) r * .12f to color(b.iconBorderColor) else null)
        } else Shapes.path(context, b.icon)?.let { p ->
            val size = r * 1.2f
            canvas.save()
            canvas.translate(x - size / 2, y - size / 2)
            canvas.scale(size / 960, size / 960)
            canvas.translate(0f, 960f)
            if (b.iconBorder) canvas.drawPath(p, line.apply { strokeWidth = 90f; color = color(b.iconBorderColor) })
            canvas.drawPath(p, fill.apply { color = color(b.fg) })
            canvas.restore()
        }
    }
    return out
}

/** The files the build puts into the app: the icon, the front of an adaptive one, and the color behind it */
class IconFiles(val whole: ByteArray, val front: ByteArray, val back: String)

fun Bitmap.png(): ByteArray = ByteArrayOutputStream().also { compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

fun iconFiles(icon: Bitmap): IconFiles {
    val front = createBitmap(432, 432)
    Canvas(front).drawBitmap(icon.scale(252, 252), 90f, 90f, null)
    var r = 0; var g = 0; var b = 0; var n = 0
    for (i in 0 until S step 8) for ((x, y) in listOf(i to 2, i to S - 3, 2 to i, S - 3 to i)) {
        val c = icon.getPixel(x, y)
        if (c ushr 24 < 200) continue
        r += c shr 16 and 255; g += c shr 8 and 255; b += c and 255; n++
    }
    return IconFiles(icon.png(), front.png(), if (n < 10) "#FFFFFF" else "#%02X%02X%02X".format(r / n, g / n, b / n))
}
