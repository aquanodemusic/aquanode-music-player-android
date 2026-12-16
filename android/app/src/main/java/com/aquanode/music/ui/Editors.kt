package com.aquanode.music.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aquanode.music.engine.NativeEngine
import com.aquanode.music.fx.FxChain
import com.aquanode.music.fx.SlotState
import kotlin.math.ln
import kotlin.math.max
import kotlinx.coroutines.isActive

private val NOTE_NAMES = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

private fun nyquist(): Double = (runCatching { NativeEngine.outputRate() }.getOrNull()?.takeIf { it > 0 } ?: 48000.0) / 2.0
private fun freqToX(f: Double, nyq: Double): Float = (ln(f / 20.0) / ln(nyq / 20.0)).toFloat().coerceIn(0f, 1f)

private fun DrawScope.freqGrid(p: AqPalette, tm: TextMeasurer, nyq: Double, labels: Boolean = true) {
    val grid = p.textDim.copy(alpha = 0.18f)
    for ((f, l) in listOf(50.0 to "50", 100.0 to "100", 200.0 to "", 500.0 to "500", 1000.0 to "1k",
        2000.0 to "", 5000.0 to "5k", 10000.0 to "10k", 20000.0 to "")) {
        if (f >= nyq) continue
        val x = freqToX(f, nyq) * size.width
        drawLine(grid, Offset(x, 0f), Offset(x, size.height), 1f)
        if (labels && l.isNotEmpty())
            drawText(tm, l, Offset(x + 3f, size.height - 16.dp.toPx()), TextStyle(color = p.textDim.copy(alpha = 0.7f), fontSize = 9.sp))
    }
}

// ---- the drawn curve of the spectral modules (64 points on a log-frequency axis) ---------------------
@Composable
fun CurveEditor(fx: FxChain, slot: Int, s: SlotState, flow: Int = -1) {
    val count = if (flow >= 0) 128 else 64
    val prefix = if (flow >= 0) "draw${flow}_" else "c"
    val lastPoint = (count - 1).toFloat()
    val p = LocalPalette.current
    val tm = rememberTextMeasurer()
    val m = s.module
    var points by remember(slot, m.typeId, flow) { mutableStateOf(List(count) { s.value("$prefix$it") }) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(s.values, flow) { if (!dragging) points = List(count) { s.value("$prefix$it") } }
    val slotNow by rememberUpdatedState(slot)
    val nyq = remember { nyquist() }

    val (top, mid, bottom) = when (m.typeId) {
        "plugin.spectralcompress" -> Triple("0 dB", "−45 dB", "−100 dB")
        "plugin.floweq" -> when (flow % 3) {
            0 -> Triple("20 kHz", "Flat uses the frequency knob", "20 Hz")
            1 -> Triple("+24 dB", "0 dB", "−24 dB")
            else -> Triple("Q × 4", "Q × 1", "Q × 0.25")
        }
        "plugin.spectralstereoize" -> Triple("twice as wide", "as it is", "mono")
        "fx.specfilter" -> Triple("+12 dB", "0 dB", "cut")
        "fx.specgate" -> Triple("gate more", "", "gate less")
        "fx.specenhance" -> Triple("target up", "", "target down")
        "fx.specdelay" -> Triple("longest delay", "", "no delay")
        else -> Triple("", "", "")
    }

    fun paint(a: Offset, b: Offset, w: Float, h: Float) {
        val list = points.toMutableList()
        val ia = (a.x / w * lastPoint).coerceIn(0f, lastPoint)
        val ib = (b.x / w * lastPoint).coerceIn(0f, lastPoint)
        val va = (1f - a.y / h).coerceIn(0f, 1f)
        val vb = (1f - b.y / h).coerceIn(0f, 1f)
        val lo = minOf(ia, ib).safeRound()
        val hi = maxOf(ia, ib).safeRound()
        for (i in lo..hi) {
            val t = if (hi == lo) 1f else ((i - ia) / (ib - ia)).coerceIn(0f, 1f)
            val v = if (ib == ia) vb else va + (vb - va) * t
            list[i] = v
            NativeEngine.setParam(slotNow, "$prefix$i", v)
        }
        points = list
    }

    fun commit() = fx.setParams(slotNow, points.mapIndexed { i, v -> "$prefix$i" to v })

    Column {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(170.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(p.placeholder.copy(alpha = 0.7f))
                .pointerInput(slot, m.typeId, flow) {
                    detectTapGestures(
                        onDoubleTap = {
                            points = List(count) { m.curveDefault }
                            commit()
                        },
                        onTap = { pos ->
                            paint(pos, pos, size.width.toFloat(), size.height.toFloat()); commit()
                        },
                    )
                }
                .pointerInput(slot, m.typeId, flow) {
                    var last = Offset.Zero
                    detectDragGestures(
                        onDragStart = { pos -> dragging = true; last = pos; paint(pos, pos, size.width.toFloat(), size.height.toFloat()) },
                        onDragEnd = { dragging = false; commit() },
                        onDragCancel = { dragging = false; commit() },
                    ) { change, _ ->
                        change.consume()
                        paint(last, change.position, size.width.toFloat(), size.height.toFloat())
                        last = change.position
                    }
                }
        ) {
            if (flow < 0) freqGrid(p, tm, nyq)
            else for (tick in 1..7) {
                val x = tick * size.width / 8f
                drawLine(p.textDim.copy(alpha = 0.18f), Offset(x, 0f), Offset(x, size.height))
            }
            // the default (unity for the filter) as a dashed line
            val dy = (1f - m.curveDefault) * size.height
            drawLine(p.textDim.copy(alpha = 0.45f), Offset(0f, dy), Offset(size.width, dy), 1.5f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
            if (mid.isNotEmpty()) drawText(tm, mid, Offset(6f, dy + 2f), TextStyle(color = p.textDim, fontSize = 9.sp))
            if (top.isNotEmpty()) drawText(tm, top, Offset(6f, 4f), TextStyle(color = p.textDim, fontSize = 9.sp))
            if (bottom.isNotEmpty()) drawText(tm, bottom, Offset(6f, size.height - 30.dp.toPx()), TextStyle(color = p.textDim, fontSize = 9.sp))

            val path = Path()
            val fill = Path()
            points.forEachIndexed { i, v ->
                val x = i / lastPoint * size.width
                val y = (1f - v) * size.height
                if (i == 0) { path.moveTo(x, y); fill.moveTo(x, size.height); fill.lineTo(x, y) } else { path.lineTo(x, y); fill.lineTo(x, y) }
            }
            fill.lineTo(size.width, size.height); fill.close()
            drawPath(fill, p.accent.copy(alpha = 0.16f))
            drawPath(path, p.accent, style = Stroke(width = 2.5.dp.toPx()))
        }
        Text("Draw with a finger. Tap twice to start over.", color = p.textDim, fontSize = 11.sp,
            modifier = Modifier.padding(top = 4.dp, start = 4.dp))
    }
}

// ---- 12 x 12 note matrices -----------------------------------------------------------------------
@Composable
private fun NoteMatrix(
    colLabels: List<String>,
    rowLabels: List<String>,
    selectedRow: (Int) -> Int,
    deleted: (Int) -> Boolean,
    onSet: (col: Int, row: Int) -> Unit,
    onToggleDelete: ((col: Int) -> Unit)?,
) {
    val p = LocalPalette.current
    val tm = rememberTextMeasurer()
    val set by rememberUpdatedState(onSet)
    val del by rememberUpdatedState(onToggleDelete)
    val labelW = 30.dp
    val labelH = 18.dp
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(250.dp)
            .pointerInput(Unit) {
                fun cell(o: Offset): Pair<Int, Int>? {
                    val lw = labelW.toPx(); val lh = labelH.toPx()
                    val cw = (size.width - lw) / 12f; val ch = (size.height - lh) / 12f
                    if (o.x < lw) return null
                    val col = ((o.x - lw) / cw).toInt().coerceIn(0, 11)
                    val row = 11 - (o.y / ch).toInt().coerceIn(0, 11)
                    return col to row
                }
                detectTapGestures(
                    onTap = { o -> cell(o)?.let { (c, r) -> set(c, r) } },
                    onDoubleTap = { o -> cell(o)?.let { (c, _) -> del?.invoke(c) } },
                )
            }
    ) {
        val lw = labelW.toPx(); val lh = labelH.toPx()
        val cw = (size.width - lw) / 12f; val ch = (size.height - lh) / 12f
        val style = TextStyle(color = p.textDim, fontSize = 9.sp)
        for (r in 0 until 12) {
            val y = (11 - r) * ch
            drawText(tm, rowLabels[r], Offset(2f, y + ch / 2f - 7.sp.toPx()), style)
        }
        for (c in 0 until 12) {
            val x = lw + c * cw
            val gone = deleted(c)
            drawText(tm, if (gone) "×" else colLabels[c], Offset(x + 2f, size.height - lh + 2f),
                style.copy(color = if (gone) p.accent else p.textDim))
            for (r in 0 until 12) {
                val y = (11 - r) * ch
                val on = selectedRow(c) == r
                val isBlack = colLabels[c].contains('#') || rowLabels[r].contains('#')
                drawRoundRect(
                    color = when {
                        gone -> p.textDim.copy(alpha = 0.06f)
                        on -> p.accent
                        r == c -> p.accentSoft
                        isBlack -> p.textDim.copy(alpha = 0.10f)
                        else -> p.textDim.copy(alpha = 0.16f)
                    },
                    topLeft = Offset(x + 1.5f, y + 1.5f),
                    size = Size(cw - 3f, ch - 3f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(4f, 4f),
                )
            }
        }
    }
}

@Composable
fun SpqMatrix(fx: FxChain, slot: Int, s: SlotState) {
    val p = LocalPalette.current
    Column {
        Text("Columns: the note heard · rows: where it goes", color = p.textDim, fontSize = 11.sp)
        NoteMatrix(
            colLabels = NOTE_NAMES, rowLabels = NOTE_NAMES,
            selectedRow = { s.value("map$it").safeRound() },
            deleted = { s.value("del$it") > 0.5f },
            onSet = { c, r -> s.module.param("map$c")?.let { fx.setParam(slot, it, r.toFloat()) } },
            onToggleDelete = { c -> s.module.param("del$c")?.let { fx.setParam(slot, it, if (s.value("del$c") > 0.5f) 0f else 1f) } },
        )
        Text("Tap a cell to send that note there. Tap a column twice to delete its pitch class (again to bring it back).",
            color = p.textDim, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
fun SineMatrix(fx: FxChain, slot: Int, s: SlotState) {
    val p = LocalPalette.current
    val root = s.value("root").safeRound().coerceIn(0, 11)
    val labels = List(12) { NOTE_NAMES[(root + it) % 12] }
    Column {
        Text("Columns: the note heard (from Root) · rows: where it goes", color = p.textDim, fontSize = 11.sp)
        NoteMatrix(
            colLabels = labels, rowLabels = labels,
            selectedRow = { s.value("matrix$it").safeRound() },
            deleted = { false },
            onSet = { c, r -> s.module.param("matrix$c")?.let { fx.setParam(slot, it, r.toFloat()) } },
            onToggleDelete = null,
        )
    }
}

// ---- the viewer modules ---------------------------------------------------------------------------
@Composable
fun Viewer(fx: FxChain, slot: Int, kind: String, active: Boolean) {
    when (kind) {
        "waveform" -> WaveformView(slot, active)
        "periodogram" -> PeriodogramView(slot, active)
        else -> SpectrogramView(fx, slot, active)
    }
}

@Composable
private fun WaveformView(slot: Int, active: Boolean) {
    val p = LocalPalette.current
    val windows = listOf("20 ms" to 0.02, "50 ms" to 0.05, "200 ms" to 0.2, "600 ms" to 0.6)
    var w by remember { mutableIntStateOf(1) }
    var tick by remember { mutableIntStateOf(0) }
    val buf = remember { FloatArray(32768) }
    var n by remember { mutableIntStateOf(0) }
    LaunchedEffect(active, w) {
        while (isActive && active) {
            withFrameNanos { }
            val want = (windows[w].second * NativeEngine.outputRate()).toInt().coerceIn(64, buf.size)
            val arr = FloatArray(want)
            n = NativeEngine.viewerData(slot, 0, arr)
            System.arraycopy(arr, 0, buf, 0, n)
            tick++
        }
    }
    Column {
        Canvas(Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(14.dp)).background(p.placeholder.copy(alpha = 0.7f))) {
            tick
            val mid = size.height / 2f
            drawLine(p.textDim.copy(alpha = 0.25f), Offset(0f, mid), Offset(size.width, mid), 1f)
            for (k in listOf(0.5f, -0.5f)) drawLine(p.textDim.copy(alpha = 0.12f), Offset(0f, mid - k * mid), Offset(size.width, mid - k * mid), 1f)
            if (n < 2) return@Canvas
            val cols = size.width.toInt().coerceAtLeast(1)
            if (n <= cols * 2) {
                val path = Path()
                for (i in 0 until n) {
                    val x = i.toFloat() / (n - 1) * size.width
                    val y = mid - buf[i].coerceIn(-1f, 1f) * mid * 0.95f
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, p.accent, style = Stroke(1.8.dp.toPx()))
            } else {
                // min / max per pixel column
                for (cx in 0 until cols) {
                    val a = (cx.toLong() * n / cols).toInt()
                    val b = ((cx + 1).toLong() * n / cols).toInt().coerceAtMost(n)
                    var lo = 1f; var hi = -1f
                    for (i in a until b) { val v = buf[i]; if (v < lo) lo = v; if (v > hi) hi = v }
                    drawLine(p.accent, Offset(cx.toFloat(), mid - hi.coerceIn(-1f, 1f) * mid * 0.95f),
                        Offset(cx.toFloat(), mid - lo.coerceIn(-1f, 1f) * mid * 0.95f + 1f), 1.2f)
                }
            }
        }
        Row(Modifier.padding(top = 6.dp)) {
            Segmented(windows.map { it.first }, w, { w = it })
        }
    }
}

/** a viewer's own settings, kept per slot between launches */
internal class ViewerPrefs(context: android.content.Context, val slot: Int) {
    private val prefs = context.getSharedPreferences("viewers", android.content.Context.MODE_PRIVATE)
    fun bool(key: String, def: Boolean) = prefs.getBoolean("$slot.$key", def)
    fun float(key: String, def: Float) = prefs.getFloat("$slot.$key", def)
    fun int(key: String, def: Int) = prefs.getInt("$slot.$key", def)
    fun put(key: String, v: Any) = prefs.edit().apply {
        when (v) { is Boolean -> putBoolean("$slot.$key", v); is Float -> putFloat("$slot.$key", v); is Int -> putInt("$slot.$key", v) }
    }.apply()
}

@Composable
internal fun rememberViewerPrefs(slot: Int): ViewerPrefs {
    val context = androidx.compose.ui.platform.LocalContext.current
    return remember(slot) { ViewerPrefs(context, slot) }
}

/** a curve through the points that runs round (quadratic pieces through the midpoints) */
private fun smoothPath(xs: FloatArray, ys: FloatArray, n: Int, path: Path) {
    path.moveTo(xs[0], ys[0])
    for (i in 1 until n - 1) {
        val mx = (xs[i] + xs[i + 1]) / 2f
        val my = (ys[i] + ys[i + 1]) / 2f
        path.quadraticTo(xs[i], ys[i], mx, my)
    }
    path.lineTo(xs[n - 1], ys[n - 1])
}

/** Spectrum or Piano (the 88 keys), for the Periodogram and the Spectrogram */
@Composable
private fun ViewModeSwitch(piano: Boolean, onPiano: (Boolean) -> Unit) =
    Segmented(listOf("Spectrum", "Piano"), if (piano) 1 else 0, { onPiano(it == 1) })

@Composable
private fun PeriodogramView(slot: Int, active: Boolean) {
    val prefs = rememberViewerPrefs(slot)
    var piano by remember { mutableStateOf(prefs.bool("piano", false)) }
    val switch: @Composable () -> Unit = { ViewModeSwitch(piano) { piano = it; prefs.put("piano", it) } }
    if (piano) PianoPeriodogram(slot, active, prefs, switch) else ClassicPeriodogram(slot, active, prefs, switch)
}

@Composable
private fun SpectrogramView(fx: FxChain, slot: Int, active: Boolean) {
    val prefs = rememberViewerPrefs(slot)
    var piano by remember { mutableStateOf(prefs.bool("piano", false)) }
    val switch: @Composable () -> Unit = {
        ViewModeSwitch(piano) {
            piano = it; prefs.put("piano", it)
            if (!it && fx.lookaheadSlot == slot) fx.setLookahead(false)   // (notes ahead belong to the piano view)
        }
    }
    if (piano) PianoSpectrogram(fx, slot, active, prefs, switch) else ClassicSpectrogram(slot, active, prefs, switch)
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ClassicPeriodogram(slot: Int, active: Boolean, prefs: ViewerPrefs, modeSwitch: @Composable () -> Unit) {
    val p = LocalPalette.current
    val tm = rememberTextMeasurer()
    var reassign by remember { mutableStateOf(prefs.bool("reassign", false)) }
    var smooth by remember { mutableStateOf(prefs.bool("smooth", false)) }
    var smoothing by remember { mutableStateOf(prefs.float("smoothing", 0f).coerceIn(0f, 1f)) }
    val points = 256
    val shown = remember { FloatArray(points) { -120f } }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(active, reassign, smooth, smoothing) {
        val fresh = FloatArray(points)
        val pow = FloatArray(points)
        val sm = FloatArray(points)
        shown.fill(-120f)
        val flags = (if (reassign) 1 else 0) or (if (smooth) 2 else 0)
        var last = 0L
        while (isActive && active) {
            val t = withFrameNanos { it }
            val dt = if (last == 0L) 1f / 60f else ((t - last) / 1e9f).coerceIn(0.001f, 0.2f)
            last = t
            if (NativeEngine.viewerSpectrum(slot, 1, fresh, points, 20.0, 0.0, 13, flags, 1) == points) {
                // Smoothing: the curve follows what is heard over that long; what was falls back at 72 dB a second
                smoothDb(fresh, pow, sm, points, smoothing, dt)
                for (i in 0 until points) shown[i] = max(sm[i], shown[i] - 72f * dt)
            }
            tick++
        }
    }
    val nyq = remember { nyquist() }
    val xs = remember { FloatArray(points) }
    val ys = remember { FloatArray(points) }
    Column {
        Canvas(Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(14.dp)).background(p.placeholder.copy(alpha = 0.7f))) {
            tick
            freqGrid(p, tm, nyq)
            val lo = -96f; val hi = 0f
            for (db in listOf(-24f, -48f, -72f)) {
                val y = (1f - (db - lo) / (hi - lo)) * size.height
                drawLine(p.textDim.copy(alpha = 0.12f), Offset(0f, y), Offset(size.width, y), 1f)
                drawText(tm, "${db.toInt()} dB", Offset(size.width - 44.dp.toPx(), y + 2f), TextStyle(color = p.textDim.copy(alpha = 0.6f), fontSize = 9.sp))
            }
            // the points are evenly spaced from 20 Hz to Nyquist on a log axis, as the grid
            for (i in 0 until points) {
                xs[i] = (i + 0.5f) / points * size.width
                ys[i] = (1f - ((shown[i] - lo) / (hi - lo)).coerceIn(0f, 1f)) * size.height
            }
            val path = Path()
            if (smooth) smoothPath(xs, ys, points, path)
            else for (i in 0 until points) if (i == 0) path.moveTo(xs[i], ys[i]) else path.lineTo(xs[i], ys[i])
            val fill = Path().apply {
                addPath(path)
                lineTo(size.width, size.height); lineTo(0f, size.height); close()
            }
            drawPath(fill, p.accent.copy(alpha = 0.18f))
            drawPath(path, p.accent, style = Stroke(if (reassign && !smooth) 1.4.dp.toPx() else 1.8.dp.toPx()))
        }
        androidx.compose.foundation.layout.FlowRow(
            Modifier.padding(top = 6.dp),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
        ) {
            modeSwitch()
            Segmented(listOf("Plain", "Reassigned"), if (reassign) 1 else 0, { reassign = it == 1; prefs.put("reassign", reassign) })
            Segmented(listOf("Lines", "Smooth"), if (smooth) 1 else 0, { smooth = it == 1; prefs.put("smooth", smooth) })
        }
        SmoothingKnob(smoothing) { smoothing = it; prefs.put("smoothing", it) }
    }
}

internal val SPECTRO_QUALITY = listOf("Fast" to 10, "Balanced" to 11, "Detailed" to 12, "Finest" to 13)

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ClassicSpectrogram(slot: Int, active: Boolean, prefs: ViewerPrefs, modeSwitch: @Composable () -> Unit) {
    val p = LocalPalette.current
    val tm = rememberTextMeasurer()
    val w = 320; val h = 256
    val bmp = remember { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) }
    val px = remember { IntArray(w * h) }
    val nyq = remember { nyquist() }
    var reassign by remember { mutableStateOf(prefs.bool("reassign", true)) }
    var loHz by remember { mutableStateOf(prefs.float("lo", 20f).coerceIn(20f, 2000f)) }
    var hiHz by remember { mutableStateOf(prefs.float("hi", nyq.toFloat()).coerceIn(500f, nyq.toFloat())) }
    var speed by remember { mutableStateOf(prefs.float("speed", 1f).coerceIn(0.25f, 4f)) }
    var quality by remember { mutableIntStateOf(prefs.int("quality", 2).coerceIn(0, SPECTRO_QUALITY.size - 1)) }
    val top = maxOf(hiHz, loHz * 2f).coerceAtMost(nyq.toFloat())
    val ramp = remember(p.spectro) {
        val stops = p.spectro
        IntArray(256) { i ->
            val t = i / 255f * (stops.size - 1)
            val k = t.toInt().coerceAtMost(stops.size - 2)
            lerp(stops[k], stops[k + 1], t - k).toArgb()
        }
    }
    // a new range or resolution starts a clean picture
    LaunchedEffect(ramp, loHz, top, quality) { px.fill(ramp[0]); bmp.setPixels(px, 0, w, 0, 0, w, h) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(active, ramp, reassign, loHz, top, quality, speed) {
        val maxCols = 8
        val cols = FloatArray(h * maxCols)
        var due = 0f
        var last = 0L
        while (isActive && active) {
            val t = withFrameNanos { it }
            val dt = if (last == 0L) 1f / 60f else ((t - last) / 1e9f).coerceIn(0.001f, 0.2f)
            last = t
            // Speed: 60 columns a second at 1x - by the clock, not by the screen's frames (a phone draws at
            // 120 Hz while touched and slower when left alone, which made the picture slow down)
            due += speed * 60f * dt
            val k = due.toInt().coerceAtMost(maxCols)
            if (k >= 1) {
                due -= k
                if (due > maxCols) due = 0f
                val got = NativeEngine.viewerSpectrum(slot, 2, cols, h, loHz.toDouble(), top.toDouble(),
                    SPECTRO_QUALITY[quality].second, if (reassign) 1 else 0, k)
                val n = got / h
                if (n > 0) {
                    for (y in 0 until h) System.arraycopy(px, y * w + n, px, y * w, w - n)
                    for (c in 0 until n) for (i in 0 until h) {
                        val v = ((cols[c * h + i] + 96f) / 84f).coerceIn(0f, 1f)
                        px[(h - 1 - i) * w + (w - n + c)] = ramp[(v * 255f).toInt()]
                    }
                    bmp.setPixels(px, 0, w, 0, 0, w, h)
                }
            }
            tick++
        }
    }
    fun logNorm(v: Float, mn: Float, mx: Float) = (ln(v.coerceIn(mn, mx) / mn) / ln(mx / mn)).toFloat()
    fun logVal(n: Float, mn: Float, mx: Float) = mn * Math.pow((mx / mn).toDouble(), n.toDouble()).toFloat()
    fun hz(f: Float) = if (f >= 1000f) "%.1f kHz".format(f / 1000f) else "${f.safeRound()} Hz"
    Column {
        Canvas(Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(14.dp)).background(Color(ramp[0]))) {
            tick
            drawImage(
                bmp.asImageBitmap(), srcOffset = IntOffset.Zero, srcSize = IntSize(w, h),
                dstOffset = IntOffset.Zero, dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                filterQuality = FilterQuality.Low,
            )
            // frequency marks along the left (the rows run Low .. High, log)
            for ((f, l) in listOf(50.0 to "50", 100.0 to "100", 200.0 to "200", 500.0 to "500", 1000.0 to "1k",
                                  2000.0 to "2k", 5000.0 to "5k", 10000.0 to "10k", 20000.0 to "20k")) {
                if (f <= loHz * 1.05 || f >= top * 0.95) continue
                val y = (1f - (ln(f / loHz) / ln(top.toDouble() / loHz)).toFloat()) * size.height
                drawLine(p.textDim.copy(alpha = 0.35f), Offset(0f, y), Offset(10.dp.toPx(), y), 1.5f)
                drawText(tm, l, Offset(12.dp.toPx(), y - 7.sp.toPx()), TextStyle(color = p.textDim, fontSize = 9.sp))
            }
        }
        androidx.compose.foundation.layout.FlowRow(
            Modifier.padding(top = 6.dp),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
        ) {
            modeSwitch()
            Segmented(listOf("Reassigned", "Plain"), if (reassign) 0 else 1, { reassign = it == 0; prefs.put("reassign", reassign) })
            Segmented(SPECTRO_QUALITY.map { it.first }, quality, { quality = it; prefs.put("quality", it) })
        }
        Text("Fast follows quick events, Finest separates close notes", color = p.textDim, fontSize = 11.sp,
            modifier = Modifier.padding(top = 4.dp, start = 4.dp))
        androidx.compose.foundation.layout.FlowRow(Modifier.padding(top = 6.dp)) {
            Knob("Low", logNorm(loHz, 20f, 2000f), hz(loHz),
                { loHz = logVal(it, 20f, 2000f); prefs.put("lo", loHz) }, { loHz = 20f; prefs.put("lo", 20f) })
            Knob("High", logNorm(top, 500f, nyq.toFloat()), hz(top),
                { hiHz = logVal(it, 500f, nyq.toFloat()); prefs.put("hi", hiHz) }, { hiHz = nyq.toFloat(); prefs.put("hi", hiHz) })
            Knob("Speed", logNorm(speed, 0.25f, 4f), "%.2fx".format(speed),
                { speed = logVal(it, 0.25f, 4f).let { v -> if (kotlin.math.abs(v - 1f) < 0.06f) 1f else v }; prefs.put("speed", speed) },
                { speed = 1f; prefs.put("speed", 1f) }, origin = 0.5f)
        }
    }
}

@Composable
fun HSpace(w: Int) = Spacer(Modifier.width(w.dp))
