package com.aquanode.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aquanode.music.engine.NativeEngine
import com.aquanode.music.player.PlayMode
import com.aquanode.music.player.PlayerState
import kotlinx.coroutines.isActive
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.indication

/** The pill at the bottom: the song, mode, play / pause, next, and the bar to move around in it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MiniPlayer(
    s: PlayerState,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onMode: () -> Unit,
    onSeek: (Double) -> Unit,
    modifier: Modifier = Modifier,
    interval: com.aquanode.music.fx.IntervalState? = null,
    scratch: com.aquanode.music.fx.ScratchState = com.aquanode.music.fx.ScratchState(),
    onScratchBegin: (Double) -> Unit = {},
    onScratchMove: (Double) -> Unit = {},
    onScratchEnd: (Double) -> Unit = {},
    onSweepStart: (Int) -> Unit = {},   // Previous (-1) / Next (+1) held: the song swept through
    onSweepEnd: () -> Unit = {},
) {
    val p = LocalPalette.current
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val dur = s.duration.coerceAtLeast(0.001)
    // Scratch: where the song is heard (it glides after the finger), read every frame while it moves
    var live by remember { mutableStateOf<Double?>(null) }
    LaunchedEffect(scratch.byHand, s.current) {
        live = null
        if (!scratch.byHand || s.current == null) return@LaunchedEffect
        while (isActive) {
            withFrameNanos { }
            live = if (dragging || NativeEngine.isScratching()) NativeEngine.position() else null
        }
    }
    val heard = live?.coerceIn(0.0, dur)
    val pos = heard ?: if (dragging) dragValue.toDouble() * dur else s.position.coerceIn(0.0, dur)
    val posNow by rememberUpdatedState(s.position.coerceIn(0.0, dur))
    val durNow by rememberUpdatedState(dur)
    val scratchNow by rememberUpdatedState(scratch)
    val seekNow by rememberUpdatedState(onSeek)
    val beginNow by rememberUpdatedState(onScratchBegin)
    val moveNow by rememberUpdatedState(onScratchMove)
    val endNow by rememberUpdatedState(onScratchEnd)

    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .shadow(18.dp, RoundedCornerShape(30.dp))
            .clip(RoundedCornerShape(30.dp))
            .background(p.pill)
            // the pill is solid: a touch anywhere on it stays here and never reaches the song list below
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    // Consume blank-area downs only. Consuming moves in Final cancels
                    // child button gestures as soon as a resting finger shifts.
                    while (true) awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Final)
                        .changes.forEach { if (!it.previousPressed && it.pressed && !it.isConsumed) it.consume() }
                }
            }
            .padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Cover(s.current, 46, corner = 23)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    s.current?.name ?: "Nothing playing", color = p.pillText, fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontFamily = p.titleFamily, fontStyle = p.titleStyle,
                )
                Text(
                    s.mode.label, color = p.pillDim, fontSize = 12.sp, maxLines = 1,
                )
            }
            HoldButton(onPrevious, { onSweepStart(-1) }, onSweepEnd) {
                Icon(Icons.Default.SkipPrevious, "Previous song (hold to rewind)", tint = p.pillText, modifier = Modifier.size(30.dp))
            }
            IconButton(onClick = onToggle, modifier = Modifier.size(52.dp)) {
                Icon(
                    if (s.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    if (s.isPlaying) "Pause" else "Play", tint = p.pillText, modifier = Modifier.size(36.dp),
                )
            }
            HoldButton(onNext, { onSweepStart(1) }, onSweepEnd) {
                Icon(Icons.Default.SkipNext, "Next song (hold to fast-forward)", tint = p.pillText, modifier = Modifier.size(30.dp))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 6.dp)) {
            IconButton(onClick = onMode, modifier = Modifier.size(34.dp).padding(end = 2.dp)) {
                Icon(
                    when (s.mode) {
                        PlayMode.REPEAT_ONE -> Icons.Default.RepeatOne
                        PlayMode.NEXT -> Icons.AutoMirrored.Filled.PlaylistPlay
                        PlayMode.RANDOM -> Icons.Default.Shuffle
                    },
                    s.mode.label, tint = p.pillText, modifier = Modifier.size(21.dp),
                )
            }
            Text(
                formatTime(pos), color = p.pillDim, fontSize = 11.sp, textAlign = TextAlign.End, maxLines = 1,
                modifier = Modifier.width(52.dp).padding(end = 6.dp),
            )
            Box(Modifier.weight(1f).height(30.dp), contentAlignment = Alignment.Center) {
                val enabled = s.current != null
                val frac = (pos / dur).toFloat().coerceIn(0f, 1f)
                androidx.compose.foundation.Canvas(
                    Modifier
                        .fillMaxWidth()
                        .height(30.dp)
                        .pointerInput(enabled) {
                            if (!enabled) return@pointerInput
                            // press anywhere on the bar and slide. Without Scratch the playhead follows the
                            // finger and the song goes there when it is let go; with Scratch the song itself
                            // follows the finger, heard as it moves
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                down.consume()
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                fun at(x: Float) = (x / w).coerceIn(0f, 1f)
                                val sc = scratchNow
                                val d = durNow
                                val x0 = down.position.x
                                val from = posNow
                                // Fine's relative bar only while Scratch is on: with it off the bar is the whole
                                // song again, whatever mode Scratch was left in. In Stretch the song plays by
                                // itself: the bar is the plain bar (it goes where the finger lets go)
                                val hand = sc.byHand
                                val fine = hand && sc.fine
                                fun target(x: Float): Double =
                                    if (fine) (from + (x - x0) / w * sc.fineSeconds.toDouble()).coerceIn(0.0, d)
                                    else at(x).toDouble() * d
                                dragging = true
                                var t = target(x0)
                                dragValue = (t / d).toFloat()
                                if (hand) beginNow(t)
                                // (a resting finger still wobbles a pixel or two: while scratching that would
                                // move a frozen sound by tens of milliseconds, so such small moves are let be)
                                val wobble = 2.5f
                                var lastX = x0
                                try {
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!c.pressed) break
                                        c.consume()
                                        if (hand && kotlin.math.abs(c.position.x - lastX) < wobble) continue
                                        lastX = c.position.x
                                        t = target(c.position.x)
                                        dragValue = (t / d).toFloat()
                                        if (hand) moveNow(t)
                                    }
                                } finally {
                                    if (hand) endNow(t) else seekNow(t)
                                    dragging = false
                                }
                            }
                        }
                ) {
                    // the bar; with the Loop Interval on, what lies outside it in green
                    val h = 4.dp.toPx()
                    val top = (size.height - h) / 2f
                    val cr = androidx.compose.ui.geometry.CornerRadius(h / 2f, h / 2f)
                    val trackAlpha = if (enabled) 0.25f else 0.15f
                    drawRoundRect(p.pillText.copy(alpha = trackAlpha), topLeft = androidx.compose.ui.geometry.Offset(0f, top),
                        size = androidx.compose.ui.geometry.Size(size.width, h), cornerRadius = cr)
                    if (!enabled) return@Canvas
                    drawRoundRect(p.pillText, topLeft = androidx.compose.ui.geometry.Offset(0f, top),
                        size = androidx.compose.ui.geometry.Size(size.width * frac, h), cornerRadius = cr)
                    if (interval?.on == true) {
                        // outside the interval: green ahead, light green where it has played
                        fun seg(a: Float, b: Float, c: Color) {
                            if (b <= a) return
                            drawRoundRect(c, topLeft = androidx.compose.ui.geometry.Offset(size.width * a, top),
                                size = androidx.compose.ui.geometry.Size(size.width * (b - a), h), cornerRadius = cr)
                        }
                        for ((a, b) in listOf(0f to interval.start, interval.end to 1f)) {
                            seg(a, minOf(b, frac), OUTSIDE_GREEN_PLAYED)
                            seg(maxOf(a, frac), b, OUTSIDE_GREEN)
                        }
                    }
                    val cy = size.height / 2f
                    if (dragging && scratch.byHand) {
                        // Scratch: a ring where the finger is, the song (a dot) gliding after it
                        val ring = 10.dp.toPx()
                        val fx = (size.width * dragValue).coerceIn(ring, size.width - ring)
                        drawCircle(p.pillText, ring, androidx.compose.ui.geometry.Offset(fx, cy), style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                        val d = 5.dp.toPx()
                        drawCircle(p.pillText, d, androidx.compose.ui.geometry.Offset((size.width * frac).coerceIn(d, size.width - d), cy))
                    } else {
                        // the thumb (a little larger while held)
                        val r = (if (dragging) 9.dp else 7.dp).toPx()
                        drawCircle(p.pillText, r, androidx.compose.ui.geometry.Offset((size.width * frac).coerceIn(r, size.width - r), cy))
                    }
                }
            }
            Text(
                formatTime(s.duration), color = p.pillDim, fontSize = 11.sp, maxLines = 1,
                modifier = Modifier.width(52.dp).padding(start = 6.dp),
            )
        }
    }
}

/** the parts of a song outside the Loop Interval */
val OUTSIDE_GREEN = Color(0xFF4ADE80)
val OUTSIDE_GREEN_PLAYED = Color(0xFFB9F6CF)

/**
 * Previous / Next: a tap is the button as before; held for 0.4 s, it sweeps through the song until let go
 * (the circle lights while pressed, as an icon button's)
 */
@Composable
private fun HoldButton(onTap: () -> Unit, onHoldStart: () -> Unit, onHoldEnd: () -> Unit, content: @Composable () -> Unit) {
    val tapNow by rememberUpdatedState(onTap)
    val startNow by rememberUpdatedState(onHoldStart)
    val endNow by rememberUpdatedState(onHoldEnd)
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(
        Modifier
            .size(48.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .indication(source, androidx.compose.material3.ripple(bounded = false, radius = 24.dp))
            .semantics(mergeDescendants = true) {
                role = Role.Button
                onClick { tapNow(); true }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val press = PressInteraction.Press(down.position)
                    source.tryEmit(press)
                    var released = false
                    var holding = false
                    try {
                        // Only the timeout starts a sweep. A cancelled press is never a tap.
                        val tap = withTimeoutOrNull(400L) {
                            waitForUpOrCancellation()?.also { it.consume() } != null
                        }
                        if (tap == null) {
                            holding = true
                            startNow()
                            released = waitForUpOrCancellation()?.also { it.consume() } != null
                        } else if (tap) {
                            released = true
                            tapNow()
                        }
                    } finally {
                        if (holding) endNow()
                        source.tryEmit(if (released) PressInteraction.Release(press) else PressInteraction.Cancel(press))
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) { content() }
}
