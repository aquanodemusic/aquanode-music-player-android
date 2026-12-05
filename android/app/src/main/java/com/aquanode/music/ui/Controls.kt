package com.aquanode.music.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

/**
 * A plain knob: drag up / right to turn it up, double-tap for its default.
 * norm is 0..1; the caller maps it to the value.
 */
@Composable
fun Knob(
    label: String,
    norm: Float,
    valueText: String,
    onNorm: (Float) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
    size: Int = 58,
    origin: Float? = null,      // where the value arc starts (0..1): the knob's zero, for knobs that go both ways
) {
    val p = LocalPalette.current
    val current by rememberUpdatedState(norm)
    val setter by rememberUpdatedState(onNorm)
    val reset by rememberUpdatedState(onReset)
    var dragNorm by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    Column(modifier.width(78.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(
            Modifier
                .size(size.dp)
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { reset() })
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { dragNorm = current; dragging = true },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                    ) { change, amount ->
                        change.consume()
                        dragNorm = (dragNorm + (amount.x - amount.y) / (220.dp.toPx())).coerceIn(0f, 1f)
                        setter(dragNorm)
                    }
                }
        ) {
            val stroke = size.dp.toPx() * 0.09f
            val r = this.size.minDimension / 2f - stroke
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            val start = 135f
            val sweep = 270f
            val tl = Offset(c.x - r, c.y - r)
            val sz = Size(r * 2, r * 2)
            drawArc(p.knobTrack, start, sweep, false, tl, sz, style = Stroke(stroke, cap = StrokeCap.Round))
            val n = norm.coerceIn(0f, 1f)
            if (origin != null) {
                val o = origin.coerceIn(0f, 1f)
                drawArc(p.knobValue, start + sweep * minOf(o, n), sweep * kotlin.math.abs(n - o), false, tl, sz,
                    style = Stroke(stroke, cap = StrokeCap.Round))
            } else if (n > 0.002f) {
                drawArc(p.knobValue, start, sweep * n, false, tl, sz, style = Stroke(stroke, cap = StrokeCap.Round))
            }
            val a = Math.toRadians((start + sweep * n).toDouble())
            val inner = r * 0.55f
            drawLine(
                p.text, c + Offset((cos(a) * inner * 0.35f).toFloat(), (sin(a) * inner * 0.35f).toFloat()),
                c + Offset((cos(a) * inner).toFloat(), (sin(a) * inner).toFloat()),
                strokeWidth = stroke * 0.7f, cap = StrokeCap.Round,
            )
        }
        Text(label, color = p.textDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, fontFamily = p.titleFamily, fontStyle = p.titleStyle)
        Text(valueText, color = if (dragging) p.accent else p.text, fontSize = 11.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, fontWeight = FontWeight.Medium)
    }
}

/** A labelled choice (a combo or a stepped knob of the module): tap for the list. */
@Composable
fun ChoiceBox(label: String, choices: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    Column(modifier.width(158.dp).padding(vertical = 4.dp)) {
        Text(label, color = p.textDim, fontSize = 11.sp, maxLines = 1, fontFamily = p.titleFamily, fontStyle = p.titleStyle,
            modifier = Modifier.padding(start = 4.dp))
        Box {
            Row(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, p.cardLine, RoundedCornerShape(12.dp))
                    .clickable { open = true }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(choices.getOrElse(selected) { "-" }, color = p.text, fontSize = 13.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).width(116.dp))
                Icon(Icons.Default.ArrowDropDown, null, tint = p.textDim)
            }
            DropdownMenu(open, onDismissRequest = { open = false }) {
                choices.forEachIndexed { i, c ->
                    DropdownMenuItem(
                        text = { Text(c) },
                        onClick = { open = false; onSelect(i) },
                        trailingIcon = { if (i == selected) Icon(Icons.Default.Check, null) },
                    )
                }
            }
        }
    }
}

/** A small pill button (module buttons like Roll or Learn Template, toggles) */
@Composable
fun PillButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, active: Boolean = false) {
    val p = LocalPalette.current
    Box(
        modifier
            .padding(4.dp)
            .clip(RoundedCornerShape(50))
            .border(1.dp, if (active) p.accent else p.cardLine, RoundedCornerShape(50))
            .then(if (active) Modifier.background(p.accentSoft) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (active) p.accent else p.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** two or three mutually exclusive options side by side */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .border(1.dp, p.cardLine, RoundedCornerShape(50)),
        horizontalArrangement = Arrangement.Center,
    ) {
        options.forEachIndexed { i, o ->
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .then(if (i == selected) Modifier.background(p.accentSoft) else Modifier)
                    .clickable { onSelect(i) }
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text(o, color = if (i == selected) p.accent else p.textDim, fontSize = 13.sp,
                    fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

fun formatTime(seconds: Double): String {
    val s = seconds.coerceAtLeast(0.0).toLong()
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

@Composable
fun VSpace(h: Int) = Spacer(Modifier.height(h.dp))

/** rounding that a NaN or an endless number can't turn into a crash (Kotlin's roundToInt throws on NaN) */
fun Float.safeRound(): Int = if (isNaN()) 0 else kotlin.math.round(this.coerceIn(-1e9f, 1e9f)).toInt()
fun Double.safeRound(): Int = if (isNaN()) 0 else kotlin.math.round(this.coerceIn(-1e9, 1e9)).toInt()
