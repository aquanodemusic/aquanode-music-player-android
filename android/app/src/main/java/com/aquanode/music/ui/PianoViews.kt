package com.aquanode.music.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aquanode.music.engine.NativeEngine
import kotlin.math.floor
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

// The piano views of the Periodogram and the Spectrogram: the 88 keys (A0 .. C8) along the bottom, and
// above them only the tones heard, each where its frequency lies - on a key, or between two when it is
// between them (the engine's pianoColumn: peaks whose frequency is reassigned, noise left out).

/** the keyboard's geometry: key 0 = A0 .. 87 = C8, positions in white-key widths */
internal object PianoKeys {
    private val NAMES = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    fun pitchClass(k: Int) = (k + 9) % 12                       // (C = 0)
    fun isBlack(k: Int) = pitchClass(k) in intArrayOf(1, 3, 6, 8, 10)
    fun name(k: Int) = NAMES[pitchClass(k)] + ((k + 9) / 12)

    /** each key's centre: a white key's middle, a black key on the line between its two white neighbours */
    val center = FloatArray(88).also { c ->
        var white = -1
        for (k in 0 until 88) {
            if (!isBlack(k)) { white++; c[k] = white + 0.5f } else c[k] = white + 1f
        }
    }

    /** where a fractional key lies (between two keys: between their centres) */
    fun cx(key: Float): Float {
        if (key <= 0f) return center[0] + key * 0.5f
        if (key >= 87f) return center[87] + (key - 87f) * 0.5f
        val k = floor(key).toInt()
        return center[k] + (center[k + 1] - center[k]) * (key - k)
    }

    /** the key at a position (the other way round) */
    fun keyAt(u: Float): Float {
        if (u <= center[0]) return (u - center[0]) / 0.5f
        if (u >= center[87]) return 87f + (u - center[87]) / 0.5f
        var lo = 0; var hi = 87
        while (hi - lo > 1) { val m = (lo + hi) / 2; if (center[m] <= u) lo = m else hi = m }
        return lo + (u - center[lo]) / (center[hi] - center[lo])
    }
}

/** the part of the keyboard shown: from key lo to key hi (fractional), on a width of w pixels */
internal class KeyView(val lo: Float, val hi: Float, val w: Float) {
    private val u0 = PianoKeys.cx(lo) - 0.6f
    private val u1 = PianoKeys.cx(hi) + 0.6f
    fun x(u: Float) = (u - u0) / (u1 - u0) * w
    fun xKey(key: Float) = x(PianoKeys.cx(key))
    fun whiteWidth() = w / (u1 - u0)
    fun keyAtX(px: Float) = PianoKeys.keyAt(u0 + px / w * (u1 - u0))
}

/** the keys, from top y down h; lit (0..1 per key) tints the keys that sound */
internal fun DrawScope.drawKeyboard(v: KeyView, top: Float, h: Float, lit: FloatArray, p: AqPalette) {
    val white = if (p.ink) Color(0xFFFBF8EF) else lerp(Color.White, p.accent, 0.05f)
    val black = if (p.ink) p.text else Color(0xFF0B0B10)
    val gap = 1.dp.toPx()
    val cr = CornerRadius(2.5.dp.toPx())
    for (k in 0 until 88) {
        if (PianoKeys.isBlack(k)) continue
        val x0 = v.x(PianoKeys.center[k] - 0.5f) + gap / 2; val x1 = v.x(PianoKeys.center[k] + 0.5f) - gap / 2
        if (x1 < 0f || x0 > size.width) continue
        drawRoundRect(lerp(white, p.accent, lit[k].coerceIn(0f, 1f) * 0.85f), Offset(x0, top), Size(x1 - x0, h), cr)
    }
    for (k in 0 until 88) {
        if (!PianoKeys.isBlack(k)) continue
        val x0 = v.x(PianoKeys.center[k] - 0.29f); val x1 = v.x(PianoKeys.center[k] + 0.29f)
        if (x1 < 0f || x0 > size.width) continue
        drawRoundRect(lerp(black, p.accent, lit[k].coerceIn(0f, 1f) * 0.9f), Offset(x0, top), Size(x1 - x0, h * 0.62f), cr)
    }
}

/** which keys light up: each key as loud as the tones within a third of a semitone of it (dB -> 0..1) */
private fun litKeys(values: FloatArray, n: Int, lo: Float, hi: Float, floorDb: Float, out: FloatArray) {
    out.fill(0f)
    for (i in 0 until n) {
        val v = values[i]
        if (v <= floorDb) continue
        val key = lo + i * (hi - lo) / (n - 1)
        val k = Math.round(key)
        if (k !in 0..87 || kotlin.math.abs(key - k) > 0.33f) continue
        out[k] = max(out[k], ((v - floorDb) / -floorDb).coerceIn(0f, 1f))
    }
}

/** from where to where along the keys (a range slider, fractional keys) */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KeyRange(lo: Float, hi: Float, onChange: (Float, Float) -> Unit, onDone: () -> Unit) {
    val p = LocalPalette.current
    Column {
        RangeSlider(
            value = lo..hi,
            onValueChange = { r -> if (r.endInclusive - r.start >= 6f) onChange(r.start, r.endInclusive) },
            onValueChangeFinished = onDone,
            valueRange = 0f..87f,
            colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = p.knobTrack),
        )
        Row {
            Text("From ${PianoKeys.name(Math.round(lo))}", color = p.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            Text("to ${PianoKeys.name(Math.round(hi))}", color = p.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }
}

// (the longest window: Fast, Balanced, Finest; the lowest octaves get it, each octave up one order less)
private val PIANO_QUALITY = listOf("Fast" to 13, "Balanced" to 14, "Finest" to 15)
private const val PIANO_POINTS = 88 * 12   // a point every 8 1/3 cents
private const val PIANO_FLOOR = -66f

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PianoPeriodogram(slot: Int, active: Boolean, prefs: ViewerPrefs, modeSwitch: @Composable () -> Unit) {
    val p = LocalPalette.current
    var lo by remember { mutableStateOf(prefs.float("pianoLo", 0f).coerceIn(0f, 81f)) }
    var hi by remember { mutableStateOf(prefs.float("pianoHi", 87f).coerceIn(lo + 6f, 87f)) }
    var quality by remember { mutableIntStateOf(prefs.int("pianoQuality", 2).coerceIn(0, PIANO_QUALITY.size - 1)) }
    var smoothing by remember { mutableStateOf(prefs.float("smoothing", 0.12f).coerceIn(0f, 1f)) }
    val shown = remember { FloatArray(PIANO_POINTS) { -120f } }   // held, falling back
    val now = remember { FloatArray(PIANO_POINTS) { -120f } }     // this frame's
    val lit = remember { FloatArray(88) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(active, lo, hi, quality, smoothing) {
        val fresh = FloatArray(PIANO_POINTS)
        val pow = FloatArray(PIANO_POINTS)
        shown.fill(-120f); now.fill(-120f)
        val order = PIANO_QUALITY[quality].second
        var last = 0L
        while (isActive && active) {
            val t = withFrameNanos { it }
            val dt = if (last == 0L) 1f / 60f else ((t - last) / 1e9f).coerceIn(0.001f, 0.2f)
            last = t
            // (the long windows' transforms off the screen's thread)
            val got = withContext(Dispatchers.Default) {
                NativeEngine.viewerSpectrum(slot, 1, fresh, PIANO_POINTS, lo.toDouble(), hi.toDouble(), order, 4, 1)
            }
            if (got == PIANO_POINTS) {
                // Smoothing: each spike follows what is heard over that long, instead of at once
                smoothDb(fresh, pow, now, PIANO_POINTS, smoothing, dt)
                // (what has been falls back at 84 dB a second, however often the screen draws)
                for (i in 0 until PIANO_POINTS) shown[i] = max(now[i], shown[i] - 84f * dt)
            }
            litKeys(now, PIANO_POINTS, lo, hi, PIANO_FLOOR, lit)
            tick++
        }
    }
    Column {
        Canvas(
            Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(14.dp))
                .background(if (p.ink) p.placeholder else Color.Black)
        ) {
            tick
            val v = KeyView(lo, hi, size.width)
            val kbH = 46.dp.toPx()
            val area = size.height - kbH - 3.dp.toPx()
            val stroke = (v.whiteWidth() * 0.3f).coerceIn(1.5.dp.toPx(), 5.dp.toPx())
            val bright = if (p.ink) p.text else lerp(p.accent, Color.White, 0.45f)
            val held = p.accent.copy(alpha = 0.45f)
            // a faint line where each C is
            for (k in 0 until 88) if (PianoKeys.pitchClass(k) == 0) {
                val x = v.xKey(k.toFloat())
                if (x in 0f..size.width) drawLine(p.textDim.copy(alpha = 0.12f), Offset(x, 0f), Offset(x, area), 1f)
            }
            fun yOf(db: Float) = area * (1f - ((db - PIANO_FLOOR) / -PIANO_FLOOR).coerceIn(0f, 1f))
            for (i in 0 until PIANO_POINTS) {
                val s = shown[i]
                if (s <= PIANO_FLOOR) continue
                val key = lo + i * (hi - lo) / (PIANO_POINTS - 1)
                val x = v.xKey(key)
                if (x < -stroke || x > size.width + stroke) continue
                // what has been (falling back, dim), what sounds now (bright, on top)
                drawLine(held, Offset(x, area), Offset(x, yOf(s)), stroke, cap = StrokeCap.Butt)
                val n = now[i]
                if (n > PIANO_FLOOR) drawLine(bright, Offset(x, area), Offset(x, yOf(n)), stroke, cap = StrokeCap.Butt)
            }
            drawKeyboard(v, size.height - kbH, kbH, lit, p)
        }
        FlowRow(
            Modifier.padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            modeSwitch()
            Segmented(PIANO_QUALITY.map { it.first }, quality, { quality = it; prefs.put("pianoQuality", it) })
        }
        KeyRange(lo, hi, { a, b -> lo = a; hi = b }, { prefs.put("pianoLo", lo); prefs.put("pianoHi", hi) })
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            SmoothingKnob(smoothing) { smoothing = it; prefs.put("smoothing", it) }
            Text("Only tones show, each where its pitch lies: between two keys when it is between them. " +
                 "Finest separates the lowest notes, Fast follows quick ones.",
                color = p.textDim, fontSize = 11.sp, modifier = Modifier.padding(start = 6.dp))
        }
    }
}

/** one step of the Smoothing: each point's power follows what comes in over tau seconds (0: as it comes), in dB */
internal fun smoothDb(fresh: FloatArray, pow: FloatArray, out: FloatArray, n: Int, tau: Float, dt: Float) {
    val k = if (tau <= 0.002f) 1f else (1f - kotlin.math.exp(-dt / tau))
    for (i in 0 until n) {
        val f = fresh[i]
        val pw = if (f <= -119f) 0f else Math.pow(10.0, f / 10.0).toFloat()
        pow[i] += k * (pw - pow[i])
        out[i] = if (pow[i] <= 1e-12f) -120f else (10.0 * kotlin.math.log10(pow[i].toDouble())).toFloat()
    }
}

/** Smoothing: 0 .. 1 s (finer near 0) */
@Composable
internal fun SmoothingKnob(tau: Float, onChange: (Float) -> Unit) =
    Knob("Smoothing", kotlin.math.sqrt(tau.coerceIn(0f, 1f)),
        if (tau < 0.003f) "Off" else "${(tau * 1000f).toInt()} ms",
        { n -> onChange(if (n < 0.04f) 0f else n * n) }, { onChange(0f) })

// ---- the piano Spectrogram ------------------------------------------------------------------------------
// Live: each tone a trace rising from its key (the newest at the bottom), as bright as it is loud.
// Notes ahead: the song is read whole (SongAhead in the engine) and drawn the other way round - what is
// still to come above, falling down onto the keys, reaching them as it sounds. Meanwhile the effects are
// paused and the Resample held (FxChain.setLookahead), so what is drawn is what is heard.

private val AHEAD_QUALITY = intArrayOf(11, 12, 13)   // (the copy is at about 11 kHz: as 13, 14, 15 at 44.1 kHz)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PianoSpectrogram(fx: com.aquanode.music.fx.FxChain, slot: Int, active: Boolean, prefs: ViewerPrefs, modeSwitch: @Composable () -> Unit) {
    val p = LocalPalette.current
    val w = 540; val h = 220
    val bmp = remember { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) }
    val px = remember { IntArray(w * h) }
    var lo by remember { mutableStateOf(prefs.float("pianoLo", 0f).coerceIn(0f, 81f)) }
    var hi by remember { mutableStateOf(prefs.float("pianoHi", 87f).coerceIn(lo + 6f, 87f)) }
    var speed by remember { mutableStateOf(prefs.float("speed", 1f).coerceIn(0.25f, 4f)) }
    var quality by remember { mutableIntStateOf(prefs.int("pianoQuality", 1).coerceIn(0, PIANO_QUALITY.size - 1)) }
    var smoothing by remember { mutableStateOf(prefs.float("smoothing", 0.08f).coerceIn(0f, 1f)) }
    var aheadSeconds by remember { mutableStateOf(prefs.float("aheadSeconds", 4f).coerceIn(1f, 12f)) }
    val la by fx.lookahead.collectAsState()
    val ahead = la && fx.lookaheadSlot == slot
    var progress by remember { mutableStateOf(1f) }
    val ramp = remember(p.spectro) {
        val stops = p.spectro
        IntArray(256) { i ->
            val t = i / 255f * (stops.size - 1)
            val k = t.toInt().coerceAtMost(stops.size - 2)
            lerp(stops[k], stops[k + 1], t - k).toArgb()
        }
    }
    val lit = remember { FloatArray(88) }
    var tick by remember { mutableIntStateOf(0) }

    // where each point lands in the picture, and how wide a trace is (as the Periodogram's spikes)
    val xOf = remember(lo, hi) {
        val v = KeyView(lo, hi, w.toFloat())
        FloatArray(PIANO_POINTS) { i -> v.xKey(lo + i * (hi - lo) / (PIANO_POINTS - 1)) }
    }
    val halfWidth = remember(lo, hi) { (KeyView(lo, hi, w.toFloat()).whiteWidth() * 0.15f).toInt().coerceIn(1, 6) }
    val rowBuf = remember { FloatArray(w) }
    fun paintRow(values: FloatArray, base: Int, y: Int) {
        rowBuf.fill(-120f)
        for (i in 0 until PIANO_POINTS) {
            val v = values[base + i]
            if (v <= -80f) continue
            val x = xOf[i].toInt()
            for (xx in (x - halfWidth).coerceAtLeast(0)..(x + halfWidth).coerceAtMost(w - 1)) if (v > rowBuf[xx]) rowBuf[xx] = v
        }
        val off = y * w
        for (x in 0 until w) px[off + x] = ramp[(((rowBuf[x] + 80f) / 70f).coerceIn(0f, 1f) * 255f).toInt()]
    }

    LaunchedEffect(ramp, lo, hi, quality, ahead) { px.fill(ramp[0]); bmp.setPixels(px, 0, w, 0, 0, w, h); lit.fill(0f) }

    if (!ahead) LaunchedEffect(active, ramp, lo, hi, quality, speed, smoothing) {
        // live: the picture moves up as the song plays, at Speed x 60 rows a second (by the clock, not the
        // screen's refresh: a phone draws at 120 Hz while touched and less when left alone)
        val maxCols = 4
        val cols = FloatArray(PIANO_POINTS * maxCols)
        val one = FloatArray(PIANO_POINTS)
        val sm = FloatArray(PIANO_POINTS)
        val pow = FloatArray(PIANO_POINTS)
        val order = PIANO_QUALITY[quality].second
        var due = 0f
        var last = 0L
        while (isActive && active) {
            val t = withFrameNanos { it }
            val dt = if (last == 0L) 1f / 60f else ((t - last) / 1e9f).coerceIn(0.001f, 0.2f)
            last = t
            due += speed * 60f * dt
            val k = due.toInt().coerceAtMost(maxCols)
            if (k >= 1) {
                due -= k
                if (due > maxCols) due = 0f
                val got = withContext(Dispatchers.Default) {
                    NativeEngine.viewerSpectrum(slot, 2, cols, PIANO_POINTS, lo.toDouble(), hi.toDouble(), order, 4, k)
                }
                val n = got / PIANO_POINTS
                if (n > 0) {
                    System.arraycopy(px, n * w, px, 0, (h - n) * w)
                    for (c in 0 until n) {
                        System.arraycopy(cols, c * PIANO_POINTS, one, 0, PIANO_POINTS)
                        smoothDb(one, pow, sm, PIANO_POINTS, smoothing, 1f / (60f * speed))
                        paintRow(sm, 0, h - n + c)
                    }
                    litKeys(sm, PIANO_POINTS, lo, hi, PIANO_FLOOR, lit)
                    bmp.setPixels(px, 0, w, 0, 0, w, h)
                }
            }
            tick++
        }
    }

    if (ahead) LaunchedEffect(active, ramp, lo, hi, quality, aheadSeconds) {
        // notes ahead: every row is a moment of the song; the bottom row is now, the top aheadSeconds on
        val order = AHEAD_QUALITY[quality]
        val store = Array(h) { FloatArray(PIANO_POINTS) }   // each row's values, by its moment (mod h)
        val batch = FloatArray(PIANO_POINTS * 32)
        var base = Long.MIN_VALUE   // the moment (row number) at the bottom
        var lastGen = -1
        var lastDt = 0.0
        var wasDone = false
        suspend fun compute(from: Long, count: Int, dtF: Double, speedNow: Double) {
            var done = 0
            while (done < count) {
                val c = minOf(32, count - done)
                withContext(Dispatchers.Default) {
                    NativeEngine.aheadRows(batch, PIANO_POINTS, lo.toDouble(), hi.toDouble(), order, (from + done) * dtF, dtF, c, speedNow)
                }
                for (j in 0 until c) System.arraycopy(batch, j * PIANO_POINTS, store[((from + done + j).mod(h.toLong())).toInt()], 0, PIANO_POINTS)
                done += c
            }
        }
        while (isActive && active) {
            withFrameNanos { }
            val speedNow = fx.resample.value.effectiveFactor
            val dtF = aheadSeconds * speedNow / h          // (a row, in the song's own time)
            val pos = NativeEngine.position()
            val gen = NativeEngine.loadGeneration()
            val now = floor(pos / dtF).toLong()
            progress = NativeEngine.aheadProgress()
            val done = progress >= 1f
            val full = base == Long.MIN_VALUE || gen != lastGen || dtF != lastDt || now < base || now - base >= h || (done && !wasDone)
            if (full) {
                compute(now, h, dtF, speedNow)
                for (y in 0 until h) paintRow(store[((now + (h - 1 - y)).mod(h.toLong())).toInt()], 0, y)
            } else if (now > base) {
                // the picture falls by as many rows as the song went on; the new moments come in at the top
                val m = (now - base).toInt()
                System.arraycopy(px, 0, px, m * w, (h - m) * w)
                compute(base + h, m, dtF, speedNow)
                for (j in 0 until m) paintRow(store[((base + h + j).mod(h.toLong())).toInt()], 0, m - 1 - j)
            }
            if (full || now > base) {
                litKeys(store[(now.mod(h.toLong())).toInt()], PIANO_POINTS, lo, hi, PIANO_FLOOR, lit)
                bmp.setPixels(px, 0, w, 0, 0, w, h)
            }
            base = now; lastGen = gen; lastDt = dtF; wasDone = done
            tick++
        }
    }

    fun logNorm(v: Float, mn: Float, mx: Float) = (kotlin.math.ln(v.coerceIn(mn, mx) / mn) / kotlin.math.ln(mx / mn))
    fun logVal(n: Float, mn: Float, mx: Float) = mn * Math.pow((mx / mn).toDouble(), n.toDouble()).toFloat()
    Column {
        Canvas(Modifier.fillMaxWidth().height(240.dp).clip(RoundedCornerShape(14.dp)).background(Color(ramp[0]))) {
            tick
            val kbH = 46.dp.toPx()
            val area = (size.height - kbH - 3.dp.toPx()).toInt()
            drawImage(
                bmp.asImageBitmap(), srcOffset = IntOffset.Zero, srcSize = IntSize(w, h),
                dstOffset = IntOffset.Zero, dstSize = IntSize(size.width.toInt(), area),
                filterQuality = FilterQuality.Low,
            )
            val v = KeyView(lo, hi, size.width)
            drawKeyboard(v, size.height - kbH, kbH, lit, p)
        }
        FlowRow(
            Modifier.padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            modeSwitch()
            Segmented(PIANO_QUALITY.map { it.first }, quality, { quality = it; prefs.put("pianoQuality", it) })
            PillButton("Notes ahead", { fx.setLookahead(!ahead, slot) }, active = ahead)
        }
        KeyRange(lo, hi, { a, b -> lo = a; hi = b }, { prefs.put("pianoLo", lo); prefs.put("pianoHi", hi) })
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            if (ahead) {
                Knob("Ahead", logNorm(aheadSeconds, 1f, 12f), "%.1f s".format(aheadSeconds),
                    { aheadSeconds = logVal(it, 1f, 12f); prefs.put("aheadSeconds", aheadSeconds) },
                    { aheadSeconds = 4f; prefs.put("aheadSeconds", 4f) })
                Text(
                    if (progress < 1f) "Reading the song… ${(progress * 100f).toInt()} %"
                    else "What is still to come falls onto the keys and reaches them as it sounds. The effects are paused meanwhile.",
                    color = p.textDim, fontSize = 11.sp, modifier = Modifier.padding(start = 6.dp))
            } else {
                Knob("Speed", logNorm(speed, 0.25f, 4f), "%.2fx".format(speed),
                    { speed = logVal(it, 0.25f, 4f).let { s -> if (kotlin.math.abs(s - 1f) < 0.06f) 1f else s }; prefs.put("speed", speed) },
                    { speed = 1f; prefs.put("speed", 1f) }, origin = 0.5f)
                SmoothingKnob(smoothing) { smoothing = it; prefs.put("smoothing", it) }
            }
        }
    }
}
