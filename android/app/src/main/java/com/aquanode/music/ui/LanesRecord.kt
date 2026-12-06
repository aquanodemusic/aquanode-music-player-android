package com.aquanode.music.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aquanode.music.fx.FxChain
import com.aquanode.music.fx.LaneTarget
import com.aquanode.music.fx.Recording
import com.aquanode.music.fx.SlotState
import kotlinx.coroutines.isActive

private val LANE_COLOURS = listOf(Color(0xFF4FD8C8), Color(0xFFFFB04F), Color(0xFFFF7FB8), Color(0xFFA8E05A))
private val LANE_COLOURS_INK = listOf(Color(0xFF1F8C80), Color(0xFFB86E12), Color(0xFFB83C78), Color(0xFF5E8F1E))

// ---- Automation Lanes (slot 1) -----------------------------------------------------------------------
@Composable
fun LanesEditor(fx: FxChain, s: SlotState, slots: List<SlotState?>, lanes: List<LaneTarget?>, active: Boolean) {
    val p = LocalPalette.current
    val colours = if (p.ink) LANE_COLOURS_INK else LANE_COLOURS
    var confirm by remember { mutableStateOf(false) }
    // the lanes' patterns and where they are, read each frame while shown
    val patterns = remember { List(4) { FloatArray(96) } }
    var phase by remember { mutableFloatStateOf(0f) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(active, s.values) {
        for (k in 0 until 4) fx.lanePattern(k, patterns[k])
        tick++
        var frames = 0
        while (isActive && active) {
            withFrameNanos { }
            phase = fx.lanePhase()
            if (++frames % 15 == 0) { for (k in 0 until 4) fx.lanePattern(k, patterns[k]); tick++ }
        }
    }

    Column {
        PillButton("Fill places 2 to 5 with random effects", { confirm = true })
        if (confirm) AlertDialog(
            onDismissRequest = { confirm = false },
            confirmButton = { TextButton({ confirm = false; fx.fillWithRandomEffects() }) { Text("Fill them") } },
            dismissButton = { TextButton({ confirm = false }) { Text("Keep my effects") } },
            title = { Text("Four random effects?") },
            text = { Text("This replaces whatever is in places 2 to 5 with four effects, each played by one of the lanes.") },
        )
        for (k in 0 until 4) {
            VSpace(10)
            val c = colours[k]
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).border(1.dp, p.cardLine, RoundedCornerShape(16.dp))
                    .padding(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(c))
                    Spacer(Modifier.width(8.dp))
                    Text("Lane ${k + 1}", color = p.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        fontFamily = p.titleFamily, fontStyle = p.titleStyle)
                    Spacer(Modifier.weight(1f))
                    PillButton("Roll", { fx.rollLane(k) })
                }
                // the pattern over Length, and where the lanes are now
                Canvas(Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(10.dp)).background(p.placeholder.copy(alpha = 0.7f))) {
                    tick
                    val pts = patterns[k]
                    val path = Path()
                    for (i in pts.indices) {
                        val x = i / (pts.size - 1f) * size.width
                        val y = size.height - 3f - pts[i].coerceIn(0f, 1f) * (size.height - 6f)
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, c, style = Stroke(2.dp.toPx()))
                    val px = phase * size.width
                    drawLine(p.text.copy(alpha = 0.6f), Offset(px, 0f), Offset(px, size.height), 1.5f)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    s.module.param("shape${k + 1}")?.let { prm ->
                        ChoiceBox("Shape", prm.choices, s.value(prm.id).safeRound(), { fx.setParam(0, prm, it.toFloat()) },
                            Modifier.width(150.dp))
                    }
                    s.module.param("step${k + 1}")?.let { prm ->
                        ChoiceBox("Step", prm.choices, s.value(prm.id).safeRound(), { fx.setParam(0, prm, it.toFloat()) },
                            Modifier.width(150.dp))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LaneTargetPicker(lanes[k], slots, Modifier.weight(1f)) { fx.setLane(k, it) }
                    val t = lanes[k]
                    if (t != null)
                        Knob("Depth", t.depth, "${(t.depth * 100).safeRound()} %",
                            { fx.setLane(k, t.copy(depth = it)) }, { fx.setLane(k, t.copy(depth = 1f)) }, size = 46)
                }
            }
        }
    }
}

@Composable
private fun LaneTargetPicker(t: LaneTarget?, slots: List<SlotState?>, modifier: Modifier, onPick: (LaneTarget?) -> Unit) {
    val p = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    val label = t?.let { tt ->
        val st = slots.getOrNull(tt.slot)
        val prm = st?.module?.param(tt.paramId)
        if (st == null || prm == null) null else "Place ${tt.slot + 1} · ${st.module.name} · ${prm.label}"
    } ?: "Drives nothing yet"
    Column(modifier.padding(vertical = 4.dp)) {
        Text("Drives", color = p.textDim, fontSize = 11.sp, fontFamily = p.titleFamily, fontStyle = p.titleStyle,
            modifier = Modifier.padding(start = 4.dp))
        Box {
            Row(
                Modifier.clip(RoundedCornerShape(12.dp)).border(1.dp, p.cardLine, RoundedCornerShape(12.dp))
                    .clickable { open = true }.padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, color = if (t == null) p.textDim else p.text, fontSize = 13.sp, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Icon(Icons.Default.ArrowDropDown, null, tint = p.textDim)
            }
            DropdownMenu(open, onDismissRequest = { open = false }, modifier = Modifier.width(290.dp)) {
                DropdownMenuItem(text = { Text("Nothing") }, onClick = { open = false; onPick(null) },
                    trailingIcon = { if (t == null) Icon(Icons.Default.Check, null) })
                var any = false
                for (slot in 1 until slots.size) {
                    val st = slots[slot] ?: continue
                    val targets = st.module.params.filter { it.target }
                    if (targets.isEmpty()) continue
                    any = true
                    HorizontalDivider()
                    Text("Place ${slot + 1} · ${st.module.name}", color = p.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 2.dp))
                    targets.forEach { prm ->
                        val on = t?.slot == slot && t.paramId == prm.id
                        DropdownMenuItem(
                            text = { Text(prm.label) },
                            onClick = { open = false; onPick(LaneTarget(slot, prm.id, t?.depth ?: 1f)) },
                            trailingIcon = { if (on) Icon(Icons.Default.Check, null) },
                        )
                    }
                }
                if (!any) Text("Put effects into places 2 to 5 first.", color = p.textDim, fontSize = 13.sp,
                    modifier = Modifier.padding(16.dp))
            }
        }
    }
}

// ---- Record (slot 5) -----------------------------------------------------------------------------------
@Composable
fun RecordPanel() {
    val p = LocalPalette.current
    val st by Recording.status.collectAsStateWithLifecycle()
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val red = Color(0xFFE5484D)
            Box(
                Modifier.size(64.dp).clip(CircleShape).border(2.dp, if (st.recording) red else p.cardLine, CircleShape)
                    .clickable(enabled = !st.saving) { if (st.recording) Recording.stop() else Recording.start() },
                contentAlignment = Alignment.Center,
            ) {
                if (st.recording) Box(Modifier.size(22.dp).clip(RoundedCornerShape(4.dp)).background(red))
                else Box(Modifier.size(26.dp).clip(CircleShape).background(red))
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        st.saving -> "Saving…"
                        st.recording -> "Recording"
                        else -> "Record"
                    },
                    color = p.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, fontFamily = p.titleFamily, fontStyle = p.titleStyle,
                )
                Text("${formatTime(st.seconds)} / ${formatTime(Recording.MAX_SECONDS)}", color = p.textDim, fontSize = 13.sp)
                Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(p.knobTrack)) {
                    Box(Modifier.fillMaxWidth((st.seconds / Recording.MAX_SECONDS).toFloat().let { if (it.isFinite()) it.coerceIn(0f, 1f) else 0f }).height(4.dp).background(if (st.recording) red else p.accent))
                }
            }
        }
        VSpace(8)
        Text(
            st.message ?: "Records what reaches it while a song plays (Resample and the effects in places 1 to 4 included), up to 3 minutes. " +
                "Each take becomes a new file, output1.flac, output2.flac … in Music/AquanodeMusic.",
            color = p.textDim, fontSize = 12.sp,
        )
    }
}
