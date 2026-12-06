package com.aquanode.music.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aquanode.music.engine.NativeEngine
import com.aquanode.music.fx.FxChain
import com.aquanode.music.fx.SlotState
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

// The cards of Aquanode Modular's Trance Gate, Pitch Lock Filter, Beat Stretcher and Spline Folder,
// redrawn for a finger: what is tapped and drawn there is set here the same way.

// ---- Trance Gate: its steps (as many as the Rate fits in a bar), each on or off, and connected ones ----------
@Composable
fun TranceGateSteps(fx: FxChain, slot: Int, s: SlotState) {
    val p = LocalPalette.current
    val rate = s.value("rate").safeRound()
    val steps = com.aquanode.music.fx.tranceGateSteps(rate).coerceIn(1, 32)
    val group = com.aquanode.music.fx.tranceGateGroup(rate)
    val rows = if (steps > 16) 2 else 1
    val perRow = (steps + rows - 1) / rows
    var connect by remember { mutableStateOf(false) }
    val stateNow by rememberUpdatedState(s)
    val slotNow by rememberUpdatedState(slot)
    val stepsNow by rememberUpdatedState(steps)
    val connectNow by rememberUpdatedState(connect)

    // (the engine's step count follows the Rate; set again here should an older chain still differ)
    androidx.compose.runtime.LaunchedEffect(steps) {
        if (s.value("steps").safeRound() != steps) s.module.param("steps")?.let { fx.setParam(slot, it, steps.toFloat()) }
    }

    fun cellAt(o: Offset, w: Float, h: Float): Int {
        val n = stepsNow; val rs = if (n > 16) 2 else 1; val pr = (n + rs - 1) / rs
        val c = (o.x / w * pr).toInt().coerceIn(0, pr - 1)
        val r = (o.y / h * rs).toInt().coerceIn(0, rs - 1)
        return (r * pr + c).takeIf { it < n } ?: -1
    }
    fun on(i: Int) = stateNow.value("st$i") > 0.5f
    fun tied(i: Int) = stateNow.value("tie$i") > 0.5f
    fun set(values: List<Pair<String, Float>>) {
        val st = stateNow
        val changed = values.filter { (id, v) -> st.module.param(id) != null && st.value(id) != v }
        if (changed.isNotEmpty()) fx.setParams(slotNow, changed)
    }

    Column {
        Segmented(listOf("Steps", "Connect"), if (connect) 1 else 0, { connect = it == 1 })
        VSpace(8)
        Canvas(
            Modifier
                .fillMaxWidth()
                .height((rows * 40).dp)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val w = size.width.toFloat(); val h = size.height.toFloat()
                        val first = cellAt(down.position, w, h)
                        if (first < 0) return@awaitEachGesture
                        down.consume()
                        val n = stepsNow
                        if (!connectNow) {
                            // Steps: tap a step to flip it; slide along to paint the others the same way
                            val paint = !on(first)
                            set(listOf("st$first" to if (paint) 1f else 0f))
                            var last = first
                            while (true) {
                                val ev = awaitPointerEvent()
                                val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!c.pressed) break
                                c.consume()
                                val i = cellAt(c.position, w, h)
                                if (i >= 0 && i != last) { set(listOf("st$i" to if (paint) 1f else 0f)); last = i }
                            }
                        } else {
                            // Connect: slide across steps to make them one long gate (they are switched on);
                            // a tap connects a step to the next one, or cuts the connection
                            var reached = first
                            while (true) {
                                val ev = awaitPointerEvent()
                                val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!c.pressed) break
                                c.consume()
                                val i = cellAt(c.position, w, h)
                                if (i >= 0 && i != reached) {
                                    reached = i
                                    val lo = minOf(first, i); val hi = maxOf(first, i)
                                    set((lo..hi).map { "st$it" to 1f } + (lo until hi).map { "tie$it" to 1f })
                                }
                            }
                            if (reached == first) {
                                val next = (first + 1) % n
                                set(if (tied(first)) listOf("tie$first" to 0f)
                                    else listOf("tie$first" to 1f, "st$first" to 1f, "st$next" to 1f))
                            }
                        }
                    }
                }
        ) {
            val gap = 3.dp.toPx()
            val groupGap = if (group > 0) gap else 0f
            val cw = size.width / perRow
            val ch = size.height / rows
            val cr = CornerRadius(5.dp.toPx())
            // each step's pill
            val rects = (0 until steps).map { i ->
                val r = i / perRow; val c = i % perRow
                val lead = if (group > 0 && c % group == 0 && c > 0) groupGap / 2 else 0f
                val trail = if (group > 0 && (c + 1) % group == 0 && c < perRow - 1) groupGap / 2 else 0f
                androidx.compose.ui.geometry.Rect(c * cw + gap / 2 + lead, r * ch + gap / 2, (c + 1) * cw - gap / 2 - trail, (r + 1) * ch - gap / 2)
            }
            for (i in 0 until steps) {
                val rc = rects[i]
                if (on(i)) drawRoundRect(p.accent, rc.topLeft, rc.size, cr)
                else {
                    drawRoundRect(p.placeholder.copy(alpha = 0.7f), rc.topLeft, rc.size, cr)
                    drawRoundRect(p.cardLine, rc.topLeft, rc.size, cr, style = Stroke(1.dp.toPx()))
                }
            }
            // the connections: the gap between two connected steps filled, so they read as one long pill
            for (i in 0 until steps) {
                val next = (i + 1) % steps
                if (!(tied(i) && on(i) && on(next)) || steps < 2) continue
                val a = rects[i]; val b = rects[next]
                val inset = a.height * 0.18f
                if (next > i && a.top == b.top)
                    drawRect(p.accent, Offset(a.right - 1f, a.top + inset), Size(b.left - a.right + 2f, a.height - 2 * inset))
                else {
                    // across the row's end (or round to the first step): a stub out of one, into the other
                    drawRect(p.accent, Offset(a.right - 1f, a.top + inset), Size(gap / 2 + 1f, a.height - 2 * inset))
                    drawRect(p.accent, Offset(b.left - gap / 2, b.top + inset), Size(gap / 2 + 1f, b.height - 2 * inset))
                }
            }
        }
        Text(
            if (connect) "Slide across steps to connect them: one long gate, no gap between. Tap a step to connect it to the next, or to cut it."
            else "Tap a step to switch it; slide to paint. As many steps as the Rate fits in a bar (dotted: three bars).",
            color = p.textDim, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp, start = 4.dp),
        )
    }
}

// ---- Pitch Lock Filter: the keys that stay (every other note in Lo..Hi is dampened) --------------------
private val KEY_NAMES = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
private val SCALES: List<Pair<String, List<Int>>> = listOf(
    "Major" to listOf(0, 2, 4, 5, 7, 9, 11),
    "Minor" to listOf(0, 2, 3, 5, 7, 8, 10),
    "Harmonic Minor" to listOf(0, 2, 3, 5, 7, 8, 11),
    "Dorian" to listOf(0, 2, 3, 5, 7, 9, 10),
    "Major Pentatonic" to listOf(0, 2, 4, 7, 9),
    "Minor Pentatonic" to listOf(0, 3, 5, 7, 10),
    "Blues" to listOf(0, 3, 5, 6, 7, 10),
    "Whole Tone" to listOf(0, 2, 4, 6, 8, 10),
    "Root and Fifth" to listOf(0, 7),
    "None (passes through)" to emptyList(),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PitchKeys(fx: FxChain, slot: Int, s: SlotState) {
    val p = LocalPalette.current
    val tm = rememberTextMeasurer()
    val stateNow by rememberUpdatedState(s)
    val slotNow by rememberUpdatedState(slot)
    var root by remember { mutableIntStateOf(0) }
    Column {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(46.dp)
                .pointerInput(Unit) {
                    detectTapGestures { o ->
                        val i = (o.x / size.width * 12).toInt().coerceIn(0, 11)
                        val st = stateNow
                        st.module.param("nc$i")?.let { fx.setParam(slotNow, it, if (st.value("nc$i") > 0.5f) 0f else 1f) }
                    }
                }
        ) {
            val gap = 3.dp.toPx()
            val cw = size.width / 12
            for (i in 0 until 12) {
                val on = s.value("nc$i") > 0.5f
                val black = i in listOf(1, 3, 6, 8, 10)
                val tl = Offset(i * cw + gap / 2, 0f)
                val sz = Size(cw - gap, size.height)
                val cr = CornerRadius(6.dp.toPx())
                when {
                    on -> drawRoundRect(p.accent, tl, sz, cr)
                    black -> drawRoundRect(p.textDim.copy(alpha = 0.35f), tl, sz, cr)
                    else -> drawRoundRect(p.placeholder.copy(alpha = 0.8f), tl, sz, cr)
                }
                drawRoundRect(p.cardLine, tl, sz, cr, style = Stroke(1.dp.toPx()))
                val t = tm.measure(KEY_NAMES[i], TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Medium))
                drawText(t, color = if (on) p.placeholder else p.text,
                    topLeft = Offset(i * cw + (cw - t.size.width) / 2f, size.height - t.size.height - 4.dp.toPx()))
            }
        }
        FlowRow(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(top = 4.dp)) {
            ChoiceBox("Root", KEY_NAMES, root, { root = it })
            ChoiceBox("Set the keys to a scale", SCALES.map { it.first }, -1, { k ->
                val notes = SCALES[k].second.map { (it + root) % 12 }.toSet()
                fx.setParams(slotNow, (0 until 12).map { "nc$it" to if (it in notes) 1f else 0f })
            })
        }
        Text("Lit keys stay; every other note between Lo and Hi is dampened. No keys lit: it passes through.",
            color = p.textDim, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp, start = 4.dp))
    }
}

// ---- Beat Stretcher: the Time and Volume curves over a cycle ------------------------------------------------
private const val BS_TIME_RES = 256
private const val BS_VOL_RES = 64
private const val BS_TIME_DRAWN = 12
private const val BS_VOL_DRAWN = 8

/** how far behind (in cycles) at phase ph, as Aquanode Modular's presets have it */
private fun bsTimePreset(preset: Int, ph: Double): Double {
    fun stutter(x: Double, seg: Double, rep: Double): Double { val inn = x % seg; return floor(inn / rep + 1.0e-9) * rep }
    return when (preset) {
        1 -> ph * 0.5
        2 -> (if (ph < 0.5) ph else ph - 0.5) * 0.5
        3 -> ph * 0.75
        4 -> ph * ph * 0.5
        5 -> if (ph < 0.75) 0.0 else { val u = (ph - 0.75) / 0.25; 0.25 * u * u * 0.5 }
        6 -> if (ph >= 1.0) stutter(0.999999, 0.25, 1.0 / 16.0) else stutter(ph, 0.25, 1.0 / 16.0)
        7 -> if (ph >= 1.0) stutter(0.999999, 0.125, 1.0 / 32.0) else stutter(ph, 0.125, 1.0 / 32.0)
        8 -> if (ph >= 1.0) 0.75 else floor(ph * 4.0 + 1.0e-9) * 0.25
        9 -> if (ph < 0.5) 0.0 else 2.0 * (ph - 0.5)
        10 -> { val x = if (ph >= 1.0) 0.25 else ph % 0.25; if (x < 0.125) 0.0 else 2.0 * (x - 0.125) }
        11 -> 0.06 * (1.0 - cos(2.0 * PI * 4.0 * ph))
        else -> 0.0
    }
}

private fun bsVolumePreset(preset: Int, i: Int): Float {
    val s16 = i / 4
    return when (preset) {
        1 -> if (i % 8 < 4) 1f else 0f
        2 -> if (i % 4 < 2) 1f else 0f
        3 -> if (i % 16 >= 8) 1f else 0f
        4 -> { val u = (i % 16) / 16f; kotlin.math.sin((PI / 2).toFloat() * min(1f, u * 1.3f + 0.05f)) }
        5 -> { val pat = intArrayOf(1, 0, 1, 1, 0, 1, 1, 0, 1, 0, 1, 1, 0, 1, 0, 1); pat[s16 and 15] * (if (i % 4 < 3) 1f else 0f) }
        6 -> (i + 1).toFloat() / BS_VOL_RES
        7 -> {
            var h = (s16 + 11).toUInt() * 2654435761u
            h = h xor (h shr 13)
            if ((h and 0xFFu) < 160u && i % 4 < 3) (if (((h shr 8) and 1u) != 0u) 1f else 0.6f) else 0f
        }
        else -> 1f
    }
}

private fun parseAttr(xml: String, name: String): List<Float>? =
    Regex("$name=\"([^\"]*)\"").find(xml)?.groupValues?.get(1)?.split(',')?.mapNotNull { it.trim().toFloatOrNull() }

@Composable
fun BeatStretcherLanes(fx: FxChain, slot: Int, s: SlotState) {
    val p = LocalPalette.current
    val tm = rememberTextMeasurer()
    // the drawn curves as the module holds them (the presets are worked out here as there)
    var drawnTime by remember(slot) {
        mutableStateOf(parseAttr(runCatching { NativeEngine.customState(slot) }.getOrDefault(""), "time")
            ?.takeIf { it.size == BS_TIME_RES + 1 } ?: List(BS_TIME_RES + 1) { 0f })
    }
    var drawnVol by remember(slot) {
        mutableStateOf(parseAttr(runCatching { NativeEngine.customState(slot) }.getOrDefault(""), "volume")
            ?.takeIf { it.size == BS_VOL_RES } ?: List(BS_VOL_RES) { 1f })
    }
    val timePreset = s.value("time").safeRound().coerceIn(0, BS_TIME_DRAWN)
    val volPreset = s.value("volume").safeRound().coerceIn(0, BS_VOL_DRAWN)
    val shownTime = if (timePreset == BS_TIME_DRAWN) drawnTime else List(BS_TIME_RES + 1) { bsTimePreset(timePreset, it / BS_TIME_RES.toDouble()).toFloat() }
    val shownVol = if (volPreset == BS_VOL_DRAWN) drawnVol else List(BS_VOL_RES) { bsVolumePreset(volPreset, it) }
    val stateNow by rememberUpdatedState(s)
    val slotNow by rememberUpdatedState(slot)
    val shownTimeNow by rememberUpdatedState(shownTime)
    val shownVolNow by rememberUpdatedState(shownVol)

    fun send(t: List<Float>, v: List<Float>) {
        val ts = t.joinToString(",") { String.format(Locale.US, "%.4f", it) }
        val vs = v.joinToString(",") { String.format(Locale.US, "%.3f", it) }
        fx.setCustom(slotNow, "<BEATSTRETCH time=\"$ts\" volume=\"$vs\"/>")
    }
    fun setPreset(id: String, v: Int) { stateNow.module.param(id)?.let { fx.setParam(slotNow, it, v.toFloat()) } }

    Column {
        Text("Time (lower: further behind)", color = p.textDim, fontSize = 11.sp, modifier = Modifier.padding(start = 4.dp, bottom = 2.dp))
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(110.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(p.placeholder.copy(alpha = 0.7f))
                .pointerInput(Unit) { detectTapGestures(onDoubleTap = { setPreset("time", 0) }) }
                .pointerInput(Unit) {
                    var cur = mutableListOf<Float>()
                    var last = Offset.Zero
                    fun paint(a: Offset, b: Offset) {
                        val w = size.width.toFloat(); val h = size.height.toFloat()
                        val ka = a.x / w * BS_TIME_RES; val kb = b.x / w * BS_TIME_RES
                        val lo = min(ka, kb).safeRound().coerceIn(0, BS_TIME_RES); val hi = max(ka, kb).safeRound().coerceIn(0, BS_TIME_RES)
                        for (k in lo..hi) {
                            val t = if (kb == ka) 1f else ((k - ka) / (kb - ka)).coerceIn(0f, 1f)
                            cur[k] = ((a.y + (b.y - a.y) * t) / h).coerceIn(0f, 1f)
                        }
                        if (hi >= BS_TIME_RES - 1) cur[BS_TIME_RES] = cur[BS_TIME_RES - 1]
                        drawnTime = cur.toList()
                        send(drawnTime, drawnVol)
                    }
                    detectDragGestures(
                        onDragStart = { o ->
                            // drawing starts from the curve as it was: a preset becomes Drawn
                            cur = shownTimeNow.toMutableList()
                            if (stateNow.value("time").safeRound() != BS_TIME_DRAWN) setPreset("time", BS_TIME_DRAWN)
                            last = o; paint(o, o)
                        },
                    ) { change, _ -> change.consume(); paint(last, change.position); last = change.position }
                }
        ) {
            val w = size.width; val h = size.height
            for (b in 1 until 4) drawLine(p.textDim.copy(alpha = 0.18f), Offset(w * b / 4f, 0f), Offset(w * b / 4f, h), 1f)
            drawLine(p.textDim.copy(alpha = 0.3f), Offset(0f, h / 2), Offset(w, h / 2), 1f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
            val path = Path()
            shownTime.forEachIndexed { k, v ->
                val x = k / BS_TIME_RES.toFloat() * w; val y = v.coerceIn(0f, 1f) * h
                if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, p.accent, style = Stroke(2.5.dp.toPx()))
            drawText(tm, "now", Offset(6f, 3f), TextStyle(color = p.textDim, fontSize = 9.sp))
            drawText(tm, "a cycle behind", Offset(6f, h - 15.dp.toPx()), TextStyle(color = p.textDim, fontSize = 9.sp))
        }
        Text("Volume", color = p.textDim, fontSize = 11.sp, modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp))
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(70.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(p.placeholder.copy(alpha = 0.7f))
                .pointerInput(Unit) { detectTapGestures(onDoubleTap = { setPreset("volume", 0) }) }
                .pointerInput(Unit) {
                    var cur = mutableListOf<Float>()
                    var last = Offset.Zero
                    fun paint(a: Offset, b: Offset) {
                        val w = size.width.toFloat(); val h = size.height.toFloat()
                        val ia = a.x / w * BS_VOL_RES - 0.5f; val ib = b.x / w * BS_VOL_RES - 0.5f
                        val lo = min(ia, ib).safeRound().coerceIn(0, BS_VOL_RES - 1); val hi = max(ia, ib).safeRound().coerceIn(0, BS_VOL_RES - 1)
                        for (i in lo..hi) {
                            val t = if (ib == ia) 1f else ((i - ia) / (ib - ia)).coerceIn(0f, 1f)
                            cur[i] = (1f - (a.y + (b.y - a.y) * t) / h).coerceIn(0f, 1f)
                        }
                        drawnVol = cur.toList()
                        send(drawnTime, drawnVol)
                    }
                    detectDragGestures(
                        onDragStart = { o ->
                            cur = shownVolNow.toMutableList()
                            if (stateNow.value("volume").safeRound() != BS_VOL_DRAWN) setPreset("volume", BS_VOL_DRAWN)
                            last = o; paint(o, o)
                        },
                    ) { change, _ -> change.consume(); paint(last, change.position); last = change.position }
                }
        ) {
            val w = size.width; val h = size.height
            val bw = w / BS_VOL_RES
            shownVol.forEachIndexed { i, v ->
                val bh = v.coerceIn(0f, 1f) * h
                drawRect(p.accent.copy(alpha = 0.75f), Offset(i * bw + 0.5f, h - bh), Size(max(1f, bw - 1f), bh))
            }
            for (b in 1 until 4) drawLine(p.textDim.copy(alpha = 0.25f), Offset(w * b / 4f, 0f), Offset(w * b / 4f, h), 1f)
        }
        Text("Draw on either curve (it becomes Drawn); tap one twice to clear it.", color = p.textDim, fontSize = 11.sp,
            modifier = Modifier.padding(top = 4.dp, start = 4.dp))
    }
}

// ---- Spline Folder: the fold, drawn with points ------------------------------------------------------------
private data class Knot(val x: Float, val y: Float, val yR: Float = y, val jump: Boolean = false) {
    val right get() = if (jump) yR else y
}

private const val SP_MAX_KNOTS = 32
private const val SP_RANGE = 1.25f   // the plot's y reach (points may go to 1.5 in the module)

private fun tidy(list: List<Knot>): List<Knot> {
    val k = list.sortedBy { it.x }.toMutableList()
    if (k.size < 2) return listOf(Knot(-1f, -1f), Knot(1f, 1f))
    k[0] = k[0].copy(x = -1f, jump = false, yR = k[0].y)
    k[k.size - 1] = k[k.size - 1].copy(x = 1f, jump = false, yR = k[k.size - 1].y)
    return k.map { it.copy(y = it.y.coerceIn(-1.5f, 1.5f), yR = if (it.jump) it.yR.coerceIn(-1.5f, 1.5f) else it.y.coerceIn(-1.5f, 1.5f)) }
}

private fun splineToString(k: List<Knot>): String =
    "spline1;" + k.joinToString(";") {
        String.format(Locale.US, "%.4f,%.4f", it.x, it.y) + if (it.jump) String.format(Locale.US, ",%.4f", it.yR) else ""
    }

private fun splineFromString(s: String): List<Knot>? {
    val parts = s.split(';')
    if (parts.size < 3 || parts[0] != "spline1") return null
    val k = parts.drop(1).mapNotNull { seg ->
        val f = seg.split(',').mapNotNull { it.trim().toFloatOrNull() }
        if (f.size < 2) null else Knot(f[0], f[1], if (f.size > 2) f[2] else f[1], f.size > 2)
    }
    return if (k.size < 2) null else tidy(k)
}

private val SHAPE_NAMES = listOf("Straight", "Sine Fold", "Twin Fold", "Soft Clip", "Rectify", "Steps", "Wrap Saw",
    "Broken Fold", "Random", "Random with Jumps", "Make Odd")

private fun shapeNamed(which: Int): List<Knot> {
    val c = mutableListOf<Knot>()
    fun add(x: Float, y: Float, jump: Boolean = false, yR: Float = y) { c += Knot(x, y, if (jump) yR else y, jump) }
    when (which) {
        1 -> { add(-1f, 0f); add(-0.5f, -1f); add(0f, 0f); add(0.5f, 1f); add(1f, 0f) }
        2 -> for (i in 0..8) add(-1f + 0.25f * i, if (i % 4 == 1) -1f else if (i % 4 == 3) 1f else 0f)
        3 -> { add(-1f, -1f); add(-0.55f, -0.9f); add(0f, 0f); add(0.55f, 0.9f); add(1f, 1f) }
        4 -> { add(-1f, 1f); add(0f, 0f); add(1f, 1f) }
        5 -> { add(-1f, -1f); add(-0.5f, -1f, true, -1f / 3f); add(0f, -1f / 3f, true, 1f / 3f); add(0.5f, 1f / 3f, true, 1f); add(1f, 1f) }
        6 -> { add(-1f, -1f); add(0f, 1f, true, -1f); add(1f, 1f) }
        7 -> { add(-1f, 0f); add(-0.6f, -1f); add(-0.2f, 0.8f, true, -0.8f); add(0.2f, 0.8f, true, -0.8f); add(0.6f, 1f); add(1f, 0f) }
        8, 9 -> {
            val n = 5 + Random.nextInt(5)
            for (i in 0 until n) {
                val x = if (i == 0) -1f else if (i == n - 1) 1f else -1f + 2f * (i + Random.nextFloat() * 0.6f - 0.3f) / (n - 1)
                val jump = which == 9 && i > 0 && i < n - 1 && Random.nextFloat() < 0.35f
                add(x, Random.nextFloat() * 2f - 1f, jump, Random.nextFloat() * 2f - 1f)
            }
        }
        else -> { add(-1f, -1f); add(1f, 1f) }
    }
    return tidy(c)
}

/** the right half mirrored onto the left: f(-x) = -f(x) */
private fun madeOdd(k: List<Knot>): List<Knot> {
    val right = k.filter { it.x > 0.0005f }
    val c = mutableListOf<Knot>()
    for (p in right.reversed()) c += Knot(-p.x, if (p.jump) -p.yR else -p.y, -p.y, p.jump)
    c += Knot(0f, 0f)
    c += right
    return tidy(c)
}

/** the curve at x (-1..1): Hermite segments with Catmull-Rom tangents eased toward the secant by tension */
private fun splineAt(k: List<Knot>, tension: Double, x0: Double): Double {
    val segs = k.size - 1
    if (segs <= 0) return x0
    val x = x0.coerceIn(-1.0, 1.0)
    val d = DoubleArray(segs) { j -> (k[j + 1].y - k[j].right) / max(1e-6, (k[j + 1].x - k[j].x).toDouble()) }
    var j = 0
    while (j + 1 < segs && x >= k[j + 1].x) j++
    val h = max(1e-6, (k[j + 1].x - k[j].x).toDouble())
    fun blend(a: Double, ha: Double, b: Double, hb: Double) = (a * hb + b * ha) / (ha + hb)
    val smoothStart = j > 0 && !k[j].jump
    val smoothEnd = j + 1 < segs && !k[j + 1].jump
    val hPrev = if (j > 0) max(1e-6, (k[j].x - k[j - 1].x).toDouble()) else 1.0
    val hNext = if (smoothEnd) max(1e-6, (k[j + 2].x - k[j + 1].x).toDouble()) else 1.0
    val cr0 = if (smoothStart) blend(d[j - 1], hPrev, d[j], h) else d[j]
    val cr1 = if (smoothEnd) blend(d[j], h, d[j + 1], hNext) else d[j]
    val m0 = d[j] + tension * (cr0 - d[j]); val m1 = d[j] + tension * (cr1 - d[j])
    val y0 = k[j].right.toDouble(); val y1 = k[j + 1].y.toDouble()
    val t = ((x - k[j].x) / h).coerceIn(0.0, 1.0); val t2 = t * t; val t3 = t2 * t
    return (2 * t3 - 3 * t2 + 1) * y0 + (t3 - 2 * t2 + t) * h * m0 + (-2 * t3 + 3 * t2) * y1 + (t3 - t2) * h * m1
}

@Composable
fun SplineEditor(fx: FxChain, slot: Int, s: SlotState) {
    val p = LocalPalette.current
    var knots by remember(slot) {
        mutableStateOf(splineFromString(runCatching { NativeEngine.customState(slot) }.getOrDefault("")) ?: shapeNamed(1))
    }
    val knotsNow by rememberUpdatedState(knots)
    val slotNow by rememberUpdatedState(slot)
    val tension = if (s.value("curve") > 0.5f) 0.0 else (s.value("tension") * 0.01).toDouble()

    fun commit(k: List<Knot>) { knots = k; fx.setCustom(slotNow, splineToString(k)) }
    fun toX(v: Float, w: Float) = (v + 1f) / 2f * w
    fun toY(v: Float, h: Float) = (1f - (v + SP_RANGE) / (2f * SP_RANGE)) * h
    fun fromX(px: Float, w: Float) = (px / w * 2f - 1f).coerceIn(-1f, 1f)
    fun fromY(py: Float, h: Float) = ((1f - py / h) * 2f * SP_RANGE - SP_RANGE).coerceIn(-SP_RANGE, SP_RANGE)
    // the handle nearest a touch: (knot, its right side?) or null
    fun nearest(o: Offset, w: Float, h: Float, reach: Float): Pair<Int, Boolean>? {
        var best: Pair<Int, Boolean>? = null; var bd = reach
        knotsNow.forEachIndexed { i, k ->
            val dl = (Offset(toX(k.x, w), toY(k.y, h)) - o).getDistance()
            if (dl < bd) { bd = dl; best = i to false }
            if (k.jump) {
                val dr = (Offset(toX(k.x, w), toY(k.yR, h)) - o).getDistance()
                if (dr < bd) { bd = dr; best = i to true }
            }
        }
        return best
    }

    Column {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(200.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(p.placeholder.copy(alpha = 0.7f))
                .pointerInput(Unit) {
                    val reach = 30.dp.toPx()
                    detectTapGestures(
                        onDoubleTap = { o ->
                            val w = size.width.toFloat(); val h = size.height.toFloat()
                            val hit = nearest(o, w, h, reach)
                            val k = knotsNow
                            if (hit != null) {
                                // a point (not an end) goes away
                                if (hit.first > 0 && hit.first < k.size - 1) commit(tidy(k.filterIndexed { i, _ -> i != hit.first }))
                            } else if (k.size < SP_MAX_KNOTS) {
                                val x = fromX(o.x, w)
                                if (k.none { abs(it.x - x) < 0.01f }) commit(tidy(k + Knot(x, fromY(o.y, h))))
                            }
                        },
                        onLongPress = { o ->
                            // hold a point: a jump there (two values at one x), or none again
                            val hit = nearest(o, size.width.toFloat(), size.height.toFloat(), reach) ?: return@detectTapGestures
                            val k = knotsNow
                            if (hit.first == 0 || hit.first == k.size - 1) return@detectTapGestures
                            val kn = k[hit.first]
                            val flipped = if (kn.jump) kn.copy(jump = false, yR = kn.y)
                                          else kn.copy(jump = true, yR = if (abs(kn.y) > 0.2f) -kn.y else 0.6f)
                            commit(k.toMutableList().also { it[hit.first] = flipped })
                        },
                    )
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val w = size.width.toFloat(); val h = size.height.toFloat()
                        val hit = nearest(down.position, w, h, 30.dp.toPx()) ?: return@awaitEachGesture
                        val start = knotsNow[hit.first]
                        val startPos = Offset(toX(start.x, w), toY(if (hit.second) start.yR else start.y, h))
                        var moved = false
                        while (true) {
                            val ev = awaitPointerEvent()
                            val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            val delta = c.position - down.position
                            if (!moved && delta.getDistance() < viewConfiguration.touchSlop) continue
                            moved = true
                            c.consume()
                            val at = startPos + delta
                            val k = knotsNow.toMutableList()
                            val i = hit.first
                            if (i >= k.size) break
                            val kn = k[i]
                            val y = fromY(at.y, h)
                            // the ends move only up and down; the others stay between their neighbours
                            val x = if (i == 0) -1f else if (i == k.size - 1) 1f
                                    else fromX(at.x, w).coerceIn(k[i - 1].x + 0.01f, k[i + 1].x - 0.01f)
                            k[i] = if (hit.second) kn.copy(x = x, yR = y) else kn.copy(x = x, y = y, yR = if (kn.jump) kn.yR else y)
                            commit(k)
                        }
                    }
                }
        ) {
            val w = size.width; val h = size.height
            val grid = p.textDim.copy(alpha = 0.2f)
            drawLine(grid, Offset(w / 2, 0f), Offset(w / 2, h), 1f)
            drawLine(grid, Offset(0f, toY(0f, h)), Offset(w, toY(0f, h)), 1f)
            for (v in listOf(-1f, 1f)) drawLine(grid, Offset(0f, toY(v, h)), Offset(w, toY(v, h)), 1f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
            // the straight line (nothing folded), for comparison
            drawLine(p.textDim.copy(alpha = 0.3f), Offset(0f, toY(-1f, h)), Offset(w, toY(1f, h)), 1f)
            val path = Path()
            val n = 240
            for (i in 0..n) {
                val x = -1.0 + 2.0 * i / n
                val y = splineAt(knots, tension, x).toFloat().coerceIn(-SP_RANGE * 1.2f, SP_RANGE * 1.2f)
                val px = toX(x.toFloat(), w); val py = toY(y, h)
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            drawPath(path, p.accent, style = Stroke(2.5.dp.toPx()))
            val r = 7.dp.toPx()
            knots.forEach { k ->
                val c = Offset(toX(k.x, w), toY(k.y, h))
                drawCircle(p.placeholder, r, c); drawCircle(p.accent, r, c, style = Stroke(2.dp.toPx()))
                if (k.jump) {
                    val c2 = Offset(c.x, toY(k.yR, h))
                    drawLine(p.accent.copy(alpha = 0.5f), c, c2, 1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f)))
                    drawCircle(p.accent, r * 0.8f, c2)
                }
            }
        }
        ChoiceBox("Shapes", SHAPE_NAMES, -1, { i -> commit(if (i == SHAPE_NAMES.size - 1) madeOdd(knots) else shapeNamed(i)) },
            modifier = Modifier.padding(top = 4.dp))
        Text("Drag a point; tap twice to add or remove one; hold a point for a jump (a filled dot: its other side).",
            color = p.textDim, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp, start = 4.dp))
    }
}
