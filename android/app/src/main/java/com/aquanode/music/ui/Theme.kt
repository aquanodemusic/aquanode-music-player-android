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
)

object Ink {
    val paper = Color(0xFFF4F0E4)
    val paper2 = Color(0xFFE9E4D3)
    val deep = Color(0xFF0C4467)    // cyan-leaning ink
    val blue = Color(0xFF1A7DB0)
    val wash = Color(0xFF5BB6DC)
    val faint = Color(0xFFB4DCEA)
}

val DarkPalette = AqPalette(
    ink = false,
    background = Brush.verticalGradient(listOf(Color(0xFF000000), Color(0xFF000000))),
    backgroundSolid = Color(0xFF000000),
    card = Color(0xFF17171B),
    cardLine = Color(0xFF26262C),
    text = Color(0xFFF2F2F5),
    textDim = Color(0xFF9B9BA3),
    accent = Color(0xFF3CC4FF),
    accentSoft = Color(0x333CC4FF),
    pill = Brush.horizontalGradient(listOf(Color(0xFF1A2A4A), Color(0xFF2B2752))),
    pillText = Color(0xFFFFFFFF),
    pillDim = Color(0xFFB8BCD8),
    knobTrack = Color(0xFF2C2C34),
    knobValue = Brush.sweepGradient(listOf(Color(0xFF2F6BFF), Color(0xFF3CC4FF), Color(0xFF6BE7FF), Color(0xFF2F6BFF))),
    placeholder = Color(0xFF26262C),
    titleFamily = FontFamily.SansSerif,
    titleStyle = FontStyle.Normal,
    logoFill = Brush.linearGradient(listOf(Color(0xFFA6FFFF), Color(0xFF3FD2FF), Color(0xFF2563EB))),
    logoOutline = Color.White,
)

val InkPalette = AqPalette(
    ink = true,
    background = Brush.verticalGradient(listOf(Color(0xFFD6ECF2), Ink.paper, Ink.paper, Color(0xFFEFEADB))),
    backgroundSolid = Ink.paper,
    card = Color(0xFFEEE8D8),
    cardLine = Color(0x330C4467),
    text = Ink.deep,
    textDim = Color(0xB31A7DB0),
    accent = Ink.blue,
    accentSoft = Color(0x331A7DB0),
    pill = Brush.linearGradient(listOf(Ink.deep, Ink.blue)),
    pillText = Ink.paper,
    pillDim = Color(0xCCE9E4D3),
    knobTrack = Color(0x260C4467),
    knobValue = Brush.sweepGradient(listOf(Ink.deep, Ink.blue, Ink.wash, Ink.deep)),
    placeholder = Ink.paper2,
    titleFamily = FontFamily.Serif,
    titleStyle = FontStyle.Italic,
    logoFill = Brush.linearGradient(listOf(Color(0xFF2FD8F2), Ink.blue, Ink.deep)),
    logoOutline = Color.White,
)

val LocalPalette = staticCompositionLocalOf { DarkPalette }

@Composable
fun AqTheme(ink: Boolean, content: @Composable () -> Unit) {
    val p = if (ink) InkPalette else DarkPalette
    val scheme = if (ink) lightColorScheme(
        primary = Ink.blue, onPrimary = Ink.paper, surface = Ink.paper, onSurface = Ink.deep,
        surfaceContainer = Ink.paper, background = Ink.paper, onBackground = Ink.deep,
        secondaryContainer = Ink.faint, onSecondaryContainer = Ink.deep, outline = Ink.blue,
        surfaceVariant = Ink.paper2, onSurfaceVariant = Ink.blue,
    ) else darkColorScheme(
        primary = Color(0xFF3CC4FF), onPrimary = Color.Black, surface = Color(0xFF1E1E24), onSurface = Color.White,
        surfaceContainer = Color(0xFF232329), background = Color.Black, onBackground = Color.White,
        secondaryContainer = Color(0xFF2B3A55), onSecondaryContainer = Color.White, outline = Color(0xFF55555E),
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
