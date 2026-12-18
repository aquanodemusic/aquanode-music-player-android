package com.aquanode.music.fx

import android.content.Context
import com.aquanode.music.engine.NativeEngine
import kotlin.math.pow
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

const val NUM_SLOTS = 5

data class SlotState(val module: FxModule, val values: List<Float>, val bypass: Boolean, val parallel: Boolean = false) {
    fun value(id: String): Float = module.param(id)?.let { values.getOrNull(it.index) } ?: 0f
    fun isVisible(p: FxParam): Boolean {
        fun cond(id: String?, eq: Float, from: Boolean): Boolean {
            if (id == null) return true
            val v = value(id)
            return if (from) v >= eq - 0.001f else kotlin.math.abs(v - eq) < 0.001f
        }
        return !p.hidden && cond(p.visId, p.visEq, p.visFrom) && cond(p.vis2Id, p.vis2Eq, false)
    }
}

/** Resample: the varispeed at the file reader, before the five slots. */
data class ResampleState(
    val on: Boolean = false,
    val semitoneMode: Boolean = false,
    val factor: Float = 1f,     // free mode: 0.5x .. 2x
    val semitones: Int = 0,     // semitone mode: -12 .. +12
) {
    val effectiveFactor: Double
        get() = if (!on) 1.0 else if (semitoneMode) 2.0.pow(semitones / 12.0) else factor.toDouble()
}

/** The Loop Interval: where in every song (as a share of it) the playback goes round */
data class IntervalState(val on: Boolean = false, val start: Float = 0.25f, val end: Float = 0.5f)

/** The Granulator at the playhead: grains from the song around where it plays */
data class GranularState(
    val on: Boolean = false,
    val sizeMs: Float = 80f,       // 5 .. 1000
    val density: Float = 25f,      // grains a second, 1 .. 200
    val sprayMs: Float = 60f,      // 0 .. 2000
    val scan: Float = 1f,          // how fast the playhead moves on: 0 (frozen) .. 2
    val pitch: Float = 0f,         // semitones, -24 .. 24
    val pitchSpread: Float = 0f,   // 0 .. 12
    val stereo: Float = 0.5f,      // 0 .. 1
    val reverse: Float = 0f,       // the chance of a grain playing backwards, 0 .. 1
    val mix: Float = 1f,           // 0 .. 1
)

/** Scratch: the song glides after the finger on the playhead and freezes where it has caught up.
 *  Coarse: the bar is the whole song. Fine: the bar is fineSeconds (0.1 .. 10 s) from where the finger lands.
 *  Stretch: no finger - the song plays on by itself at stretchSpeed (0.05 .. 32) times its speed, at its own
 *  pitch, forwards or backwards (after the Resample: its pitch, and its tempo times this); the bar is the
 *  plain bar. stretchEngine 0: the vocoder, 1: Rubber Band. */
data class ScratchState(
    val on: Boolean = false,
    val fine: Boolean = false,
    val fineSeconds: Float = 3f,
    val inertia: Float = 0f,     // Coarse: 0 (off) .. 1, a top speed for the glide
    val smooth: Float = 0f,      // 0 (one moment) .. 2 s: the slice of the song the scrub and its freeze blend
    val stretch: Boolean = false,
    val stretchSpeed: Float = 1f,
    val stretchBack: Boolean = false,
    val stretchEngine: Int = 0,
    val stretchChain: Boolean = true,   // (Rubber Band) slower than 0.6x, a chain of passes (rubberbandPasses)
) {
    /** the finger moves the song (Coarse, Fine); in Stretch it plays by itself and the bar jumps as without Scratch */
    val byHand get() = on && !stretch
}

const val LIMITER_TIME_MIN = 1f
const val LIMITER_TIME_MAX = 5000f
const val LIMITER_TIME_DEFAULT = 150f

/** the limiter's Time knob: 1 ms - 5 s on a log scale */
fun limiterTimeFromNorm(n: Float): Float =
    (LIMITER_TIME_MIN * Math.pow((LIMITER_TIME_MAX / LIMITER_TIME_MIN).toDouble(), n.coerceIn(0f, 1f).toDouble()).toFloat())
fun limiterTimeToNorm(ms: Float): Float =
    (Math.log((ms / LIMITER_TIME_MIN).toDouble()) / Math.log((LIMITER_TIME_MAX / LIMITER_TIME_MIN).toDouble())).toFloat().coerceIn(0f, 1f)

/** (Rubber Band, Chain on) the passes a Stretch speed takes, as the engine has it: one from 0.6x up;
 *  slower, each pass between 0.6x and 0.9x and as near 0.71x as that allows, four at most */
fun rubberbandPasses(speed: Float): Int {
    if (speed >= 0.6f) return 1
    var best = 0
    var bestOff = 0.0
    for (k in 2..4) {
        val pass = Math.pow(speed.toDouble(), 1.0 / k)
        if (pass < 0.6 || pass > 0.9) continue
        val off = kotlin.math.abs(kotlin.math.ln(pass / 0.7071))
        if (best == 0 || off < bestOff) { best = k; bestOff = off }
    }
    return if (best == 0) 4 else best
}

/** the Stretch knob: 0.05x .. 32x on the Inertia's travel (in octaves), slow on the left */
fun stretchFromNorm(n: Float): Float = (0.05 * Math.pow(32.0 / 0.05, n.coerceIn(0f, 1f).toDouble())).toFloat()
fun stretchToNorm(v: Float): Float = (kotlin.math.ln(v.coerceIn(0.05f, 32f) / 0.05f) / kotlin.math.ln(32f / 0.05f))

/** the glide's top speed (times the normal) at an Inertia, as the engine has it */
fun inertiaTopSpeed(inertia: Float): Float = 32f * Math.pow(0.05 / 32.0, inertia.toDouble()).toFloat()

/** an Inertia saved by an older version (whose knob ended at 0.5x), at the same top speed on today's knob */
private fun inertiaFromOld(v: Float): Float = (v * (kotlin.math.ln(64.0) / kotlin.math.ln(32.0 / 0.05))).toFloat()

/**
 * Trance Gate: as many steps as its Rate fits in a bar (1/16: 16, 1/16T: 24, 1/32: 32); a dotted Rate
 * comes round to the bar line after three bars, so it gets those (1/4.: 8, 1/8.: 16, 1/16.: 32).
 * Rate's choices: 1/1 1/2 1/4 1/4T 1/4. 1/8 1/8T 1/8. 1/16 1/16T 1/16. 1/32.
 */
fun tranceGateSteps(rate: Int): Int = intArrayOf(1, 2, 4, 6, 8, 8, 12, 16, 16, 24, 32, 32).getOrElse(rate) { 16 }

/** Trance Gate's steps grouped as its beats (for the pills' spacing; 0: no grouping) */
fun tranceGateGroup(rate: Int): Int = intArrayOf(0, 0, 0, 3, 0, 2, 3, 0, 4, 6, 0, 8).getOrElse(rate) { 4 }

/** What one Automation Lane drives: a knob (by id) of a slot (1..4), how much */
data class LaneTarget(val slot: Int, val paramId: String, val depth: Float = 1f)

/** The five slots in series, the Resample and the tempo for synced effects: kept between launches. */
class FxChain(context: Context) {
    private val prefs by lazy { context.getSharedPreferences("fx_chain", Context.MODE_PRIVATE) }
    private val scope = com.aquanode.music.safeMainScope("effects")
    private var saveJob: Job? = null

    private val _slots = MutableStateFlow<List<SlotState?>>(List(NUM_SLOTS) { null })
    val slots: StateFlow<List<SlotState?>> = _slots
    private val _resample = MutableStateFlow(ResampleState())
    val resample: StateFlow<ResampleState> = _resample
    private val _tempo = MutableStateFlow(120f)
    val tempo: StateFlow<Float> = _tempo
    private val _interval = MutableStateFlow(IntervalState())
    val interval: StateFlow<IntervalState> = _interval

    // ---- the piano Spectrogram's notes ahead -------------------------------------------------------
    // While on, the Spectrogram knows exactly what will sound: the five places' effects, the Loop Interval,
    // Scratch and the Granulator are paused (as they are set they stay, and come back when it is off), and
    // the Resample is held where it is.
    private val _lookahead = MutableStateFlow(false)
    val lookahead: StateFlow<Boolean> = _lookahead
    /** the place of the Spectrogram looking ahead (-1: none) */
    var lookaheadSlot = -1
        private set

    fun setLookahead(on: Boolean, slot: Int = -1) {
        if (on) lookaheadSlot = slot
        if (on == _lookahead.value) return
        com.aquanode.music.CrashReport.crumb("notes ahead: $on")
        _lookahead.value = on
        if (on) {
            onScratchOff?.invoke()
            runCatching { NativeEngine.setStretch(false, 1.0, false, 0) }
            NativeEngine.setMasterBypass(true)
            _granular.value.let { g -> NativeEngine.setGranular(false, g.sizeMs, g.density, g.sprayMs, g.scan, g.pitch, g.pitchSpread, g.stereo, g.reverse, g.mix) }
            _interval.value.let { iv -> NativeEngine.setInterval(false, iv.start.toDouble(), iv.end.toDouble()) }
            NativeEngine.setAhead(true)
        } else {
            lookaheadSlot = -1
            NativeEngine.setAhead(false)
            NativeEngine.setMasterBypass(false)
            setGranular(_granular.value)
            setInterval(_interval.value)
            applyScratch()
        }
    }

    fun setInterval(i: IntervalState, apply: Boolean = true) {
        val fixed = i.copy(start = i.start.coerceIn(0f, 0.99f), end = i.end.coerceIn(i.start.coerceIn(0f, 0.99f) + 0.01f, 1f))
        _interval.value = fixed
        if (apply && !_lookahead.value) NativeEngine.setInterval(fixed.on, fixed.start.toDouble(), fixed.end.toDouble())
        saveSoon()
    }

    private val _granular = MutableStateFlow(GranularState())
    val granular: StateFlow<GranularState> = _granular

    fun setGranular(g: GranularState) {
        // the Granulator and Scratch both move the playhead: one at a time
        if (g.on && !_granular.value.on && _scratch.value.on) {
            onScratchOff?.invoke()
            _scratch.value = _scratch.value.copy(on = false)
        }
        _granular.value = g
        if (!_lookahead.value) NativeEngine.setGranular(g.on, g.sizeMs, g.density, g.sprayMs, g.scan, g.pitch, g.pitchSpread, g.stereo, g.reverse, g.mix)
        saveSoon()
    }

    private val _scratch = MutableStateFlow(ScratchState())
    val scratch: StateFlow<ScratchState> = _scratch

    /** the limiter at the end of everything: 0 Smooth, 1 Classic (1.7.1's), 2 Off */
    private val _limiterMode = MutableStateFlow(0)
    val limiterMode: StateFlow<Int> = _limiterMode

    fun setLimiterMode(mode: Int) {
        val m = mode.coerceIn(0, 2)
        _limiterMode.value = m
        runCatching { NativeEngine.setLimiterMode(m) }
        saveSoon()
    }

    /** Smooth's Time (ms): how long it takes to come back up */
    private val _limiterTime = MutableStateFlow(LIMITER_TIME_DEFAULT)
    val limiterTime: StateFlow<Float> = _limiterTime

    fun setLimiterTime(ms: Float) {
        val t = if (ms.isFinite()) ms.coerceIn(LIMITER_TIME_MIN, LIMITER_TIME_MAX) else LIMITER_TIME_DEFAULT
        _limiterTime.value = t
        runCatching { NativeEngine.setLimiterTime(t) }
        saveSoon()
    }

    fun setScratch(sc0: ScratchState) {
        // 0.1 .. 10 s in steps of 0.1 s
        val sc = sc0.copy(
            fineSeconds = (kotlin.math.round(sc0.fineSeconds.coerceIn(0.1f, 10f) * 10f) / 10f),
            inertia = sc0.inertia.let { if (it.isFinite()) it.coerceIn(0f, 1f) else 0f },
            smooth = sc0.smooth.let { if (it.isFinite()) it.coerceIn(0f, 2f) else 0f },
            stretchSpeed = sc0.stretchSpeed.let { if (it.isFinite()) it.coerceIn(0.05f, 32f) else 1f },
            stretchEngine = sc0.stretchEngine.coerceIn(0, 1),
        )
        if (sc.on && !_scratch.value.on && _granular.value.on) setGranular(_granular.value.copy(on = false))
        // switched off: a scrub still going ends where it is heard
        if (!sc.on && _scratch.value.on) onScratchOff?.invoke()
        _scratch.value = sc
        applyScratch()
        saveSoon()
    }

    /** (the player) ends a scrub when Scratch is switched off */
    var onScratchOff: (() -> Unit)? = null

    /** the Inertia holds in Coarse; Fine follows the finger as it is. Stretch plays on by itself (not while
     *  the Spectrogram shows the notes ahead) */
    private fun applyScratch() {
        val sc = _scratch.value
        runCatching { NativeEngine.setScratchInertia(if (sc.fine && !sc.stretch) 0f else sc.inertia) }
        runCatching { NativeEngine.setScratchSmooth(sc.smooth) }
        runCatching {
            NativeEngine.setStretchChain(sc.stretchChain)
            NativeEngine.setStretch(sc.on && sc.stretch && !_lookahead.value, sc.stretchSpeed.toDouble(), sc.stretchBack, sc.stretchEngine)
        }
    }

    private val _lanes = MutableStateFlow<List<LaneTarget?>>(List(4) { null })
    val lanes: StateFlow<List<LaneTarget?>> = _lanes

    /** may a module go in this slot (Automation Lanes only in 1, Record only in 5) */
    fun allowed(m: FxModule, slot: Int) = m.slotOnly < 0 || m.slotOnly == slot

    /** may the module in a slot move to another (Lanes and Record stay; nothing takes their place) */
    fun canMove(from: Int, to: Int): Boolean {
        if (to !in 0 until NUM_SLOTS) return false
        val a = _slots.value[from]?.module
        val b = _slots.value[to]?.module
        return (a == null || a.slotOnly < 0) && (b == null || b.slotOnly < 0)
    }

    private fun applyLane(k: Int) {
        val t = _lanes.value[k]
        val s = t?.let { _slots.value.getOrNull(it.slot) }
        val idx = s?.module?.param(t.paramId)?.index ?: -1
        val lanesHere = _slots.value[0]?.module?.typeId == "util.autolanes"
        if (t == null || idx < 0 || !lanesHere) NativeEngine.setLaneTarget(k, -1, -1, 0f)
        else NativeEngine.setLaneTarget(k, t.slot, idx, t.depth)
    }

    fun setLane(k: Int, t: LaneTarget?) {
        _lanes.value = _lanes.value.toMutableList().also { it[k] = t }
        applyLane(k)
        saveSoon()
    }

    /** a slot changed: lanes pointing into it let go (all of them when the lanes themselves went) */
    private fun dropLanesFor(slot: Int) {
        val drop = _lanes.value.mapIndexed { k, t -> if (t != null && (t.slot == slot || slot == 0)) k else -1 }.filter { it >= 0 }
        if (drop.isEmpty()) return
        _lanes.value = _lanes.value.mapIndexed { k, t -> if (k in drop) null else t }
        drop.forEach { applyLane(it) }
    }

    fun rollLane(k: Int) {
        NativeEngine.rollLane(0, k)
        refresh(0)
    }

    fun lanePattern(k: Int, out: FloatArray): Int = runCatching { NativeEngine.lanePattern(0, k, out) }.getOrDefault(0)
    fun lanePhase(): Float = runCatching { NativeEngine.lanePhase(0) }.getOrDefault(0f)

    /**
     * Four effects into slots 2 to 5, each with a lane on it, as Aquanode Modular's own
     * "Automation Lanes with four random effects": performance effects that the lanes switch in and out.
     */
    fun fillWithRandomEffects() {
        if (_slots.value[0]?.module?.typeId != "util.autolanes") load(0, "util.autolanes")
        data class Pick(val type: String, val param: String, val shape: Int, val step: Int, val set: List<Pair<String, Float>> = emptyList())
        val pool = listOf(
            Pick("fx.stutter", "stutter", 5, 3),
            Pick("fx.reverser", "reverse", 5, 4),
            Pick("fx.tapestop", "stop", 5, 4),
            Pick("fx.srreduce", "dryWet", 0, 2, listOf("rate" to 3000f)),
            Pick("fx.bitcrush", "dryWet", 2, 2, listOf("bits" to 6f)),
            Pick("fx.delay", "dryWet", 5, 2, listOf("timeL" to 1f, "timeR" to 2f, "feedback" to 0.45f)),
            Pick("fx.pitchshift", "mix", 5, 3, listOf("pitch" to if (kotlin.random.Random.nextBoolean()) 12f else 7f)),
        ).shuffled().take(4)
        pool.forEachIndexed { k, pick ->
            val slot = k + 1
            if (!load(slot, pick.type)) return@forEachIndexed
            if (pick.set.isNotEmpty()) setParams(slot, pick.set)
            _slots.value[0]?.module?.let { lanesMod ->
                lanesMod.param("shape${k + 1}")?.let { setParam(0, it, pick.shape.toFloat()) }
                lanesMod.param("step${k + 1}")?.let { setParam(0, it, pick.step.toFloat()) }
            }
            NativeEngine.rollLane(0, k)
            setLane(k, LaneTarget(slot, pick.param, 1f))
        }
        refresh(0)
    }

    private fun update(slot: Int, s: SlotState?) {
        _slots.value = _slots.value.toMutableList().also { it[slot] = s }
    }

    private fun read(slot: Int, module: FxModule, bypass: Boolean, parallel: Boolean = false): SlotState =
        SlotState(module, NativeEngine.params(slot).mapIndexed { i, v ->
            // a value the engine can't make sense of falls back to the knob's default
            if (v.isFinite()) v else module.params.firstOrNull { it.index == i }?.def ?: 0f
        }, bypass, parallel)

    private fun reread(slot: Int, s: SlotState) = read(slot, s.module, s.bypass, s.parallel)

    fun load(slot: Int, typeId: String): Boolean {
        if (slot == lookaheadSlot) setLookahead(false)
        com.aquanode.music.CrashReport.crumb("fx: place ${slot + 1} <- $typeId")
        val m = FxCatalog.byType[typeId] ?: return false
        if (!allowed(m, slot)) return false
        if (_slots.value[slot]?.module?.typeId == "rec.flac") Recording.stopIfRecording()
        if (!NativeEngine.setSlot(slot, typeId)) return false
        update(slot, read(slot, m, false))
        dropLanesFor(slot)
        saveSoon()
        return true
    }

    fun unload(slot: Int) {
        if (slot == lookaheadSlot) setLookahead(false)
        if (_slots.value[slot]?.module?.typeId == "rec.flac") Recording.stopIfRecording()
        NativeEngine.setSlot(slot, "")
        update(slot, null)
        dropLanesFor(slot)
        saveSoon()
    }

    fun setParam(slot: Int, p: FxParam, value: Float) {
        val s = _slots.value[slot] ?: return
        NativeEngine.setParam(slot, p.id, value)
        // Trance Gate: its pills follow the Rate
        if (s.module.typeId == "fx.trancegate" && p.id == "rate")
            NativeEngine.setParam(slot, "steps", tranceGateSteps(value.toInt()).toFloat())
        update(slot, reread(slot, s))
        saveSoon()
    }

    /** many at once (a drawn curve, a matrix stamp), one refresh */
    fun setParams(slot: Int, values: List<Pair<String, Float>>) {
        val s = _slots.value[slot] ?: return
        for ((id, v) in values) NativeEngine.setParam(slot, id, v)
        update(slot, reread(slot, s))
        saveSoon()
    }

    /** a module's own state (a drawn curve, a fold) as Aquanode Modular saves it, kept with the chain */
    fun setCustom(slot: Int, state: String) {
        if (_slots.value[slot] == null) return
        NativeEngine.setCustomState(slot, state)
        saveSoon()
    }

    fun press(slot: Int, p: FxParam) {
        val s = _slots.value[slot] ?: return
        NativeEngine.pressButton(slot, p.id)
        update(slot, reread(slot, s))
        saveSoon()
    }

    fun stampSineScale(slot: Int, scale: Int) {
        val s = _slots.value[slot] ?: return
        NativeEngine.stampSineScale(slot, scale)
        update(slot, reread(slot, s))
        saveSoon()
    }

    fun setBypass(slot: Int, bypass: Boolean) {
        val s = _slots.value[slot] ?: return
        NativeEngine.setBypass(slot, bypass)
        update(slot, s.copy(bypass = bypass))
        saveSoon()
    }

    /** the slot's input passes on as well, the module's output added (a reverb at 100 % wet over the song) */
    fun setParallel(slot: Int, parallel: Boolean) {
        val s = _slots.value[slot] ?: return
        NativeEngine.setParallel(slot, parallel)
        update(slot, s.copy(parallel = parallel))
        saveSoon()
    }

    /**
     * the effect before or after this one (dir -1 / +1), in the picker's order of the effects this slot can
     * hold (round from the last to the first): put in place of this one, as picking it would.
     */
    fun step(slot: Int, dir: Int) {
        val cur = _slots.value.getOrNull(slot)?.module ?: return
        val list = FxCatalog.groups.flatMap { it.second }.filter { allowed(it, slot) }
        if (list.isEmpty()) return
        val i = list.indexOfFirst { it.typeId == cur.typeId }
        val next = if (i < 0) list.first() else list[((i + dir) % list.size + list.size) % list.size]
        load(slot, next.typeId)
    }

    fun move(slot: Int, to: Int) {
        if (slot == to || !canMove(slot, to)) return
        NativeEngine.moveSlot(slot, to)
        if (lookaheadSlot == slot) lookaheadSlot = to else if (lookaheadSlot == to) lookaheadSlot = slot
        _slots.value = _slots.value.toMutableList().also { val t = it[slot]; it[slot] = it[to]; it[to] = t }
        // the lanes follow their knobs to the new slots
        _lanes.value = _lanes.value.map { t ->
            when (t?.slot) { slot -> t.copy(slot = to); to -> t.copy(slot = slot); else -> t }
        }
        for (k in 0 until 4) applyLane(k)
        saveSoon()
    }

    fun refresh(slot: Int) {
        val s = _slots.value[slot] ?: return
        update(slot, reread(slot, s))
    }

    fun setResample(r: ResampleState) {
        if (_lookahead.value) return   // (held while the Spectrogram looks ahead)
        if (r.on != _resample.value.on || r.semitoneMode != _resample.value.semitoneMode)
            com.aquanode.music.CrashReport.crumb("resample: on=${r.on} semitones=${r.semitoneMode}")
        _resample.value = r
        NativeEngine.setSpeed(r.effectiveFactor)
        saveSoon()
    }

    fun setTempo(bpm: Float) {
        _tempo.value = bpm.coerceIn(40f, 240f)
        NativeEngine.setTempo(_tempo.value.toDouble())
        saveSoon()
    }

    // ---- kept between launches -------------------------------------------------------
    private fun saveSoon() {
        saveJob?.cancel()
        saveJob = scope.launch { delay(600); save() }
    }

    fun save() = try { saveInner() } catch (e: Throwable) { com.aquanode.music.CrashReport.nonFatal(e, "saving the chain") }

    private fun saveInner() {
        val root = JSONObject()
        val arr = JSONArray()
        _slots.value.forEachIndexed { i, s ->
            if (s == null) arr.put(JSONObject.NULL) else {
                val o = JSONObject()
                o.put("type", s.module.typeId)
                o.put("bypass", s.bypass)
                o.put("parallel", s.parallel)
                val vals = JSONObject()
                s.module.params.forEach { p ->
                    val v = s.values.getOrElse(p.index) { p.def }
                    vals.put(p.id, (if (v.isFinite()) v else p.def).toDouble())
                }
                o.put("values", vals)
                o.put("custom", NativeEngine.customState(i))
                arr.put(o)
            }
        }
        root.put("slots", arr)
        val r = _resample.value
        root.put("resample", JSONObject().apply {
            put("on", r.on); put("semis", r.semitones); put("semiMode", r.semitoneMode); put("factor", r.factor.toDouble())
        })
        root.put("tempo", _tempo.value.toDouble())
        root.put("limiter", _limiterMode.value)
        root.put("limiterTime", _limiterTime.value.toDouble())
        _granular.value.let { g ->
            root.put("granular", JSONObject().put("on", g.on).put("size", g.sizeMs.toDouble()).put("density", g.density.toDouble())
                .put("spray", g.sprayMs.toDouble()).put("scan", g.scan.toDouble()).put("pitch", g.pitch.toDouble())
                .put("pitchSpread", g.pitchSpread.toDouble()).put("stereo", g.stereo.toDouble())
                .put("reverse", g.reverse.toDouble()).put("mix", g.mix.toDouble()))
        }
        _scratch.value.let { root.put("scratch", JSONObject().put("on", it.on).put("fine", it.fine).put("fineSeconds", it.fineSeconds.toDouble()).put("inertia", it.inertia.toDouble()).put("inertiaRange", 2).put("smooth", it.smooth.toDouble())
            .put("stretch", it.stretch).put("stretchSpeed", it.stretchSpeed.toDouble()).put("stretchBack", it.stretchBack).put("stretchEngine", it.stretchEngine).put("stretchChain", it.stretchChain)) }
        _interval.value.let { root.put("interval", JSONObject().put("on", it.on).put("start", it.start.toDouble()).put("end", it.end.toDouble())) }
        root.put("lanes", JSONArray().apply {
            _lanes.value.forEach { t ->
                put(if (t == null) JSONObject.NULL else JSONObject().put("slot", t.slot).put("param", t.paramId).put("depth", t.depth.toDouble()))
            }
        })
        prefs.edit().putString("chain", root.toString()).apply()
    }

    fun restore() {
        val text = prefs.getString("chain", null)
        if (text == null) { NativeEngine.setTempo(120.0); return }
        try {
            val root = JSONObject(text)
            _tempo.value = root.optDouble("tempo", 120.0).toFloat()
            NativeEngine.setTempo(_tempo.value.toDouble())
            _limiterMode.value = root.optInt("limiter", 0).coerceIn(0, 2)
            runCatching { NativeEngine.setLimiterMode(_limiterMode.value) }
            _limiterTime.value = root.optDouble("limiterTime", LIMITER_TIME_DEFAULT.toDouble()).toFloat()
                .let { v -> if (v.isFinite()) v.coerceIn(LIMITER_TIME_MIN, LIMITER_TIME_MAX) else LIMITER_TIME_DEFAULT }
            runCatching { NativeEngine.setLimiterTime(_limiterTime.value) }
            root.optJSONObject("resample")?.let {
                _resample.value = ResampleState(
                    on = it.optBoolean("on"),
                    semitoneMode = it.optBoolean("semiMode"),
                    factor = it.optDouble("factor", 1.0).toFloat(),
                    semitones = it.optInt("semis"),
                )
                NativeEngine.setSpeed(_resample.value.effectiveFactor)
            }
            root.optJSONObject("granular")?.let {
                val d = GranularState()
                setGranular(GranularState(
                    on = it.optBoolean("on"), sizeMs = it.optDouble("size", d.sizeMs.toDouble()).toFloat(),
                    density = it.optDouble("density", d.density.toDouble()).toFloat(), sprayMs = it.optDouble("spray", d.sprayMs.toDouble()).toFloat(),
                    scan = it.optDouble("scan", 1.0).toFloat(), pitch = it.optDouble("pitch", 0.0).toFloat(),
                    pitchSpread = it.optDouble("pitchSpread", 0.0).toFloat(), stereo = it.optDouble("stereo", 0.5).toFloat(),
                    reverse = it.optDouble("reverse", 0.0).toFloat(), mix = it.optDouble("mix", 1.0).toFloat(),
                ))
            }
            root.optJSONObject("scratch")?.let {
                _scratch.value = ScratchState(
                    it.optBoolean("on") && !_granular.value.on, it.optBoolean("fine"),
                    it.optDouble("fineSeconds", 3.0).toFloat().let { v -> if (v.isFinite()) v.coerceIn(0.1f, 10f) else 3f },
                    it.optDouble("inertia", 0.0).toFloat().let { v -> if (v.isFinite()) v.coerceIn(0f, 1f) else 0f }
                        .let { v -> if (it.optInt("inertiaRange", 1) < 2) inertiaFromOld(v) else v },
                    it.optDouble("smooth", 0.0).toFloat().let { v -> if (v.isFinite()) v.coerceIn(0f, 2f) else 0f },
                    stretch = it.optBoolean("stretch"),
                    stretchSpeed = it.optDouble("stretchSpeed", 1.0).toFloat().let { v -> if (v.isFinite()) v.coerceIn(0.05f, 32f) else 1f },
                    stretchBack = it.optBoolean("stretchBack"),
                    stretchEngine = it.optInt("stretchEngine", 0).coerceIn(0, 1),
                    stretchChain = it.optBoolean("stretchChain", true),
                )
                applyScratch()
            }
            root.optJSONObject("interval")?.let {
                setInterval(IntervalState(it.optBoolean("on"), it.optDouble("start", 0.25).toFloat(), it.optDouble("end", 0.5).toFloat()))
            }
            val arr = root.optJSONArray("slots") ?: return
            for (i in 0 until minOf(NUM_SLOTS, arr.length())) {
                val o = arr.optJSONObject(i) ?: continue
                val m = FxCatalog.byType[o.optString("type")] ?: continue
                if (!NativeEngine.setSlot(i, m.typeId)) continue
                o.optString("custom").takeIf { it.isNotEmpty() }?.let { NativeEngine.setCustomState(i, it) }
                val vals = o.optJSONObject("values")
                if (vals != null)
                    for (p in m.params)
                        if (p.kind != ParamKind.BUTTON && vals.has(p.id))
                            NativeEngine.setParam(i, p.id, vals.getDouble(p.id).toFloat())
                val bypass = o.optBoolean("bypass")
                val parallel = o.optBoolean("parallel")
                if (m.typeId == "fx.trancegate")
                    NativeEngine.setParam(i, "steps", tranceGateSteps(NativeEngine.params(i).getOrElse(m.param("rate")?.index ?: 0) { 8f }.toInt()).toFloat())
                NativeEngine.setBypass(i, bypass)
                NativeEngine.setParallel(i, parallel)
                update(i, read(i, m, bypass, parallel))
            }
            root.optJSONArray("lanes")?.let { la ->
                _lanes.value = List(4) { k ->
                    la.optJSONObject(k)?.let { LaneTarget(it.optInt("slot"), it.optString("param"), it.optDouble("depth", 1.0).toFloat()) }
                }
                for (k in 0 until 4) applyLane(k)
            }
        } catch (_: Exception) {
        }
    }
}
