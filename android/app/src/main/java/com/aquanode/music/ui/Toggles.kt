package com.aquanode.music.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The row above Resample: colour wheel, MP3 Quick Jumps and Auto Turn Off.
 * A tap switches one; a finger held on it for 2 seconds says what it does.
 */
@Composable
fun PlaybackToggles(
    focusKnob: @Composable () -> Unit,
    quickMp3: Boolean,
    onQuickMp3: (Boolean) -> Unit,
    autoTurnOff: Boolean,
    onAutoTurnOff: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        focusKnob()
        HoldInfoSwitch(
            Modifier.weight(1.15f), "MP3 Quick Jumps", quickMp3, onQuickMp3,
            "On, an MP3 is opened with Aquanode Music's own MP3 reader: a jump anywhere in it - a tap on the bar, " +
                "Scratch, holding Previous or Next - is heard at once, even in a file hours long. It gives exactly " +
                "the same sound as JUCE's reader.\n\nOff, MP3s are opened with JUCE's own reader, as before: a jump " +
                "to a part not played yet decodes everything on the way there, which takes seconds in a long file.\n\n" +
                "It applies from the next song opened (or the same one opened again). WAV and FLAC are not affected.",
        )
        HoldInfoSwitch(
            Modifier.weight(1f), "Auto Turn Off", autoTurnOff, onAutoTurnOff,
            "Turning Auto Turn Off off lets Aquanode Music keep playing even when music plays in another app " +
                "(a video, another player, a call).\n\nTurned on, Aquanode Music stops whenever something else " +
                "wants to play, as music players usually do - and switching it on while Aquanode Music plays stops it.\n\n" +
                "Unplugging headphones always stops it.",
        )
    }
}

/** a label and a small switch: a tap switches it, a finger held for 2 seconds opens what it does */
@Composable
private fun HoldInfoSwitch(modifier: Modifier, label: String, on: Boolean, onChange: (Boolean) -> Unit, info: String) {
    val p = LocalPalette.current
    var showInfo by remember { mutableStateOf(false) }
    val onNow by rememberUpdatedState(on)
    val switchNow by rememberUpdatedState(onChange)
    Row(
        modifier.heightIn(min = 48.dp).pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                var held = true
                val up = withTimeoutOrNull(2000L) {
                    val r = waitForUpOrCancellation()
                    held = false
                    r
                }
                if (!held) {
                    if (up != null) { up.consume(); switchNow(!onNow) }
                } else {
                    showInfo = true
                    // (the rest of the touch is the popup's)
                    while (true) {
                        val ev = awaitPointerEvent()
                        ev.changes.forEach { it.consume() }
                        if (ev.changes.none { it.pressed }) break
                    }
                }
            }
        },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label, color = if (on) p.text else p.textDim, fontSize = 12.sp, lineHeight = 15.sp,
            modifier = Modifier.weight(1f, fill = false),
            fontFamily = p.titleFamily, fontStyle = p.titleStyle,
        )
        Switch(on, null, modifier = Modifier.scale(0.72f), colors = SwitchDefaults.colors(checkedTrackColor = p.accent))
    }
    if (showInfo) AlertDialog(
        onDismissRequest = { showInfo = false },
        title = { Text(label) },
        text = { Text(info) },
        confirmButton = { TextButton({ showInfo = false }) { Text("Close") } },
    )
}
