package com.aquanode.music.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aquanode.music.engine.NativeEngine
import com.aquanode.music.fx.FxChain
import com.aquanode.music.fx.SlotState
import kotlin.math.hypot
import kotlin.math.ln
import kotlinx.coroutines.isActive

/** one drawn shape: its corners, u across and v up, both 0..1 */
private typealias XYShape = List<Offset>

/** the XY Filter's state as the module keeps it: "XY1|shapes of L x R|shapes of Spread x Frequency" */
private fun parseXY(state: String): List<List<XYShape>> {
    val parts = state.split("|")
    if (parts.firstOrNull() != "XY1") return listOf(emptyList(), emptyList())
    return (1..2).map { k ->
        parts.getOrNull(k).orEmpty().split(";").mapNotNull { sh ->
            val pts = sh.trim().split(" ").mapNotNull { pt ->
                val uv = pt.split(",")
                val u = uv.getOrNull(0)?.toFloatOrNull()
                val v = uv.getOrNull(1)?.toFloatOrNull()
                if (u == null || v == null || !u.isFinite() || !v.isFinite()) null else Offset(u.coerceIn(0f, 1f), v.coerceIn(0f, 1f))
            }
            if (pts.size >= 3) pts else null
        }
    }
}

private fun xyState(shapes: List<List<XYShape>>): String =
    "XY1|" + shapes.joinToString("|") { list ->
        list.joinToString(";") { sh -> sh.joinToString(" ") { "%.4f,%.4f".format(java.util.Locale.ROOT, it.x, it.y) } }
    }

/** a lasso as drawn, made light: no two corners closer than 1 % of the view, at most 150 of them */
private fun tidyLasso(raw: List<Offset>): XYShape? {
    if (raw.size < 3) return null
    val out = mutableListOf(raw.first())
    for (pt in raw.drop(1)) if (hypot(pt.x - out.last().x, pt.y - out.last().y) >= 0.01f) out += pt
    if (out.size < 3) return null
    // (too small to hold anything: a tap that slid a little)
    val w = out.maxOf { it.x } - out.minOf { it.x }
    val h = out.maxOf { it.y } - out.minOf { it.y }
    if (w < 0.015f && h < 0.015f) return null
    return if (out.size <= 150) out else List(150) { out[it * out.size / 150] }
}

/**
 * The XY Filter: the stereo picture of what comes in, every frequency a dot (bright where it lies in the
 * region now, so heard), and the shapes drawn on it - only what lies in them is heard. Draw a lasso with a
 * finger; each shape adds to the region. Undo takes the last one back, Clear (or a double tap) all of this
 * picture's. In L x R every frequency has two dots, one each side of the middle (its figure is symmetric):
 * with Mirror on each shape works mirrored too (its mirror drawn dashed); off, each frequency is the one dot
 * on the upper side of the out-of-phase diagonal, heard only where that one lies.
 */
@Composable
fun XYViewerEditor(fx: FxChain, slot: Int, s: SlotState, active: Boolean) {
    val p = LocalPalette.current
    val tm = rememberTextMeasurer()
    val m = s.module
    val mode = s.value("mode").safeRound().coerceIn(0, 1)
    val invert = s.value("invert") > 0.5f
    val mirror = mode == 0 && s.value("mirror") > 0.5f
    var shapes by remember(slot, m.typeId) {
        mutableStateOf(parseXY(runCatching { NativeEngine.customState(slot) }.getOrDefault("")))
    }
    var drawing by remember { mutableStateOf<List<Offset>>(emptyList()) }
    val modeNow by rememberUpdatedState(mode)
    val slotNow by rememberUpdatedState(slot)
    val buf = remember { FloatArray(3 + 2049 * 4) }
    var n by remember { mutableIntStateOf(0) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(active, slot) {
        while (isActive && active) {
            withFrameNanos { }
            n = runCatching { NativeEngine.xyData(slot, buf) }.getOrDefault(0)
            tick++
        }
    }
    fun commit(new: List<List<XYShape>>) {
        shapes = new
        fx.setCustom(slotNow, xyState(new))
    }
    fun change(f: (List<XYShape>) -> List<XYShape>) =
        commit(shapes.mapIndexed { k, list -> if (k == modeNow) f(list) else list })

    // (drawing: the native canvas's points and paths, reused frame to frame)
    val dotPaint = remember {
        android.graphics.Paint().apply { isAntiAlias = true; strokeCap = android.graphics.Paint.Cap.ROUND; style = android.graphics.Paint.Style.STROKE }
    }
    val buckets = remember { Array(8) { FloatArray(2 * 2 * 2049) } }
    // the dots' colour: the accent made vivid (fully saturated, full brightness)
    val vivid = remember(p.accent) {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(p.accent.toArgb(), hsv)
        hsv[1] = (hsv[1] * 1.3f + 0.2f).coerceAtMost(1f)
        hsv[2] = 1f
        androidx.compose.ui.graphics.Color(android.graphics.Color.HSVToColor(hsv))
    }
    val counts = remember { IntArray(8) }

    Column {
        Segmented(listOf("L × R", "Spread × Frequency"), mode, { v -> m.param("mode")?.let { fx.setParam(slot, it, v.toFloat()) } })
        VSpace(8)
        Canvas(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(p.placeholder.copy(alpha = 0.7f))
                .pointerInput(slot) {
                    detectTapGestures(onDoubleTap = { change { emptyList() } })
                }
                .pointerInput(slot) {
                    fun uv(o: Offset) = Offset((o.x / size.width).coerceIn(0f, 1f), (1f - o.y / size.height).coerceIn(0f, 1f))
                    detectDragGestures(
                        onDragStart = { pos -> drawing = listOf(uv(pos)) },
                        onDragEnd = {
                            val sh = tidyLasso(drawing)
                            drawing = emptyList()
                            if (sh != null) change { (it + listOf(sh)).takeLast(16) }
                        },
                        onDragCancel = { drawing = emptyList() },
                    ) { c, _ ->
                        c.consume()
                        drawing = drawing + uv(c.position)
                    }
                }
        ) {
            tick
            val w = size.width
            val h = size.height
            fun x(u: Float) = u * w
            fun y(v: Float) = (1f - v) * h
            val grid = p.textDim.copy(alpha = 0.18f)
            val label = TextStyle(color = p.textDim.copy(alpha = 0.75f), fontSize = 9.sp)
            if (mode == 0) {
                // the scope: left across, right up; rings at -20 and -40 dB, the edge 0 dB, -60 in the middle
                val c = Offset(w / 2f, h / 2f)
                for (rho in listOf(1f / 3f, 2f / 3f, 1f)) drawCircle(grid, rho * w / 2f, c, style = Stroke(1f))
                drawLine(grid, Offset(0f, h / 2f), Offset(w, h / 2f), 1f)
                drawLine(grid, Offset(w / 2f, 0f), Offset(w / 2f, h), 1f)
                val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                drawLine(grid, Offset(0f, h), Offset(w, 0f), 1f, pathEffect = dash)
                drawLine(grid, Offset(0f, 0f), Offset(w, h), 1f, pathEffect = dash)
                drawText(tm, "L", Offset(w - 14.dp.toPx(), h / 2f + 2f), label)
                drawText(tm, "R", Offset(w / 2f + 4f, 2f), label)
                drawText(tm, "mono", Offset(w * 0.86f - 20.dp.toPx(), h * 0.14f), label)
                drawText(tm, "out of phase", Offset(w * 0.84f - 50.dp.toPx(), h * 0.86f - 4.dp.toPx()), label)
            } else {
                // across: left .. right; up: the frequency
                for (u in listOf(0.25f, 0.5f, 0.75f)) drawLine(if (u == 0.5f) grid.copy(alpha = 0.3f) else grid, Offset(x(u), 0f), Offset(x(u), h), 1f)
                val nyq = (runCatching { NativeEngine.outputRate() }.getOrNull()?.takeIf { it > 0 } ?: 48000.0) / 2.0
                for ((f, l) in listOf(50.0 to "50", 100.0 to "100", 200.0 to "", 500.0 to "500", 1000.0 to "1k", 2000.0 to "",
                    5000.0 to "5k", 10000.0 to "10k")) {
                    if (f >= nyq) continue
                    val yy = y((ln(f / 20.0) / ln(nyq / 20.0)).toFloat())
                    drawLine(grid, Offset(0f, yy), Offset(w, yy), 1f)
                    if (l.isNotEmpty()) drawText(tm, l, Offset(3f, yy - 13.dp.toPx()), label)
                }
                drawText(tm, "L", Offset(4f, h - 14.dp.toPx()), label)
                drawText(tm, "C", Offset(w / 2f + 3f, h - 14.dp.toPx()), label)
                drawText(tm, "R", Offset(w - 12.dp.toPx(), h - 14.dp.toPx()), label)
            }

            // the region: shaded inside (or outside, inverted); in L x R each shape's mirror through the
            // middle as well (dashed), since every frequency lies on both sides
            val list = shapes.getOrElse(mode) { emptyList() }
            val mirrored = mirror
            if (list.isNotEmpty()) {
                val drawn = Path()
                val mirror = Path()
                for (sh in list) {
                    sh.forEachIndexed { i, pt -> if (i == 0) drawn.moveTo(x(pt.x), y(pt.y)) else drawn.lineTo(x(pt.x), y(pt.y)) }
                    drawn.close()
                    if (mirrored) {
                        sh.forEachIndexed { i, pt -> if (i == 0) mirror.moveTo(x(1f - pt.x), y(1f - pt.y)) else mirror.lineTo(x(1f - pt.x), y(1f - pt.y)) }
                        mirror.close()
                    }
                }
                val region = if (mirrored) Path().apply { op(drawn, mirror, androidx.compose.ui.graphics.PathOperation.Union) } else drawn
                if (invert) {
                    val all = Path().apply { addRect(androidx.compose.ui.geometry.Rect(0f, 0f, w, h)) }
                    val outside = Path().apply { op(all, region, androidx.compose.ui.graphics.PathOperation.Difference) }
                    drawPath(outside, p.accent.copy(alpha = 0.10f))
                } else drawPath(region, p.accent.copy(alpha = 0.12f))
                drawPath(drawn, p.accent.copy(alpha = 0.6f), style = Stroke(1.5.dp.toPx()))
                if (mirrored) drawPath(mirror, p.accent.copy(alpha = 0.45f),
                    style = Stroke(1.2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))))
            }

            // what comes in: every frequency a dot, bright where it lies in the region now (heard), as bright
            // as it is loud
            if (n >= 3 && buf[0].safeRound() == mode) {
                val bins = buf[1].toInt().coerceIn(0, 2049)
                counts.fill(0)
                for (k in 1 until bins) {
                    val o = 3 + k * 4
                    val db = buf[o + 2]
                    if (db < -75f) continue
                    val level = ((db + 75f) / 60f).coerceIn(0f, 0.999f)
                    val heard = buf[o + 3] >= 0.5f
                    val b = (if (heard) 4 else 0) + (level * 4).toInt()
                    val arr = buckets[b]
                    var c = counts[b]
                    arr[c++] = x(buf[o]); arr[c++] = y(buf[o + 1])
                    if (mirror) { arr[c++] = x(1f - buf[o]); arr[c++] = y(1f - buf[o + 1]) }   // (both tips)
                    counts[b] = c
                }
                // one vivid colour: the heard dots bold, the others the same colour, faint; the louder, the
                // more opaque - no other difference between them
                drawIntoCanvas { cv ->
                    for (b in 0 until 8) {
                        if (counts[b] == 0) continue
                        val heard = b >= 4
                        val level = ((b % 4) + 1) / 4f
                        dotPaint.color = if (heard) vivid.copy(alpha = 0.75f + 0.25f * level).toArgb()
                                         else vivid.copy(alpha = 0.14f + 0.22f * level).toArgb()
                        dotPaint.strokeWidth = 2.8f * density
                        cv.nativeCanvas.drawPoints(buckets[b], 0, counts[b], dotPaint)
                    }
                }
            }

            // the lasso being drawn
            if (drawing.size > 1) {
                val path = Path()
                drawing.forEachIndexed { i, pt -> if (i == 0) path.moveTo(x(pt.x), y(pt.y)) else path.lineTo(x(pt.x), y(pt.y)) }
                drawPath(path, p.accent, style = Stroke(2.dp.toPx()))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            val here = shapes.getOrElse(mode) { emptyList() }
            PillButton("Undo", { if (here.isNotEmpty()) change { it.dropLast(1) } })
            PillButton("Clear", { if (here.isNotEmpty()) change { emptyList() } })
            if (mode == 0) PillButton("Mirror", { m.param("mirror")?.let { fx.setParam(slot, it, if (mirror) 0f else 1f) } }, active = mirror)
        }
        Text(
            if (mode == 0) "Circle to only hear this region. Polar Coordinates for Stereo Width per Channel."
            else "Circle to only hear this region: Pan on x-, Frequency on y-Axis",
            color = p.textDim, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp, start = 4.dp),
        )
    }
}
