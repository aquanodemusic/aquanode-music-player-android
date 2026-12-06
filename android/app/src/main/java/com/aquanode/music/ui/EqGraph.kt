package com.aquanode.music.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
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
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** the modules drawn as dots on a graph (as on their cards in Aquanode Modular) */
val EQ_GRAPH_TYPES = setOf("filter.graphic7", "filter.belleq")

private const val G_MIN_HZ = 20.0
private const val G_MAX_HZ = 20000.0
private const val G_RANGE_DB = 24.0

/** one dot: which knobs it moves, and how it filters */
private class EqDot(
    val freqId: String, val volId: String, val qId: String,
    val type: Int,          // Graphic 7's types: 0 Off, 1 Bell, 2 Low Shelf, 3 High Shelf, 4 LP, 5 HP, 6 BP, 7 Notch
    val role: Int,          // Graphic 7's Role: 0 EQ + Suppress, 1 EQ Only, 2 Suppress Only, 3 Excite Only
    val hz: Double, val q: Double, val db: Double,
)

private fun dotsOf(s: SlotState): List<EqDot> = when (s.module.typeId) {
    "filter.graphic7" -> (1..7).map { n ->
        EqDot("freq$n", "vol$n", "q$n", s.value("type$n").safeRound(), s.value("role$n").safeRound(),
            s.value("freq$n").toDouble(), s.value("q$n").toDouble(), s.value("vol$n").toDouble())
    }
    else -> (0 until 3).map { i ->
        EqDot("freq$i", "gain$i", "q$i", 1, 1, s.value("freq$i").toDouble(), s.value("q$i").toDouble(), s.value("gain$i").toDouble())
    }
}

/** RBJ biquad (b0 b1 b2 a1 a2), as Graphic 7 EQ and the 3-Bell EQ design them */
private fun design(type: Int, hz0: Double, q0: Double, volDb: Double, sr: Double, bellEq: Boolean): DoubleArray? {
    if (type <= 0) return null
    val hz = if (bellEq) hz0.coerceIn(20.0, sr * 0.45) else hz0.coerceIn(10.0, sr * 0.49)
    val w0 = 2.0 * PI * hz / sr
    val cs = cos(w0); val sn = sin(w0); val al = sn / (2.0 * max(0.05, q0))
    val a = 10.0.pow(volDb / 40.0); val lvl = 10.0.pow(volDb / 20.0)
    val b0: Double; val b1: Double; val b2: Double; val a0: Double; val a1: Double; val a2: Double
    when (type) {
        1 -> { b0 = 1 + al * a; b1 = -2 * cs; b2 = 1 - al * a; a0 = 1 + al / a; a1 = -2 * cs; a2 = 1 - al / a }
        2, 3 -> {
            val sA = 2.0 * sqrt(a) * al; val sg = if (type == 2) 1.0 else -1.0
            b0 = a * ((a + 1) - sg * (a - 1) * cs + sA); b1 = sg * 2 * a * ((a - 1) - sg * (a + 1) * cs); b2 = a * ((a + 1) - sg * (a - 1) * cs - sA)
            a0 = (a + 1) + sg * (a - 1) * cs + sA; a1 = -sg * 2 * ((a - 1) + sg * (a + 1) * cs); a2 = (a + 1) + sg * (a - 1) * cs - sA
        }
        4 -> { b0 = (1 - cs) / 2 * lvl; b1 = (1 - cs) * lvl; b2 = b0; a0 = 1 + al; a1 = -2 * cs; a2 = 1 - al }
        5 -> { b0 = (1 + cs) / 2 * lvl; b1 = -(1 + cs) * lvl; b2 = b0; a0 = 1 + al; a1 = -2 * cs; a2 = 1 - al }
        6 -> { b0 = al * lvl; b1 = 0.0; b2 = -al * lvl; a0 = 1 + al; a1 = -2 * cs; a2 = 1 - al }
        else -> { b0 = lvl; b1 = -2 * cs * lvl; b2 = lvl; a0 = 1 + al; a1 = -2 * cs; a2 = 1 - al }
    }
    return doubleArrayOf(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
}

/** the curve's level in dB at a frequency (the dots in a row; Graphic 7's Mix, Delta and Output on top) */
private fun responseDb(s: SlotState, coefs: List<DoubleArray>, hz: Double, sr: Double): Double {
    val w = 2.0 * PI * hz / sr
    val c1 = cos(w); val s1 = -sin(w); val c2 = cos(2 * w); val s2 = -sin(2 * w)   // z^-1, z^-2
    var re = 1.0; var im = 0.0
    for (c in coefs) {
        val nr = c[0] + c[1] * c1 + c[2] * c2; val ni = c[1] * s1 + c[2] * s2
        val dr = 1.0 + c[3] * c1 + c[4] * c2; val di = c[3] * s1 + c[4] * s2
        val dd = max(1e-18, dr * dr + di * di)
        val hr = (nr * dr + ni * di) / dd; val hi = (ni * dr - nr * di) / dd
        val r2 = re * hr - im * hi; im = re * hi + im * hr; re = r2
    }
    if (s.module.typeId == "filter.graphic7") {
        val mix = (s.value("mix") * 0.01).coerceIn(0.0, 1.0)
        val outG = 10.0.pow(s.value("output") / 20.0)
        var cr = (re - 1.0) * mix; val ci = im * mix
        if (s.value("delta") <= 0.5f) cr += 1.0
        re = cr * outG; im = ci * outG
    }
    return 20.0 * log10(max(1e-9, hypot(re, im)))
}

/**
 * Graphic 7 EQ and the 3-Bell EQ: a dot for every filter over the curve they make. Drag a dot sideways
 * for its frequency, up and down for its volume; touching a dot selects it (Graphic 7 then shows that
 * filter's knobs: type, Q, role ...).
 */
@Composable
fun EqGraph(fx: FxChain, slot: Int, s: SlotState) {
    val p = LocalPalette.current
    val tm = rememberTextMeasurer()
    val g7 = s.module.typeId == "filter.graphic7"
    val sr = remember { (runCatching { NativeEngine.outputRate() }.getOrNull()?.takeIf { it > 0 } ?: 48000.0) }
    val maxHz = min(G_MAX_HZ, sr * 0.49)
    var bellSelected by remember(slot, s.module.typeId) { mutableIntStateOf(-1) }
    val selected = if (g7) s.value("selected").safeRound() else bellSelected
    val dots = dotsOf(s)
    val dotsNow by rememberUpdatedState(dots)
    val stateNow by rememberUpdatedState(s)
    val slotNow by rememberUpdatedState(slot)

    fun xOf(hz: Double, w: Float) = (ln(hz.coerceIn(G_MIN_HZ, maxHz) / G_MIN_HZ) / ln(maxHz / G_MIN_HZ)).toFloat() * w
    fun hzOf(x: Float, w: Float) = G_MIN_HZ * (maxHz / G_MIN_HZ).pow((x / w).coerceIn(0f, 1f).toDouble())
    fun yOf(db: Double, h: Float) = ((1.0 - (db.coerceIn(-G_RANGE_DB, G_RANGE_DB) + G_RANGE_DB) / (2 * G_RANGE_DB)) * h).toFloat()
    fun dbOf(y: Float, h: Float) = ((1.0 - (y / h).coerceIn(0f, 1f)) * 2 * G_RANGE_DB - G_RANGE_DB)

    Column {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(190.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(p.placeholder.copy(alpha = 0.7f))
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val w = size.width.toFloat().coerceAtLeast(1f); val h = size.height.toFloat().coerceAtLeast(1f)
                        val ds = dotsNow
                        // the dot nearest the finger, if it is near enough (otherwise the list scrolls as usual)
                        var hit = -1; var best = 34.dp.toPx()
                        ds.forEachIndexed { i, d ->
                            val dist = (Offset(xOf(d.hz, w), yOf(d.db, h)) - down.position).getDistance()
                            if (dist < best) { best = dist; hit = i }
                        }
                        if (hit < 0) return@awaitEachGesture
                        down.consume()
                        val st = stateNow
                        val sl = slotNow
                        if (st.module.typeId == "filter.graphic7")
                            st.module.param("selected")?.let { fx.setParam(sl, it, hit.toFloat()) }
                        else bellSelected = hit
                        val d = ds[hit]
                        val start = Offset(xOf(d.hz, w), yOf(d.db, h))
                        val freqP = st.module.param(d.freqId) ?: return@awaitEachGesture
                        val volP = st.module.param(d.volId) ?: return@awaitEachGesture
                        while (true) {
                            val ev = awaitPointerEvent()
                            val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            c.consume()
                            val at = start + (c.position - down.position)
                            val hz = hzOf(at.x, w).toFloat().coerceIn(freqP.min, freqP.max)
                            // (a little catch at 0 dB, so a dot goes back to flat easily)
                            val db = dbOf(at.y, h).toFloat().let { if (kotlin.math.abs(it) < 0.4f) 0f else it }.coerceIn(volP.min, volP.max)
                            fx.setParams(sl, listOf(d.freqId to hz, d.volId to db))
                        }
                    }
                }
        ) {
            val w = size.width; val h = size.height
            // grid: 100 Hz / 1 kHz / 10 kHz, +-12 dB, and 0 dB a little brighter
            val grid = p.textDim.copy(alpha = 0.18f)
            for ((f, l) in listOf(50.0 to "50", 100.0 to "100", 200.0 to "", 500.0 to "500", 1000.0 to "1k",
                2000.0 to "", 5000.0 to "5k", 10000.0 to "10k")) {
                if (f >= maxHz) continue
                val x = xOf(f, w)
                drawLine(grid, Offset(x, 0f), Offset(x, h), 1f)
                if (l.isNotEmpty()) drawText(tm, l, Offset(x + 3f, h - 16.dp.toPx()), TextStyle(color = p.textDim.copy(alpha = 0.7f), fontSize = 9.sp))
            }
            for (db in listOf(-12.0, 12.0)) drawLine(grid, Offset(0f, yOf(db, h)), Offset(w, yOf(db, h)), 1f)
            drawLine(p.textDim.copy(alpha = 0.4f), Offset(0f, yOf(0.0, h)), Offset(w, yOf(0.0, h)), 1.5f)
            drawText(tm, "+12 dB", Offset(6f, yOf(12.0, h) + 2f), TextStyle(color = p.textDim, fontSize = 9.sp))
            drawText(tm, "-12 dB", Offset(6f, yOf(-12.0, h) + 2f), TextStyle(color = p.textDim, fontSize = 9.sp))

            // Graphic 7's Suppress Only / Excite Only dots: their regions shaded (orange: pulled down, green: pushed up)
            if (g7) dots.forEach { d ->
                if (d.role < 2) return@forEach
                val bw = 2.0 * asinh(1.0 / (2.0 * max(0.1, d.q))) / ln(2.0)
                val x0 = xOf(d.hz * 2.0.pow(-bw * 0.5), w); val x1 = xOf(d.hz * 2.0.pow(bw * 0.5), w)
                drawRect((if (d.role == 2) SUPPRESS_ORANGE else OUTSIDE_GREEN).copy(alpha = 0.14f),
                    Offset(x0, 0f), Size(max(2f, x1 - x0), h))
            }

            // the curve the dots make
            val coefs = dots.mapNotNull { d -> if (d.role > 1) null else design(d.type, d.hz, d.q, d.db, sr, !g7) }
            val path = Path(); val fill = Path()
            val n = 180
            for (k in 0..n) {
                val hz = G_MIN_HZ * (maxHz / G_MIN_HZ).pow(k / n.toDouble())
                val x = xOf(hz, w)
                val y = yOf(responseDb(s, coefs, hz, sr), h)
                if (k == 0) { path.moveTo(x, y); fill.moveTo(x, yOf(0.0, h)); fill.lineTo(x, y) } else { path.lineTo(x, y); fill.lineTo(x, y) }
            }
            fill.lineTo(w, yOf(0.0, h)); fill.close()
            drawPath(fill, p.accent.copy(alpha = 0.16f))
            drawPath(path, p.accent, style = Stroke(width = 2.5.dp.toPx()))

            // the dots, numbered; the selected one filled
            val r = 11.dp.toPx()
            dots.forEachIndexed { i, d ->
                val c = Offset(xOf(d.hz, w), yOf(d.db, h))
                val off = d.type <= 0
                val col = if (off) p.textDim.copy(alpha = 0.55f) else p.accent
                if (i == selected) drawCircle(col, r, c)
                else {
                    drawCircle(p.placeholder, r, c)
                    drawCircle(col, r, c, style = Stroke(2.dp.toPx()))
                }
                val label = tm.measure("${i + 1}", TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Bold))
                drawText(label, color = if (i == selected) p.placeholder else col,
                    topLeft = Offset(c.x - label.size.width / 2f, c.y - label.size.height / 2f))
            }
        }
        Text(
            if (g7) "Drag a dot: sideways for its frequency, up and down for its volume. Touch a dot for its knobs."
            else "Drag a dot: sideways for its frequency, up and down for its gain.",
            color = p.textDim, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp, start = 4.dp),
        )
    }
}

private val SUPPRESS_ORANGE = Color(0xFFFF9A3C)
