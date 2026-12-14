package dev.opennb.notebook

import androidx.compose.foundation.Canvas
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import kotlin.random.Random

/**
 * Every colour of the app's look, in one place. The paper stays warm and light for writing;
 * the look lives in the chrome around it. Switch with ⋮ → "ערכת עיצוב".
 */
data class Palette(
    val id: String,
    val name: String,
    /** Behind the pages. */
    val desk: Color,
    /** Toolbar and headers. */
    val chrome: Color,
    /** Hairlines and rings on the chrome. */
    val line: Color,
    /** Icons and text on the chrome. */
    val ink: Color,
    val inkDim: Color,
    /** The moon colour: the active tool, the check button. */
    val glow: Color,
    val onGlow: Color,
    /** Selection, lasso and links on the paper and in panels (must read on both). */
    val accent: Color,
    /** Menus, dialogs, the Claude panel. */
    val surface: Color,
    val onSurface: Color,
    val danger: Color,
    val paper: Color,
    val grid: Color,
    val ruled: Color,
    val stars: Boolean,
)

val MOONLIGHT = Palette(
    id = "moon", name = "אור ירח",
    desk = Color(0xFF0B1020), chrome = Color(0xFF10172C), line = Color(0x33C9D3E6),
    ink = Color(0xFFC9D3E6), inkDim = Color(0xFF8792AE),
    glow = Color(0xFFE6ECF8), onGlow = Color(0xFF0E1530),
    accent = Color(0xFF6F8BD6),
    surface = Color(0xFF161E38), onSurface = Color(0xFFE3E8F3), danger = Color(0xFFFF8A80),
    paper = Color(0xFFFBF8F1), grid = Color(0xFFE1E4EA), ruled = Color(0xFFD5DCE8),
    stars = true,
)

val VIOLET = Palette(
    id = "violet", name = "סגול זוהר",
    desk = Color(0xFF15171E), chrome = Color(0xFF1C1F29), line = Color(0x33B8B2FF),
    ink = Color(0xFFCCCAE6), inkDim = Color(0xFF8C8AA8),
    glow = Color(0xFFB7ADFF), onGlow = Color(0xFF181430),
    accent = Color(0xFF8C7CFF),
    surface = Color(0xFF20232E), onSurface = Color(0xFFE6E4F2), danger = Color(0xFFFF8A80),
    paper = Color(0xFFFAF9F6), grid = Color(0xFFE2E1EA), ruled = Color(0xFFD7D5E6),
    stars = false,
)

val BRASS = Palette(
    id = "brass", name = "פליז",
    desk = Color(0xFF1A1917), chrome = Color(0xFF22201D), line = Color(0x40C9A45C),
    ink = Color(0xFFE0D2B0), inkDim = Color(0xFF9D927A),
    glow = Color(0xFFD9B66E), onGlow = Color(0xFF221A0C),
    accent = Color(0xFFB98A3A),
    surface = Color(0xFF282521), onSurface = Color(0xFFEDE4D0), danger = Color(0xFFFF8A80),
    paper = Color(0xFFFAF6EC), grid = Color(0xFFE6E0D2), ruled = Color(0xFFDCD3BE),
    stars = false,
)

val PALETTES = listOf(MOONLIGHT, VIOLET, BRASS)

object Theme {
    var p by mutableStateOf(MOONLIGHT)
    fun byId(id: String?) = PALETTES.firstOrNull { it.id == id } ?: MOONLIGHT

    fun scheme(): ColorScheme = darkColorScheme(
        primary = p.glow,
        onPrimary = p.onGlow,
        secondary = p.accent,
        background = p.desk,
        onBackground = p.onSurface,
        surface = p.surface,
        onSurface = p.onSurface,
        surfaceVariant = p.chrome,
        onSurfaceVariant = p.inkDim,
        surfaceContainer = p.surface,
        surfaceContainerHigh = p.surface,
        surfaceContainerHighest = p.surface,
        surfaceContainerLow = p.surface,
        outline = p.inkDim,
        outlineVariant = p.line,
        error = p.danger,
    )
}

/** Selection, lasso, links: reads on the paper and on the dark panels. */
internal val ACCENT: Color get() = Theme.p.accent

/** A crescent moon filling the draw area: a disc with a second, offset disc cut away. */
fun DrawScope.crescent(color: Color) {
    val r = size.minDimension / 2f
    val c = Offset(size.width / 2f, size.height / 2f)
    val outer = Path().apply { addOval(androidx.compose.ui.geometry.Rect(c, r)) }
    val inner = Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(c.x - r * 0.42f, c.y - r * 0.28f), r * 0.86f)) }
    val moon = Path().apply { op(outer, inner, PathOperation.Difference) }
    drawPath(moon, color)
}

@Composable
fun Crescent(color: Color, modifier: Modifier) {
    Canvas(modifier) { crescent(color) }
}

/** Fixed, faint stars behind the pages: drawn as small dots, cheap on the tablet's GPU. */
private val STARS: List<FloatArray> = Random(20261212).let { rnd ->
    List(90) { floatArrayOf(rnd.nextFloat(), rnd.nextFloat(), 0.6f + rnd.nextFloat() * 1.3f, 0.10f + rnd.nextFloat() * 0.35f) }
}

fun DrawScope.starfield() {
    if (!Theme.p.stars) return
    val base = Theme.p.ink
    for (s in STARS) drawCircle(base.copy(alpha = s[3]), s[2], Offset(s[0] * size.width, s[1] * size.height))
}

/** A colour part way from [a] to [b] (both ARGB). */
fun lerpArgb(a: Int, b: Int, t: Float): Int {
    val k = t.coerceIn(0f, 1f)
    fun ch(shift: Int) = (((a shr shift) and 0xFF) + (((b shr shift) and 0xFF) - ((a shr shift) and 0xFF)) * k).toInt()
    return (ch(24) shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
}

val MOON_SILVER: Int get() = Theme.p.glow.toArgb()
