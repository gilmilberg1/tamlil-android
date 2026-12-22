package app.tamlil.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tamlil.R

/**
 * The look of gil's apps (from Kinsight, "obsidian liquid glass"): a deep black,
 * a soft lavender light, glass with a thin lavender rim, uneven pebbles of glass,
 * Heebo for text and Gveret Levin (handwriting) for day names.
 */
object Ink {
    val black = Color(0xFF07070A)
    val ambience = Color(0xFF1A132B)
    val deep = Color(0xFF3B2A7A)
    val lavender = Color(0xFFC5B4E3)
    val glow = Color(0xFFA890D8)
    val lilac = Color(0xFFCDBDFF)
    val violet = Color(0xFF8E6BFF)
    val primary = Color(0xFFBBA7FF)
    val onPrimary = Color(0xFF1B1238)
    val text = Color(0xFFF4F1EC)
    val textSoft = Color(0xFFC9C6D6)
    val muted = Color(0xFF9A98A8)
    val navMuted = Color(0xFFA7A1BD)
    val glass = Color(0xA6181620)
    val bar = Color(0xD115121F)
    val rim = Color(0x59C5B4E3)
    val rimSoft = Color(0x1FC5B4E3)
    val danger = Color(0xFFFF8A9A)
}

val Heebo = FontFamily(
    Font(R.font.heebo_regular, FontWeight.Normal),
    Font(R.font.heebo_medium, FontWeight.Medium),
    Font(R.font.heebo_bold, FontWeight.Bold),
    Font(R.font.heebo_extrabold, FontWeight.ExtraBold),
)

/** Gveret Levin draws digits like letters, so it is used for words only. */
val Gveret = FontFamily(Font(R.font.gveret_levin, FontWeight.Normal))

object Type {
    val title = TextStyle(
        fontFamily = Heebo, fontWeight = FontWeight.ExtraBold, fontSize = 32.sp, color = Ink.text,
        shadow = Shadow(Ink.glow.copy(alpha = 0.75f), Offset.Zero, 36f),
    )
    val body = TextStyle(fontFamily = Heebo, fontSize = 15.sp, color = Ink.text, lineHeight = 24.sp)
    val bodyMedium = body.copy(fontWeight = FontWeight.Medium)
    val small = TextStyle(fontFamily = Heebo, fontSize = 12.sp, color = Ink.muted, lineHeight = 16.sp)
    val label = TextStyle(fontFamily = Heebo, fontSize = 13.sp, color = Ink.muted, lineHeight = 18.sp)
    val day = TextStyle(
        fontFamily = Gveret, fontSize = 24.sp, color = Ink.lavender,
        shadow = Shadow(Ink.glow.copy(alpha = 0.6f), Offset.Zero, 24f),
    )
    val button = TextStyle(fontFamily = Heebo, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Ink.text)
}

@Composable
fun TamlilTheme(content: @Composable () -> Unit) {
    // Hebrew first: everything runs right to left, whatever the phone's language.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { content() }
}

/** An uneven pebble, as CSS writes border-radius: four horizontal radii, then four vertical (fractions). */
class Pebble(private val h: FloatArray, private val v: FloatArray) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val w = size.width
        val hh = size.height
        var f = 1f
        f = minOf(f, 1f / maxOf(1f, h[0] + h[1]))
        f = minOf(f, 1f / maxOf(1f, h[3] + h[2]))
        f = minOf(f, 1f / maxOf(1f, v[0] + v[3]))
        f = minOf(f, 1f / maxOf(1f, v[1] + v[2]))
        return Outline.Rounded(
            RoundRect(
                0f, 0f, w, hh,
                topLeftCornerRadius = CornerRadius(h[0] * w * f, v[0] * hh * f),
                topRightCornerRadius = CornerRadius(h[1] * w * f, v[1] * hh * f),
                bottomRightCornerRadius = CornerRadius(h[2] * w * f, v[2] * hh * f),
                bottomLeftCornerRadius = CornerRadius(h[3] * w * f, v[3] * hh * f),
            )
        )
    }

    companion object {
        val A = Pebble(floatArrayOf(0.62f, 0.38f, 0.46f, 0.54f), floatArrayOf(0.58f, 0.44f, 0.56f, 0.42f))
        val B = Pebble(floatArrayOf(0.45f, 0.55f, 0.6f, 0.4f), floatArrayOf(0.52f, 0.48f, 0.55f, 0.45f))
    }
}

/** Dark glass with a 1dp lavender rim. */
fun Modifier.glass(shape: Shape, fill: Color = Ink.glass, rim: Color = Ink.rim): Modifier =
    this.background(fill, shape).border(1.dp, rim, shape)

/** A soft round light behind something (the "orb" of the design). */
fun Modifier.halo(color: Color = Ink.violet, strength: Float = 0.45f, spread: Float = 0.7f): Modifier =
    this.drawBehind {
        val r = maxOf(size.width, size.height) * spread
        drawCircle(
            Brush.radialGradient(
                listOf(color.copy(alpha = strength), color.copy(alpha = 0f)),
                center = center, radius = r,
            ),
            radius = r, center = center,
        )
    }

/** The background of every screen: deep black with a muted purple light from the top. */
fun Modifier.ambience(centerX: Float = 0.7f, centerY: Float = 0f, color: Color = Ink.ambience, strength: Float = 0.95f): Modifier =
    this.background(Ink.black).drawBehind {
        val c = Offset(size.width * centerX, size.height * centerY)
        val r = size.width * 1.1f
        drawRect(
            Brush.radialGradient(listOf(color.copy(alpha = strength), color.copy(alpha = 0f)), center = c, radius = r)
        )
    }

/**
 * A line icon drawn from SVG path data on a 24-unit grid, like the icons in the design.
 * Never an X or a plus (gil's rule): only arrows, words and shapes.
 */
@Composable
fun LineIcon(d: String, color: Color, size: Dp = 22.dp, stroke: Float = 1.8f, modifier: Modifier = Modifier) {
    val path = remember(d) { PathParser().parsePathString(d).toPath() }
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension / 24f
        scale(s, s, pivot = Offset.Zero) {
            drawPath(path, color, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

object Icons {
    const val wave = "M4 10v4M8 7v10M12 4v16M16 8v8M20 11v2"
    const val lines = "M5 6h14M5 11h14M5 16h9"
    const val folder = "M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"
    const val folderOpen = "M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2zM14 13h-5M11 10.5L8.5 13 11 15.5"
    const val search = "M11 4.5a6.5 6.5 0 1 1 0 13a6.5 6.5 0 1 1 0-13zM16 16l4.5 4.5"
    const val mic = "M12 3a3 3 0 0 1 3 3v5a3 3 0 0 1-6 0V6a3 3 0 0 1 3-3zM6 11a6 6 0 0 0 12 0M12 17v3"
    const val phone = "M5 4h4l2 5-2.5 1.5a11 11 0 0 0 5 5L15 13l5 2v4a1 1 0 0 1-1 1A16 16 0 0 1 4 5a1 1 0 0 1 1-1z"
    const val chat = "M4 5h16v11H9l-5 4z"
    const val download = "M12 4v11M7.5 10.5L12 15l4.5-4.5M5 19h14"
    const val back = "M9 6l6 6-6 6"
    const val chevron = "M15 6l-6 6 6 6"
    const val copy = "M9 9h10v11H9zM5 15V4h10"
    const val share = "M18 4a2 2 0 1 1 0 4a2 2 0 1 1 0-4zM6 10a2 2 0 1 1 0 4a2 2 0 1 1 0-4zM18 16a2 2 0 1 1 0 4a2 2 0 1 1 0-4zM8 11l8-4.5M8 13l8 4.5"
    const val check = "M5 12.5l4.5 4.5L19 7.5"
    const val play = "M8 5.5v13l10.5-6.5z"
    const val pause = "M8 5v14M16 5v14"
    const val trash = "M5 7h14M10 7V5h4v2M7 7l1 13h8l1-13"
}
