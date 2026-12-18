package com.aquanode.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aquanode.music.fx.FxCatalog
import com.aquanode.music.fx.FxChain
import com.aquanode.music.fx.FxModule
import com.aquanode.music.fx.FxParam
import com.aquanode.music.fx.GranularState
import com.aquanode.music.fx.IntervalState
import com.aquanode.music.fx.LaneTarget
import com.aquanode.music.fx.NUM_SLOTS
import com.aquanode.music.fx.ParamKind
import com.aquanode.music.fx.ResampleState
import com.aquanode.music.fx.SlotState
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.pow

@Composable
fun EffectsScreen(
    fx: FxChain,
    slots: List<SlotState?>,
    resample: ResampleState,
    tempo: Float,
    lanes: List<LaneTarget?>,
    interval: IntervalState,
    granular: GranularState,
    scratch: com.aquanode.music.fx.ScratchState,
    songSeconds: Double,
    visible: Boolean,
    bottomPadding: Int,
    focusKnob: @Composable () -> Unit,
    quickMp3: Boolean = true,
    onQuickMp3: (Boolean) -> Unit = {},
    autoTurnOff: Boolean = true,
    onAutoTurnOff: (Boolean) -> Unit = {},
) {
    val p = LocalPalette.current
    val ahead by fx.lookahead.collectAsState()
    LazyColumn(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
            .background(p.card),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 14.dp, bottom = bottomPadding.dp + 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (ahead) item {
            // the Spectrogram's notes ahead: what sounds is the song as it is
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(p.accentSoft).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("The Spectrogram shows the notes ahead: the effects, Loop Interval, Scratch and Granulator are paused " +
                     "and Resample is held, so it shows the song exactly as you hear it.",
                    color = p.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
                PillButton("Stop", { fx.setLookahead(false) }, active = true)
            }
        }
        item { PlaybackToggles(focusKnob, quickMp3, onQuickMp3, autoTurnOff, onAutoTurnOff) }
        item { Box(Modifier.alpha(if (ahead) 0.45f else 1f)) { ResampleCard(resample) { fx.setResample(it) } } }
        item { IntervalCard(fx, interval, songSeconds) }
        item { ScratchCard(scratch) { fx.setScratch(it) } }
        item { GranularCard(granular) { fx.setGranular(it) } }
        for (i in 0 until NUM_SLOTS) {
            item(key = "slot$i") {
                val s = slots[i]
                if (s == null) EmptySlot(i) { fx.load(i, it) }
                else SlotCard(fx, i, s, visible, slots, lanes)
            }
        }
        item(key = "limiter") {
            val mode by fx.limiterMode.collectAsState()
            val time by fx.limiterTime.collectAsState()
            LimiterCard(mode, time, { fx.setLimiterMode(it) }, { fx.setLimiterTime(it) })
        }
        item {
            val tempoTypes = setOf("fx.delay", "fx.echo", "fx.dubecho", "fx.tapeecho", "fx.multibanddelay",
                "fx.reverser", "fx.stutter", "fx.beatrepeat", "fx.wah", "fx.trancegate", "fx.beatstretcher")
            val synced = slots.any { s -> s != null && s.module.typeId in tempoTypes }
            if (synced) TempoCard(tempo) { fx.setTempo(it) }
        }
    }
}

@Composable
private fun SectionCard(dim: Boolean = false, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(p.backgroundSolid.copy(alpha = if (p.ink) 0.55f else 0.55f))
            .border(1.dp, p.cardLine, RoundedCornerShape(22.dp))
            .padding(14.dp)
            .alpha(if (dim) 0.45f else 1f)
    ) { content() }
}

@Composable
private fun CardTitle(text: String, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Text(
        text, color = p.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        overflow = TextOverflow.Ellipsis, fontFamily = p.titleFamily, fontStyle = p.titleStyle, modifier = modifier,
    )
}

// ---- Resample: the varispeed at the source ---------------------------------------------------------
@Composable
private fun ResampleCard(r: ResampleState, onChange: (ResampleState) -> Unit) {
    val p = LocalPalette.current
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                CardTitle("Resample")
                if (!Collapse.collapsed("resample"))
                    Text("The song is read faster or slower: pitch and tempo move together (use Pitch Shifters for pitch changes only)",
                        color = p.textDim, fontSize = 12.sp)
            }
            Switch(r.on, { onChange(r.copy(on = it)) }, colors = SwitchDefaults.colors(checkedTrackColor = p.accent))
            CollapseChevron("resample")
        }
        if (!Collapse.collapsed("resample")) Column(Modifier.alpha(if (r.on) 1f else 0.45f)) {
            VSpace(10)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Segmented(listOf("Free", "Semitones"), if (r.semitoneMode) 1 else 0, {
                    onChange(r.copy(semitoneMode = it == 1, on = true))
                })
                Spacer(Modifier.weight(1f))
                PillButton("Reset", { onChange(r.copy(factor = 1f, semitones = 0)) })
            }
            VSpace(6)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (r.semitoneMode) {
                    Knob(
                        "Semitones", (r.semitones + 12) / 24f,
                        "${if (r.semitones > 0) "+" else ""}${r.semitones} st",
                        { n -> onChange(r.copy(semitones = (n * 24f - 12f).safeRound(), on = true)) },
                        { onChange(r.copy(semitones = 0)) }, size = 70, origin = 0.5f,
                    )
                    Text(
                        "plays at ×%.3f".format(2.0.pow(r.semitones / 12.0)), color = p.textDim, fontSize = 13.sp,
                        modifier = Modifier.padding(start = 10.dp),
                    )
                } else {
                    // 0.5x .. 2x, evenly in octaves
                    Knob(
                        "Speed", ((log2(r.factor.toDouble()) + 1.0) / 2.0).toFloat(),
                        "×%.3f".format(r.factor),
                        { n -> onChange(r.copy(factor = 2.0.pow(n * 2.0 - 1.0).toFloat(), on = true)) },
                        { onChange(r.copy(factor = 1f)) }, size = 70, origin = 0.5f,
                    )
                    val st = 12.0 * ln(r.factor.toDouble()) / ln(2.0)
                    Text(
                        "%+.2f semitones, %d %% tempo".format(st, (r.factor * 100f).safeRound()), color = p.textDim,
                        fontSize = 13.sp, modifier = Modifier.padding(start = 10.dp),
                    )
                }
            }
        }
    }
}

// ---- Loop Interval: a stretch of every song that plays round and round -------------------------------
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun IntervalCard(fx: FxChain, iv: IntervalState, songSeconds: Double) {
    val p = LocalPalette.current
    // the handles move freely; the engine hears the new interval when they are let go
    var range by remember(iv.start, iv.end) { mutableStateOf(iv.start..iv.end) }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                CardTitle("Loop Interval")
                if (!Collapse.collapsed("interval"))
                    Text("Each song loops between the Start and End markers; outside them, it goes on as normal",
                        color = p.textDim, fontSize = 12.sp)
            }
            Switch(iv.on, { fx.setInterval(iv.copy(on = it)) }, colors = SwitchDefaults.colors(checkedTrackColor = p.accent))
            CollapseChevron("interval")
        }
        if (!Collapse.collapsed("interval")) Column(Modifier.alpha(if (iv.on) 1f else 0.45f)) {
            VSpace(6)
            androidx.compose.material3.RangeSlider(
                value = range,
                onValueChange = { r -> if (r.endInclusive - r.start >= 0.01f) range = r },
                onValueChangeFinished = { fx.setInterval(iv.copy(start = range.start, end = range.endInclusive)) },
                valueRange = 0f..1f,
                colors = androidx.compose.material3.SliderDefaults.colors(
                    thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = OUTSIDE_GREEN.copy(alpha = 0.55f),
                ),
            )
            Row {
                Text("Start %.1f %%".format(range.start * 100f), color = p.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.weight(1f))
                Text("End %.1f %%".format(range.endInclusive * 100f), color = p.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
            if (songSeconds > 0)
                Text(
                    "In this song: ${formatTime(range.start * songSeconds)} to ${formatTime(range.endInclusive * songSeconds)}",
                    color = p.textDim, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp),
                )
        }
    }
}

// ---- Scratch: the playhead under the finger, like a record ------------------------------------------------
@Composable
private fun ScratchCard(sc: com.aquanode.music.fx.ScratchState, onChange: (com.aquanode.music.fx.ScratchState) -> Unit) {
    val p = LocalPalette.current
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                CardTitle("Scratch")
                if (!Collapse.collapsed("scratch"))
                    Text("A phase vocoder. Touch the playhead and the song glides after your finger at its own pitch; where it has caught up, " +
                         "it freezes. Let go and it plays on from there. It turns the Granulator off. " +
                         "If on, Inertia affects forward and rewind speeds when pressed.",
                        color = p.textDim, fontSize = 12.sp)
            }
            Switch(sc.on, { onChange(sc.copy(on = it)) }, colors = SwitchDefaults.colors(checkedTrackColor = p.accent))
            CollapseChevron("scratch")
        }
        if (!Collapse.collapsed("scratch")) Column(Modifier.alpha(if (sc.on) 1f else 0.45f)) {
            VSpace(8)
            Segmented(listOf("Coarse", "Fine", "Stretch"), if (sc.stretch) 2 else if (sc.fine) 1 else 0,
                { onChange(sc.copy(fine = it == 1, stretch = it == 2)) })
            Text(
                if (sc.stretch) "Stretch: the song plays by itself at %s, same pitch.".format(stretchText(sc.stretchSpeed))
                else if (sc.fine) "Fine: the whole bar is %.1f seconds of the song, from where your finger lands.".format(sc.fineSeconds)
                else "Coarse: the whole bar is the whole song.",
                color = p.textDim, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp),
            )
            if (sc.stretch) {
                VSpace(8)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Segmented(listOf("Forward", "Backward"), if (sc.stretchBack) 1 else 0, { onChange(sc.copy(stretchBack = it == 1)) })
                }
                VSpace(6)
                Segmented(listOf("Vocoder", "Rubber Band"), sc.stretchEngine, { onChange(sc.copy(stretchEngine = it)) })
                Text(
                    if (sc.stretchEngine == 1) "Most natural, heavier. Above 8x: Vocoder."
                    else "Light, exact stereo.",
                    color = p.textDim, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp),
                )
                if (sc.stretchEngine == 1) {
                    // Chain: slower than 0.6x, passes of about 0.71x each (steadier tones, softer attacks)
                    val passes = if (sc.stretchChain) com.aquanode.music.fx.rubberbandPasses(sc.stretchSpeed) else 1
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PillButton("Chain", { onChange(sc.copy(stretchChain = !sc.stretchChain)) }, active = sc.stretchChain)
                        Text(
                            if (!sc.stretchChain) "One pass."
                            else if (passes == 1) "Below 0.6x: passes of 0.6x to 0.9x."
                            else "$passes passes of %.2fx.".format(Math.pow(sc.stretchSpeed.toDouble(), 1.0 / passes)),
                            color = p.textDim, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                }
            }
            VSpace(6)
            Row(verticalAlignment = Alignment.Top) {
            if (sc.stretch) {
                // 0.05x .. 32x, as Inertia's travel; 1x a little to the left of the middle (double tap: 1x)
                Knob("Stretch", com.aquanode.music.fx.stretchToNorm(sc.stretchSpeed), stretchText(sc.stretchSpeed),
                    { n -> onChange(sc.copy(stretchSpeed = com.aquanode.music.fx.stretchFromNorm(n).let { v -> if (kotlin.math.abs(v - 1f) < 0.015f) 1f else v })) },
                    { onChange(sc.copy(stretchSpeed = 1f)) })
            } else if (!sc.fine) {
                Knob("Inertia", sc.inertia,
                    com.aquanode.music.fx.inertiaTopSpeed(sc.inertia).let { v ->
                        if (sc.inertia < 0.005f) "Off" else if (v < 0.095f) "%.2fx".format(v) else "%.1fx".format(v)
                    },
                    { onChange(sc.copy(inertia = if (it < 0.01f) 0f else it)) }, { onChange(sc.copy(inertia = 0f)) })
            }
            // Smooth, in every mode but Rubber Band's: 0 .. 2 s, finer near 0 (a square travel)
            if (!(sc.stretch && sc.stretchEngine == 1)) Knob("Smooth", kotlin.math.sqrt(sc.smooth / 2f),
                if (sc.smooth < 0.005f) "Off" else if (sc.smooth < 1f) "${(sc.smooth * 1000f).safeRound()} ms" else "%.2f s".format(sc.smooth),
                { n -> onChange(sc.copy(smooth = if (n < 0.02f) 0f else 2f * n * n)) }, { onChange(sc.copy(smooth = 0f)) })
            if (sc.fine && !sc.stretch) {
                // 0.1 .. 10 s on a log travel (finer steps where the spans are short), in 0.1 s steps
                val norm = (kotlin.math.ln(sc.fineSeconds.coerceIn(0.1f, 10f) / 0.1f) / kotlin.math.ln(100f))
                Knob("Bar Span", norm, "%.1f s".format(sc.fineSeconds),
                    { n -> onChange(sc.copy(fineSeconds = 0.1f * Math.pow(100.0, n.toDouble()).toFloat())) },
                    { onChange(sc.copy(fineSeconds = 3f)) })
            }
            }
        }
    }
}

/** a Stretch speed as the knob shows it */
private fun stretchText(v: Float): String = if (v < 0.095f) "%.3fx".format(v) else if (v < 10f) "%.2fx".format(v) else "%.1fx".format(v)

// ---- the Granulator at the playhead ---------------------------------------------------------------------
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GranularCard(g: GranularState, onChange: (GranularState) -> Unit) {
    val p = LocalPalette.current
    fun logNorm(v: Float, mn: Float, mx: Float) = (ln(v.coerceIn(mn, mx) / mn) / ln(mx / mn))
    fun logVal(n: Float, mn: Float, mx: Float) = mn * (mx / mn).toDouble().pow(n.toDouble()).toFloat()
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                CardTitle("Granulator")
                if (!Collapse.collapsed("granular"))
                    Text("Grains play from where the song plays; Scan at 0 % freezes it",
                        color = p.textDim, fontSize = 12.sp)
            }
            Switch(g.on, { onChange(g.copy(on = it)) }, colors = SwitchDefaults.colors(checkedTrackColor = p.accent))
            CollapseChevron("granular")
        }
        if (!Collapse.collapsed("granular")) Column(Modifier.alpha(if (g.on) 1f else 0.45f)) {
            VSpace(8)
            FlowRow(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Knob("Grain Size", logNorm(g.sizeMs, 5f, 1000f), "${g.sizeMs.safeRound()} ms",
                    { onChange(g.copy(sizeMs = logVal(it, 5f, 1000f))) }, { onChange(g.copy(sizeMs = 80f)) })
                Knob("Density", logNorm(g.density, 1f, 200f), "%.1f /s".format(g.density),
                    { onChange(g.copy(density = logVal(it, 1f, 200f))) }, { onChange(g.copy(density = 25f)) })
                Knob("Spray", g.sprayMs / 2000f, "${g.sprayMs.safeRound()} ms",
                    { onChange(g.copy(sprayMs = it * 2000f)) }, { onChange(g.copy(sprayMs = 60f)) })
                Knob("Scan", g.scan / 2f, "${(g.scan * 100f).safeRound()} %",
                    { onChange(g.copy(scan = (it * 2f).let { v -> if (kotlin.math.abs(v - 1f) < 0.03f) 1f else v })) },
                    { onChange(g.copy(scan = 1f)) }, origin = 0.5f)
                Knob("Pitch", (g.pitch + 24f) / 48f, "%+.1f st".format(g.pitch),
                    { onChange(g.copy(pitch = (it * 48f - 24f).let { v -> (v * 2f).safeRound() / 2f })) },
                    { onChange(g.copy(pitch = 0f)) }, origin = 0.5f)
                Knob("Pitch Spread", g.pitchSpread / 12f, "±%.1f st".format(g.pitchSpread),
                    { onChange(g.copy(pitchSpread = it * 12f)) }, { onChange(g.copy(pitchSpread = 0f)) })
                Knob("Stereo", g.stereo, "${(g.stereo * 100f).safeRound()} %",
                    { onChange(g.copy(stereo = it)) }, { onChange(g.copy(stereo = 0.5f)) })
                Knob("Reverse", g.reverse, "${(g.reverse * 100f).safeRound()} %",
                    { onChange(g.copy(reverse = it)) }, { onChange(g.copy(reverse = 0f)) })
                Knob("Mix", g.mix, "${(g.mix * 100f).safeRound()} %",
                    { onChange(g.copy(mix = it)) }, { onChange(g.copy(mix = 1f)) })
            }
        }
    }
}

@Composable
private fun LimiterCard(mode: Int, timeMs: Float, onMode: (Int) -> Unit, onTime: (Float) -> Unit) {
    val p = LocalPalette.current
    SectionCard {
        CardTitle("Limiter")
        Text(
            when (mode) {
                0 -> "Turns loud parts down smoothly, no crackle"
                1 -> "Peaks are clipped directly, crackles when loud"
                else -> "No Limits: This mode can get very loud and noisy"
            },
            color = p.textDim, fontSize = 12.sp,
        )
        // (the Time right beside the Mode)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ChoiceBox("Mode", listOf("Smooth", "Classic", "Off"), mode, onMode)
            if (mode == 0) Knob(
                "Time", com.aquanode.music.fx.limiterTimeToNorm(timeMs), "${timeMs.safeRound()} ms",
                { onTime(com.aquanode.music.fx.limiterTimeFromNorm(it)) }, { onTime(com.aquanode.music.fx.LIMITER_TIME_DEFAULT) },
            )
        }
    }
}

@Composable
private fun TempoCard(tempo: Float, onChange: (Float) -> Unit) {
    val p = LocalPalette.current
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                CardTitle("Tempo")
                Text("For the effects that follow a tempo (synced delays, Beat Repeat, Stutter …)", color = p.textDim, fontSize = 12.sp)
            }
            Knob(
                "BPM", (tempo - 40f) / 200f, "${tempo.safeRound()}",
                { onChange((40f + it * 200f).safeRound().toFloat()) }, { onChange(120f) },
            )
        }
    }
}

// ---- the five slots ---------------------------------------------------------------------------
@Composable
private fun ModulePicker(slot: Int, open: Boolean, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val p = LocalPalette.current
    DropdownMenu(open, onDismissRequest = onDismiss, modifier = Modifier.width(300.dp)) {
        FxCatalog.groups
            .map { (g, mods) -> g to mods.filter { it.slotOnly < 0 || it.slotOnly == slot } }
            .filter { it.second.isNotEmpty() }
            .forEachIndexed { gi, (group, mods) ->
            if (gi > 0) HorizontalDivider()
            Text(
                group, color = p.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                fontFamily = p.titleFamily, fontStyle = p.titleStyle,
                modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 2.dp),
            )
            mods.forEach { m ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(m.name, fontSize = 15.sp)
                            Text(m.description, fontSize = 11.sp, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, color = p.textDim)
                        }
                    },
                    onClick = { onDismiss(); onPick(m.typeId) },
                )
            }
        }
    }
}

@Composable
private fun EmptySlot(index: Int, onPick: (String) -> Unit) {
    val p = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .border(1.dp, p.cardLine, RoundedCornerShape(22.dp))
                .clickable { open = true }
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SlotBadge(index)
            Spacer(Modifier.width(12.dp))
            Text("Add an effect", color = p.textDim, fontSize = 16.sp, fontFamily = p.titleFamily, fontStyle = p.titleStyle,
                modifier = Modifier.weight(1f))
            Icon(Icons.Default.Add, null, tint = p.accent)
        }
        ModulePicker(index, open, { open = false }, onPick)
    }
}

@Composable
private fun SlotBadge(index: Int) {
    val p = LocalPalette.current
    Box(
        Modifier.size(28.dp).clip(CircleShape).background(p.accentSoft),
        contentAlignment = Alignment.Center,
    ) { Text("${index + 1}", color = p.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SlotCard(fx: FxChain, index: Int, s: SlotState, visible: Boolean, slots: List<SlotState?>, lanes: List<LaneTarget?>) {
    val p = LocalPalette.current
    var pick by remember { mutableStateOf(false) }
    val m = s.module
    val isLanes = m.typeId == "util.autolanes"
    SectionCard {
        // header: number, name (tap to swap), bypass, move, unload
        Row(verticalAlignment = Alignment.CenterVertically) {
            SlotBadge(index)
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) {
                CardTitle(m.name, Modifier.clickable { pick = true })
                ModulePicker(index, pick, { pick = false }) { fx.load(index, it) }
            }
            // the buttons closer together, so the name has more room (the icons keep their size)
            IconButton(onClick = { fx.setBypass(index, !s.bypass) }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.PowerSettingsNew, if (s.bypass) "Turn on" else "Bypass",
                    tint = if (s.bypass) p.textDim.copy(alpha = 0.5f) else p.accent)
            }
            IconButton(onClick = { fx.unload(index) }, modifier = Modifier.size(26.dp)) {
                Icon(Icons.Default.Close, "Unload this module", tint = p.textDim, modifier = Modifier.size(20.dp))
            }
            // the effect before / after this one in the picker, in its place
            IconButton(onClick = { fx.step(index, -1) }, modifier = Modifier.size(26.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "The effect before", tint = p.textDim, modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = { fx.step(index, 1) }, modifier = Modifier.size(26.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, "The effect after", tint = p.textDim, modifier = Modifier.size(20.dp))
            }
            val up = fx.canMove(index, index - 1)
            val down = fx.canMove(index, index + 1)
            IconButton(onClick = { fx.move(index, index - 1) }, enabled = up, modifier = Modifier.size(26.dp)) {
                Icon(Icons.Default.ArrowUpward, "Move up", tint = p.textDim.copy(alpha = if (up) 1f else 0.3f), modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = { fx.move(index, index + 1) }, enabled = down, modifier = Modifier.size(26.dp)) {
                Icon(Icons.Default.ArrowDownward, "Move down", tint = p.textDim.copy(alpha = if (down) 1f else 0.3f), modifier = Modifier.size(20.dp))
            }
            CollapseChevron("slot$index", Modifier.size(28.dp))
        }
        if (!Collapse.collapsed("slot$index")) {
        Column(Modifier.alpha(if (s.bypass) 0.45f else 1f)) {
            // the module's own controls (the lanes' Shape and Step sit with each lane below)
            val flow = m.typeId == "plugin.floweq"
            var page by remember(index, m.typeId) { mutableStateOf(0) }
            var target by remember(index, m.typeId) { mutableStateOf(1) }
            if (flow) {
                VSpace(10)
                Segmented(listOf("Bell 1", "Bell 2", "Bell 3"), page, { page = it })
            }
            val shown = m.params.filter { prm ->
                if (!s.isVisible(prm)) return@filter false
                val id = prm.id
                when {
                    flow -> id.startsWith("f${page}_") && id.count { it == '_' } == 1
                    isLanes -> !id.startsWith("shape") && !id.startsWith("step")
                    else -> true
                }
            }
            // the graphic EQs: their dots on a graph first, then the knobs (of the dot selected)
            if (m.typeId in EQ_GRAPH_TYPES) { VSpace(10); EqGraph(fx, index, s) }
            if (shown.isNotEmpty()) {
                VSpace(8)
                // the knobs together, then the menus and buttons
                val knobs = shown.filter { it.kind == ParamKind.ROTARY || it.kind == ParamKind.HBAR || it.isLongList }
                val others = shown.filter { it !in knobs }
                if (knobs.isNotEmpty())
                    FlowRow(horizontalArrangement = Arrangement.Start, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        knobs.forEach { prm -> ParamControl(fx, index, s, prm) }
                    }
                if (others.isNotEmpty())
                    FlowRow(horizontalArrangement = Arrangement.Start, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        others.forEach { prm -> ParamControl(fx, index, s, prm) }
                    }
            }
            if (flow) {
                VSpace(8)
                Segmented(listOf("Frequency", "Gain", "Q"), target, { target = it })
                VSpace(8)
                val base = "f${page}_" + listOf("freq", "gain", "q")[target]
                val synced = s.value(base + "_sync") > 0.5f
                FlowRow(verticalArrangement = Arrangement.Center) {
                    m.param(base + "_sync")?.let { prm ->
                        PillButton("Sync", { fx.setParam(index, prm, if (synced) 0f else 1f) }, active = synced)
                    }
                    if (synced) m.param(base + "_syncdiv")?.let { prm ->
                        ChoiceBox("Cycle", prm.choices, s.value(prm.id).safeRound(), { fx.setParam(index, prm, it.toFloat()) })
                    } else m.param(base + "_time")?.let { ParamControl(fx, index, s, it) }
                }
                VSpace(8)
                CurveEditor(fx, index, s, page * 3 + target)
            }
            // drawn curves, note matrices, viewers
            if (m.curve) { VSpace(10); CurveEditor(fx, index, s) }
            if (m.matrix == "spq") { VSpace(10); SpqMatrix(fx, index, s) }
            if (m.matrix == "sine") { VSpace(10); SineExtras(fx, index, s); VSpace(8); SineMatrix(fx, index, s) }
            if (m.viewer != null) { VSpace(6); Viewer(fx, index, m.viewer, visible && !s.bypass) }
            if (isLanes) { VSpace(10); LanesEditor(fx, s, slots, lanes, visible && !s.bypass) }
            if (m.typeId == "rec.flac") { VSpace(6); RecordPanel() }
            if (m.typeId == "fx.trancegate") { VSpace(10); TranceGateSteps(fx, index, s) }
            if (m.typeId == "fx.pitcheq") { VSpace(10); PitchKeys(fx, index, s) }
            if (m.typeId == "fx.beatstretcher") { VSpace(10); BeatStretcherLanes(fx, index, s) }
            if (m.typeId == "fx.splinefold") { VSpace(10); SplineEditor(fx, index, s) }
            if (m.typeId == "fx.xyviewer") { VSpace(10); XYViewerEditor(fx, index, s, visible && !s.bypass) }
        }
        VSpace(10)
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (m.viewer == null && !isLanes && m.typeId != "rec.flac" && !m.typeId.startsWith("loop."))
                PillButton(
                    "In parallel",
                    { fx.setParallel(index, !s.parallel) }, active = s.parallel,
                )
            Spacer(Modifier.weight(1f))
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .border(1.dp, p.cardLine, RoundedCornerShape(50))
                    .clickable { fx.unload(index) }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Close, null, tint = p.text, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Unload this module", color = p.text, fontSize = 13.sp)
            }
        }
        }
    }
}

@Composable
private fun ParamControl(fx: FxChain, slot: Int, s: SlotState, prm: FxParam) {
    val v = s.values.getOrElse(prm.index) { prm.def }
    if (prm.kind == ParamKind.COMBO && prm.choices == listOf("Off", "On")) {
        // a switch: one pill, lit when on
        PillButton(prm.label, { fx.setParam(slot, prm, if (v > 0.5f) 0f else 1f) }, active = v > 0.5f)
        return
    }
    when {
        // a long list (for example, the delays' note values): a knob
        prm.isLongList -> Knob(
            prm.label, prm.toNorm(v), prm.format(v),
            { fx.setParam(slot, prm, prm.fromNorm(it)) },
            { fx.setParam(slot, prm, prm.def) },
        )
        else -> ParamControlPlain(fx, slot, prm, v)
    }
}

@Composable
private fun ParamControlPlain(fx: FxChain, slot: Int, prm: FxParam, v: Float) {
    when (prm.kind) {
        ParamKind.COMBO, ParamKind.STEPPED ->
            ChoiceBox(prm.label, prm.choices, v.safeRound(), { fx.setParam(slot, prm, it.toFloat()) })
        ParamKind.BUTTON -> PillButton(prm.label, { fx.press(slot, prm) })
        else -> Knob(
            prm.label, prm.toNorm(v), prm.format(v),
            { fx.setParam(slot, prm, prm.fromNorm(it)) },
            { fx.setParam(slot, prm, prm.def) },
            origin = if (prm.min < 0f && prm.max > 0f) prm.toNorm(0f) else null,
        )
    }
}

/** The Sine Filterbank Retuner's controls that live on its card in Aquanode Modular */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SineExtras(fx: FxChain, slot: Int, s: SlotState) {
    val m: FxModule = s.module
    val notes = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    FlowRow(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        m.param("root")?.let { root ->
            ChoiceBox("Root", notes, s.value("root").safeRound(), { fx.setParam(slot, root, it.toFloat()) })
        }
        ChoiceBox("Stamp a scale", m.scales, -1, { fx.stampSineScale(slot, it) })
        listOf("muteLow" to "Mute Low", "muteHigh" to "Mute High", "freeze" to "Freeze").forEach { (id, label) ->
            m.param(id)?.let { prm ->
                val on = s.value(id) > 0.5f
                PillButton(label, { fx.setParam(slot, prm, if (on) 0f else 1f) }, active = on)
            }
        }
    }
}
