package pw.digga.relevance.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import pw.digga.relevance.R

/** The colors of the website (app/src/styles/global.css). */
@Immutable
data class Palette(
    val dark: Boolean, val bg: Color, val surface: Color, val container: Color, val high: Color, val text: Color, val ink: Color, val text2: Color, val muted: Color,
    val outline: Color, val olive: Color, val onOlive: Color, val oliveC: Color, val onOliveC: Color, val terra: Color, val terraC: Color, val onTerraC: Color,
    val plum: Color, val plumC: Color, val amber: Color, val amberC: Color, val onAmberC: Color, val error: Color, val errorC: Color, val stem: Color,
)

private val Light = Palette(
    false, Color(0xFFFCF2E6), Color(0xFFFEF8EF), Color(0xFFF5E6D4), Color(0xFFEDDAC4), Color(0xFF3B281C), Color(0xFF38200F), Color(0xFF5E4838), Color(0xFF7F6757),
    Color(0xFFECD9C5), Color(0xFF6B7028), Color(0xFFFFFAF0), Color(0xFFE7DFBA), Color(0xFF45470F), Color(0xFFB95D3D), Color(0xFFF9D9C5), Color(0xFF7A2F16),
    Color(0xFF75548A), Color(0xFFEADFF0), Color(0xFFD1902A), Color(0xFFFDE4B8), Color(0xFF674006), Color(0xFFB3412E), Color(0xFFF7D6CD), Color(0xFF6B5A3A),
)
private val Dark = Palette(
    true, Color(0xFF1B1612), Color(0xFF26201A), Color(0xFF312920), Color(0xFF3A3127), Color(0xFFF3E9DC), Color(0xFFFBF3E8), Color(0xFFDCCBB8), Color(0xFFAB9884),
    Color(0xFF463B30), Color(0xFFC3CD86), Color(0xFF2B310C), Color(0xFF3E4519), Color(0xFFE2E9B4), Color(0xFFEB9A7D), Color(0xFF5B2C1D), Color(0xFFFFD9CB),
    Color(0xFFD4B5E2), Color(0xFF4B3557), Color(0xFFF0BD5E), Color(0xFF4D3A12), Color(0xFFFBE2AE), Color(0xFFFFB4A3), Color(0xFF5F241A), Color(0xFFA08B62),
)

private val LocalPalette = staticCompositionLocalOf { Light }
val C: Palette @Composable get() = LocalPalette.current

@OptIn(ExperimentalTextApi::class)
private fun weight(w: Int) = Font(R.font.figtree, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
private val Figtree = FontFamily(weight(400), weight(500), weight(600), weight(700), weight(800))

object T {
    private val base = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp)
    val body = base
    val small = base.copy(fontSize = 13.sp, lineHeight = 18.sp)
    val strong = base.copy(fontWeight = FontWeight.SemiBold)
    val name = base.copy(fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 22.sp)
    val section = base.copy(fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-.01).em)
    val title = base.copy(fontWeight = FontWeight.ExtraBold, fontSize = 34.sp, lineHeight = 38.sp, letterSpacing = (-.025).em)
    val button = base.copy(fontWeight = FontWeight.Bold, fontSize = 16.sp)
}

@Composable
fun Look(content: @Composable () -> Unit) {
    val p = if (isSystemInDarkTheme()) Dark else Light
    val scheme = (if (p.dark) darkColorScheme() else lightColorScheme()).copy(
        primary = p.olive, onPrimary = p.onOlive, background = p.bg, surface = p.surface, onSurface = p.text, onBackground = p.text, error = p.error, outline = p.outline,
        surfaceVariant = p.container, onSurfaceVariant = p.text2, surfaceContainerHighest = p.high, surfaceContainerHigh = p.surface,
    )
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalPalette provides p, LocalContentColor provides p.text, LocalTextStyle provides T.body, content = content)
    }
}
