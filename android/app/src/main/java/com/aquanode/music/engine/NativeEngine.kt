package com.aquanode.music.engine

/**
 * The C++ engine (libaquanodemusic.so): JUCE decoding, the varispeed resampler,
 * the five-slot chain of Aquanode Modular effect modules and the AAudio output.
 * Every call is cheap and safe from the main thread.
 */
object NativeEngine {
    init {
        System.loadLibrary("aquanodemusic")
    }

    @JvmStatic external fun create()
    @JvmStatic external fun startStream(): Boolean
    @JvmStatic external fun stopStream()

    @JvmStatic external fun load(path: String, autoPlay: Boolean)
    /** 0 idle, 1 loading, 2 ready, 3 failed */
    @JvmStatic external fun loadState(): Int
    @JvmStatic external fun loadGeneration(): Int
    @JvmStatic external fun play()
    @JvmStatic external fun pause()
    @JvmStatic external fun isPlaying(): Boolean
    @JvmStatic external fun seek(seconds: Double)
    @JvmStatic external fun position(): Double
    @JvmStatic external fun duration(): Double
    @JvmStatic external fun setLoop(loop: Boolean)
    @JvmStatic external fun loopCount(): Int
    @JvmStatic external fun endCount(): Int
    @JvmStatic external fun setSpeed(factor: Double)
    @JvmStatic external fun setTempo(bpm: Double)
    @JvmStatic external fun setMasterBypass(bypass: Boolean)
    @JvmStatic external fun outputRate(): Double

    @JvmStatic external fun catalog(): String
    @JvmStatic external fun setSlot(slot: Int, typeId: String): Boolean
    @JvmStatic external fun slotType(slot: Int): String
    @JvmStatic external fun moveSlot(from: Int, to: Int)
    @JvmStatic external fun setBypass(slot: Int, bypass: Boolean)
    /** the slot's input passes on too (latency-compensated), the module's output added to it */
    @JvmStatic external fun setParallel(slot: Int, parallel: Boolean)
    @JvmStatic external fun setParam(slot: Int, id: String, value: Float)
    @JvmStatic external fun params(slot: Int): FloatArray
    @JvmStatic external fun pressButton(slot: Int, id: String)
    @JvmStatic external fun customState(slot: Int): String
    @JvmStatic external fun setCustomState(slot: Int, state: String)
    @JvmStatic external fun stampSineScale(slot: Int, scale: Int)
    /** what: 0 waveform samples, 1 periodogram, 2 reassigned spectrogram column, 3 plain spectrogram column (dB, log axis) */
    @JvmStatic external fun viewerData(slot: Int, what: Int, out: FloatArray): Int
    /** a periodogram (what 1) or `columns` spectrogram columns (what 2) of `points` each, loHz..hiHz on a log
     *  axis, a 2^order FFT; flags: 1 reassigned, 2 smooth. Returns the number of values written. */
    @JvmStatic external fun viewerSpectrum(slot: Int, what: Int, out: FloatArray, points: Int, loHz: Double, hiHz: Double,
                                           order: Int, flags: Int, columns: Int): Int

    /** the XY Filter's picture: [mode, bins, trace points, bins x (u, v, dB, gain), trace x (u, v)], u and v
     *  0..1 (v up); returns the number of values written */
    @JvmStatic external fun xyData(slot: Int, out: FloatArray): Int

    /** Scratch: a finger holds the song like a record (seconds into the song) */
    @JvmStatic external fun scratchBegin(seconds: Double)
    @JvmStatic external fun scratchMove(seconds: Double)
    @JvmStatic external fun scratchEnd()
    /** the song is still under the finger, or gliding on to where it was let go */
    @JvmStatic external fun isScratching(): Boolean
    /** 0: the glide is as fast as it needs; up to 1: a top speed (down to 0.5x) and a slower ease */
    @JvmStatic external fun setScratchInertia(amount: Float)
    /** Smooth: the scrub hears a slice of the song this long (0 .. 2 s), blended */
    @JvmStatic external fun setScratchSmooth(seconds: Float)
    /** Scratch's Stretch mode: the song plays on by itself at speed (0.05 .. 32) times its speed - after the
     *  Resample - at its own pitch, forwards or backwards; engine 0 the vocoder, 1 Rubber Band (R3) */
    @JvmStatic external fun setStretch(on: Boolean, speed: Double, backwards: Boolean, engine: Int)
    /** (Rubber Band) slower than 0.6x, a chain of two to four passes of about 0.71x each */
    @JvmStatic external fun setStretchChain(on: Boolean)
    /** the output's limiter (and the recorder's): 0 Smooth (turns the sound down ahead of a peak), 1 Classic
     *  (1.7.1's: clips the peaks at once, which crackles), 2 Off */
    @JvmStatic external fun setLimiterMode(mode: Int)
    /** Smooth's Time (ms, 1 - 5000): how long it takes to come back up */
    @JvmStatic external fun setLimiterTime(ms: Float)
    /** the piano Spectrogram's notes ahead: the playing song (and each one loaded after) read whole once more */
    @JvmStatic external fun setAhead(on: Boolean)
    /** MP3s opened with QuickMp3 (quick jumps) or JUCE's own reader, from the next song loaded */
    @JvmStatic external fun setQuickMp3(on: Boolean)
    /** how much of the song is read for it, 0..1 */
    @JvmStatic external fun aheadProgress(): Float
    /** count rows of the piano view at song times t0 + i * dt seconds, as heard at speed; out: count * points dB */
    @JvmStatic external fun aheadRows(out: FloatArray, points: Int, keyLo: Double, keyHi: Double, order: Int,
                                      t0: Double, dt: Double, count: Int, speed: Double): Int
    /** the playing song's bars: the audio thread keeps a copy of the output only while on */
    @JvmStatic external fun setMeter(on: Boolean)
    /** the output's level in four bands (dB, about -60 .. 0) into out[0..3]; false while off */
    @JvmStatic external fun meterBands(out: FloatArray): Boolean

    // Automation Lanes (slot 1): lane k drives knob `param` (descriptor index) of `slot`; slot -1: none
    @JvmStatic external fun setLaneTarget(lane: Int, slot: Int, param: Int, depth: Float)
    @JvmStatic external fun rollLane(slot: Int, lane: Int)
    @JvmStatic external fun lanePhase(slot: Int): Float
    @JvmStatic external fun lanePattern(slot: Int, lane: Int, out: FloatArray): Int

    // Record (slot 5): a FLAC file written as it records
    @JvmStatic external fun recordStart(path: String, maxSeconds: Double): Boolean
    @JvmStatic external fun recordStop()
    /** 0 idle, 1 recording, 2 finishing, 3 done (the file is ready), 4 failed */
    @JvmStatic external fun recordState(): Int
    @JvmStatic external fun recordSeconds(): Double
    @JvmStatic external fun recordAcknowledge()

    /** Loop Interval: [start, end) as fractions of the song; inside it the song goes round, outside it plays on */
    @JvmStatic external fun setInterval(on: Boolean, start: Double, end: Double)

    /** the Granulator at the playhead */
    @JvmStatic external fun setGranular(
        on: Boolean, sizeMs: Float, density: Float, sprayMs: Float, scan: Float, pitch: Float,
        pitchSpread: Float, stereo: Float, reverse: Float, mix: Float,
    )
}
