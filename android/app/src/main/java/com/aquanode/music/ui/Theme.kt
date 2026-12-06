package com.aquanode.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** The two looks: dark (like the phone's own music player) and ink (blue ink on paper, as the Phrase Maker). */
data class AqPalette(
    val ink: Boolean,
    val background: Brush,
    val backgroundSolid: Color,
    val card: Color,
    val cardLine: Color,
    val text: Color,
    val textDim: Color,
    val accent: Color,
    val accentSoft: Color,
    val pill: Brush,
    val pillText: Color,
    val pillDim: Color,
    val knobTrack: Color,
    val knobValue: Brush,
    val placeholder: Color,
    val titleFamily: FontFamily,
    val titleStyle: FontStyle,
    val logoFill: Brush,
    val logoOutline: Color,
    val spectro: List<Color>,      // the spectrogram's colours, quiet to loud
)

object Ink {
    val paper = Color(0xFFF4F0E4)
    val paper2 = Color(0xFFE9E4D3)
    val deep = Color(0xFF0C4467)    // cyan-leaning ink
    val blue = Color(0xFF1A7DB0)
    val wash = Color(0xFF5BB6DC)
    val faint = Color(0xFFB4DCEA)
}

/**
 * The colour focus: 0 (and 1) is the app's own cyan blue; turning it goes round the colours - blue,
 * violet, purple, pink, red, brown, yellow, green, cyan and back. Every coloured part of the look moves
 * with it (its hue turned, its saturation and brightness as the colour there has them); greys and white
 * stay as they are.
 */
class ColorFocus(t0: Float) {
    private val t = ((t0 % 1f) + 1f) % 1f
    private val dh: Float
    private val sMul: Float
    private val vMul: Float

    init {
        val base = hsv(FOCUS_STOPS[0])
        // the stops' hues unwrapped, so the circle is gone round once
        val hs = FloatArray(FOCUS_STOPS.size); val ss = FloatArray(FOCUS_STOPS.size); val vs = FloatArray(FOCUS_STOPS.size)
        var last = -1f
        FOCUS_STOPS.forEachIndexed { i, c ->
            val h = hsv(c); var hue = h[0]
            while (hue < last) hue += 360f
            hs[i] = hue; ss[i] = h[1]; vs[i] = h[2]; last = hue
        }
        val x = t * (FOCUS_STOPS.size - 1)
        val k = x.toInt().coerceAtMost(FOCUS_STOPS.size - 2)
        val f = x - k
        dh = (hs[k] + (hs[k + 1] - hs[k]) * f) - base[0]
        sMul = (ss[k] + (ss[k + 1] - ss[k]) * f) / base[1]
        vMul = (vs[k] + (vs[k + 1] - vs[k]) * f) / base[2]
    }

    val neutral get() = t == 0f

    fun c(argb: Long): Color = c(Color(argb))

    fun c(col: Color): Color {
        if (neutral) return col
        val h = hsv(col)
        if (h[1] < 0.02f) return col
        val w = (h[1] / 0.25f).coerceIn(0f, 1f)   // (how coloured it is: the greyer, the less it changes)
        val out = floatArrayOf(
            ((h[0] + dh) % 360f + 360f) % 360f,
            (h[1] * (1f + (sMul - 1f) * w)).coerceIn(0f, 1f),
            (h[2] * (1f + (vMul - 1f) * w)).coerceIn(0f, 1f),
        )
        return Color(android.graphics.Color.HSVToColor((col.alpha * 255f).toInt(), out))
    }

    private fun hsv(c: Color): FloatArray = FloatArray(3).also { android.graphics.Color.colorToHSV(c.toArgb(), it) }
}

// round the colour circle from the app's own cyan blue: blue, violet, purple, pink, red, brown, yellow, green, cyan
private val FOCUS_STOPS = listOf(
    Color(0xFF3CC4FF), Color(0xFF3C7BFF), Color(0xFF8A5CFF), Color(0xFFB54DFF), Color(0xFFFF5CC8),
    Color(0xFFFF4D5E), Color(0xFFB8743F), Color(0xFFFFD43C), Color(0xFF4CE07A), Color(0xFF3CE6E6), Color(0xFF3CC4FF),
)

/** the colour circle the focus knob shows (its stops, for a sweep) */
val FOCUS_RING: List<Color> get() = FOCUS_STOPS

fun darkPalette(f: ColorFocus) = AqPalette(
    ink = false,
    background = Brush.verticalGradient(listOf(Color(0xFF000000), Color(0xFF000000))),
    backgroundSolid = Color(0xFF000000),
    card = f.c(0xFF17171B),
    cardLine = f.c(0xFF26262C),
    text = Color(0xFFF2F2F5),
    textDim = f.c(0xFF9B9BA3),
    accent = f.c(0xFF3CC4FF),
    accentSoft = f.c(0x333CC4FF),
    pill = Brush.horizontalGradient(listOf(f.c(0xFF1A2A4A), f.c(0xFF2B2752))),
    pillText = Color(0xFFFFFFFF),
    pillDim = f.c(0xFFB8BCD8),
    knobTrack = f.c(0xFF2C2C34),
    knobValue = Brush.sweepGradient(listOf(f.c(0xFF2F6BFF), f.c(0xFF3CC4FF), f.c(0xFF6BE7FF), f.c(0xFF2F6BFF))),
    placeholder = f.c(0xFF26262C),
    titleFamily = FontFamily.SansSerif,
    titleStyle = FontStyle.Normal,
    logoFill = Brush.linearGradient(listOf(f.c(0xFFA6FFFF), f.c(0xFF3FD2FF), f.c(0xFF2563EB))),
    logoOutline = Color.White,
    spectro = listOf(Color(0xFF07070A), f.c(0xFF0B2A5C), f.c(0xFF1E7BD8), f.c(0xFF3CC4FF), f.c(0xFFE8FBFF)),
)

fun inkPalette(f: ColorFocus) = AqPalette(
    ink = true,
    background = Brush.verticalGradient(listOf(f.c(0xFFD6ECF2), Ink.paper, Ink.paper, Color(0xFFEFEADB))),
    backgroundSolid = Ink.paper,
    card = Color(0xFFEEE8D8),
    cardLine = f.c(Color(0x330C4467)),
    text = f.c(Ink.deep),
    textDim = f.c(Color(0xB31A7DB0)),
    accent = f.c(Ink.blue),
    accentSoft = f.c(Color(0x331A7DB0)),
    pill = Brush.linearGradient(listOf(f.c(Ink.deep), f.c(Ink.blue))),
    pillText = Ink.paper,
    pillDim = Color(0xCCE9E4D3),
    knobTrack = f.c(Color(0x260C4467)),
    knobValue = Brush.sweepGradient(listOf(f.c(Ink.deep), f.c(Ink.blue), f.c(Ink.wash), f.c(Ink.deep))),
    placeholder = Ink.paper2,
    titleFamily = FontFamily.Serif,
    titleStyle = FontStyle.Italic,
    logoFill = Brush.linearGradient(listOf(f.c(0xFF2FD8F2), f.c(Ink.blue), f.c(Ink.deep))),
    logoOutline = Color.White,
    spectro = listOf(Ink.paper, f.c(Ink.faint), f.c(Ink.wash), f.c(Ink.blue), f.c(Ink.deep)),
)

val DarkPalette = darkPalette(ColorFocus(0f))
val InkPalette = inkPalette(ColorFocus(0f))

val LocalPalette = staticCompositionLocalOf { DarkPalette }

@Composable
fun AqTheme(ink: Boolean, focus: Float = 0f, content: @Composable () -> Unit) {
    val f = remember(focus) { ColorFocus(focus) }
    val p = remember(ink, focus) { if (ink) inkPalette(f) else darkPalette(f) }
    val scheme = if (ink) lightColorScheme(
        primary = f.c(Ink.blue), onPrimary = Ink.paper, surface = Ink.paper, onSurface = f.c(Ink.deep),
        surfaceContainer = Ink.paper, background = Ink.paper, onBackground = f.c(Ink.deep),
        secondaryContainer = f.c(Ink.faint), onSecondaryContainer = f.c(Ink.deep), outline = f.c(Ink.blue),
        surfaceVariant = Ink.paper2, onSurfaceVariant = f.c(Ink.blue),
    ) else darkColorScheme(
        primary = f.c(0xFF3CC4FF), onPrimary = Color.Black, surface = Color(0xFF1E1E24), onSurface = Color.White,
        surfaceContainer = Color(0xFF232329), background = Color.Black, onBackground = Color.White,
        secondaryContainer = f.c(0xFF2B3A55), onSecondaryContainer = Color.White, outline = Color(0xFF55555E),
        surfaceVariant = Color(0xFF26262C), onSurfaceVariant = Color(0xFFB0B0B8),
    )
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalPalette provides p, content = content)
    }
}

/** "Aquanode Music": a cyan-blue gradient with a white outline. Tapping it switches the look. */
@Composable
fun Logo(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val base = TextStyle(
        fontSize = 30.sp,
        fontWeight = FontWeight.ExtraBold,
        fontFamily = p.titleFamily,
        fontStyle = p.titleStyle,
        letterSpacing = (-0.3).sp,
    )
    Box(
        modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
    ) {
        Text("Aquanode Music", style = base.copy(color = p.logoOutline, drawStyle = Stroke(width = 7f, join = StrokeJoin.Round)))
        Text("Aquanode Music", style = base.copy(brush = p.logoFill))
    }
}

fun Modifier.aqBackground(p: AqPalette) = this.background(p.background)
