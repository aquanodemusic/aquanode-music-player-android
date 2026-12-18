// Aquanode Music - the playback engine.
//
// A decoder thread reads the file (JUCE's WAV / FLAC / MP3 readers) into a
// lock-free FIFO at the file's own rate. The audio callback pulls from it
// through a windowed-sinc resampler (the varispeed "Resample": reading the
// file faster or slower, pitch and tempo together, and the conversion to the
// output's rate in one step), then through up to five Aquanode Modular
// effect modules in series.
#pragma once

#include <JuceHeader.h>
#include "Modules/Core/ModuleCore.h"
#include "Modules/Shared/SafetyLimiter.h"
#include "SmoothLimiter.h"
#include "Granular.h"
#include "Scrub.h"
#include "Ahead.h"

#include <array>
#include <atomic>
#include <condition_variable>
#include <memory>
#include <mutex>
#include <thread>
#include <vector>

namespace RubberBand { class RubberBandStretcher; }

namespace aqm
{

constexpr int kNumSlots = 5;

//==============================================================================
// Single-producer single-consumer stereo frame FIFO.
class FrameFifo
{
public:
    explicit FrameFifo (int capacityPow2)
        : cap ((uint64_t) capacityPow2), mask ((uint64_t) capacityPow2 - 1),
          data ((size_t) capacityPow2 * 2, 0.0f) {}

    uint64_t written() const noexcept { return w.load (std::memory_order_acquire); }
    uint64_t readCount() const noexcept { return r.load (std::memory_order_acquire); }
    int available() const noexcept { return (int) (w.load (std::memory_order_acquire) - r.load (std::memory_order_acquire)); }
    int freeSpace() const noexcept { return (int) cap - available(); }

    void push (const float* l, const float* rr, int n) noexcept
    {
        auto pos = w.load (std::memory_order_relaxed);
        for (int i = 0; i < n; ++i, ++pos)
        {
            auto idx = (size_t) (pos & mask) * 2;
            data[idx] = l[i];
            data[idx + 1] = rr[i];
        }
        w.store (pos, std::memory_order_release);
    }

    // up to n frames; returns how many were read
    int pop (float* l, float* rr, int n) noexcept
    {
        auto pos = r.load (std::memory_order_relaxed);
        const int got = juce::jmin (n, (int) (w.load (std::memory_order_acquire) - pos));
        for (int i = 0; i < got; ++i, ++pos)
        {
            auto idx = (size_t) (pos & mask) * 2;
            l[i] = data[idx];
            rr[i] = data[idx + 1];
        }
        r.store (pos, std::memory_order_release);
        return got;
    }

    // only while neither side runs (both hold the engine's fifo lock)
    void clear() noexcept { w.store (0); r.store (0); }

private:
    const uint64_t cap, mask;
    std::vector<float> data;
    std::atomic<uint64_t> w { 0 }, r { 0 };
};

//==============================================================================
// Windowed-sinc resampler with a cutoff that follows the step (anti-aliased
// when reading faster than the output rate), Kaiser window, 16 zero crossings.
class SincResampler
{
public:
    SincResampler();
    void reset();

    // pull (float* l, float* r, int n) -> frames delivered (the rest is silence)
    template <typename Pull>
    void process (double step, float* outL, float* outR, int n, Pull&& pull);

private:
    static constexpr int kZeroX = 16;
    static constexpr int kTableRes = 256;
    static constexpr int kBuf = 1 << 15;
    std::vector<float> table;          // h(x), x in [0, kZeroX] with kTableRes steps per zero crossing
    std::vector<float> bufL, bufR;
    int filled { 0 };
    double pos { 0.0 };
    double currentStep { 1.0 };
    bool primed { false };

    inline float kernel (float x) const noexcept
    {
        x = std::abs (x);
        if (x >= (float) kZeroX) return 0.0f;
        const float fi = x * (float) kTableRes;
        const int i = (int) fi;
        const float f = fi - (float) i;
        return table[(size_t) i] + f * (table[(size_t) i + 1] - table[(size_t) i]);
    }
};

//==============================================================================
// The three viewer modules: a mono tap of what reaches them, analysed on request.
class Viewer
{
public:
    enum Kind { Waveform = 0, Periodogram, Spectrogram };
    explicit Viewer (Kind k) : kind (k) {}
    const Kind kind;

    static constexpr int kRing = 1 << 16;   // (the piano view reads up to 32768 at once, a little in the past)
    void push (float mono) noexcept
    {
        const int p = pos.load (std::memory_order_relaxed);
        ring[(size_t) p] = mono;
        pos.store ((p + 1) & (kRing - 1), std::memory_order_release);
    }
    int position() const noexcept { return pos.load (std::memory_order_acquire); }
    int lastRead { 0 };   // (UI thread) where the spectrogram's previous column ended
    void latest (float* out, int n) const noexcept { window (out, n, pos.load (std::memory_order_acquire)); }
    // the n samples before ring position end
    void window (float* out, int n, int end) const noexcept
    {
        for (int i = 0; i < n; ++i)
            out[i] = ring[(size_t) ((end - n + i) & (kRing - 1))];
    }

private:
    std::array<float, kRing> ring {};
    std::atomic<int> pos { 0 };
};

//==============================================================================
struct Unit
{
    juce::String typeId;
    std::unique_ptr<aquanode::SynthModule> mod;
    std::unique_ptr<Viewer> viewer;
    std::vector<aquanode::StereoFrame> in, out;
    int audioIn { 0 }, audioOut { 0 };
    std::atomic<bool> bypass { false };
    // parallel: the slot's input passes on as well (delayed by the module's latency), its output added
    std::atomic<bool> parallel { false };
    static constexpr int kDryRing = 1 << 15;
    std::vector<aquanode::StereoFrame> dry = std::vector<aquanode::StereoFrame> ((size_t) kDryRing, aquanode::StereoFrame { 0.0f, 0.0f });
    int dryPos { 0 }, latency { 0 };
    bool isLanes { false };     // Automation Lanes: its outputs drive knobs, the sound passes by
    bool feedAll { false };     // every audio input gets the sound (the Vocoder vocodes itself)

    // Glide (Graphic 7 EQ): a knob set from the screen does not jump there - the audio thread moves it
    // over about 15 ms, every 16 samples, so a dot dragged across the graph sweeps instead of crackling.
    // (The module itself is unchanged: it hears its knobs moving, as from a cable.)
    std::unique_ptr<std::atomic<float>[]> glideTarget;   // per knob; NaN: not gliding (set directly)
    std::vector<int> glideIndices;                       // the knobs that glide (rotary ones)
    std::vector<bool> glideLog;                          // ... and which of them move in octaves
    std::atomic<bool> gliding { false };
    juce::uint32 createdMs { 0 };                        // (restoring a chain right after loading: no glide)
};

//==============================================================================
// One spectrum of the newest samples onto maxN points, lo .. hi Hz on a log axis, in dB.
//  reassign: every bin's energy goes to its instantaneous frequency (frequency reassignment): sharp
//            spikes where the partials are.
//  hop > 0:  (with reassign) only what the time reassignment puts within half a hop of the window's
//            centre is kept, so a rolling display shows each event once and each partial as a thin line.
//  smooth:   where the points are finer than the FFT's bins, the curve runs round between the bins
//            (cubic) instead of in flat steps; reassigned energy is rounded off over neighbouring points.
struct SpectrumOptions
{
    double lo = 20.0, hi = 0.0;     // hi <= 0: Nyquist
    bool reassign = false, smooth = false;
    int hop = 0;
};
void spectrumColumn (const float* x, int order, double sampleRate, float* out, int maxN, const SpectrumOptions& o);

//==============================================================================
// The piano view: the newest (1 << maxOrder) samples x as spikes over the 88 keys (key 0 = A0, 27.5 Hz,
// key 87 = C8), maxN points evenly from keyLo to keyHi (fractional keys), in dB.
//  Only tones are shown: each spectral peak whose neighbouring bins agree on its frequency (a steady
//  partial, not noise) becomes one spike, at its reassigned frequency - between two keys when it is
//  between them - and as loud as the partial (its level read back through the window's own shape).
//  The lows are measured with longer windows than the highs (A0 and A#0 lie 1.6 Hz apart): below A2
//  maxOrder, then one order less every octave up to A4, whatever is above A4 with maxOrder - 3.
//  minOrder: the shortest window's; centred: every window centred on the middle of x (else all end with x)
void pianoColumn (const float* x, int maxOrder, double sampleRate, float* out, int maxN, double keyLo, double keyHi,
                  int minOrder = 11, bool centred = false);

//==============================================================================
// The song's audio around the scratching hand: blocks of the file decoded on demand (by the decoder
// thread), read by the audio thread. A block's slot is free for another only 128 blocks away.
struct ScratchCache
{
    static constexpr int kBlock = 8192, kSlots = 128;
    std::vector<float> data = std::vector<float> ((size_t) kBlock * kSlots * 2, 0.0f);
    std::array<std::atomic<int64_t>, kSlots> index;
    ScratchCache() { clear(); }
    void clear() { for (auto& i : index) i.store (-1); }
    // one stereo frame of the file (silence where it isn't decoded yet)
    // between the frames (cubic)
    inline void at (double pos, float& l, float& r) const noexcept
    {
        const auto i0 = (int64_t) std::floor (pos);
        const float t = (float) (pos - (double) i0);
        float xl[4], xr[4];
        const int64_t b = (i0 - 1) / kBlock;
        if (i0 >= 1 && (i0 + 2) / kBlock == b)
        {
            // all four in one block: one look at its index
            const auto slot = (size_t) (b % kSlots);
            if (index[slot].load (std::memory_order_acquire) != b) { l = r = 0.0f; return; }
            const float* d = data.data() + (slot * (size_t) kBlock + (size_t) (i0 - 1 - b * kBlock)) * 2;
            for (int k = 0; k < 4; ++k) { xl[k] = d[2 * k]; xr[k] = d[2 * k + 1]; }
        }
        else
            for (int k = 0; k < 4; ++k) frame (i0 - 1 + k, xl[k], xr[k]);
        auto herm = [t] (const float* x)
        {
            const float c1 = 0.5f * (x[2] - x[0]);
            const float c2 = x[0] - 2.5f * x[1] + 2.0f * x[2] - 0.5f * x[3];
            const float c3 = 0.5f * (x[3] - x[0]) + 1.5f * (x[1] - x[2]);
            return ((c3 * t + c2) * t + c1) * t + x[1];
        };
        l = herm (xl);
        r = herm (xr);
    }

    inline void frame (int64_t f, float& l, float& r) const noexcept
    {
        if (f < 0) { l = r = 0.0f; return; }
        const int64_t b = f / kBlock;
        const auto slot = (size_t) (b % kSlots);
        if (index[slot].load (std::memory_order_acquire) != b) { l = r = 0.0f; return; }
        const auto at = (slot * (size_t) kBlock + (size_t) (f - b * kBlock)) * 2;
        l = data[at]; r = data[at + 1];
    }
};

class Engine
{
public:
    Engine();
    ~Engine();

    // --- output side --------------------------------------------------------
    void prepare (double outputSampleRate);          // (re)start at the output's rate
    double getOutputRate() const { return outRate.load(); }
    // the audio callback: n stereo frames
    void render (float* outL, float* outR, int n);

    // --- transport ------------------------------------------------------------
    void load (const juce::String& path, bool autoPlay);
    int  getLoadState() const { return loadState.load(); }   // 0 idle, 1 loading, 2 ready, 3 failed
    int  getLoadGeneration() const { return loadGen.load(); }
    void play()  { playing.store (true); }
    void pause() { autoPlayOnReady.store (false); playing.store (false); }
    bool isPlaying() const { return playing.load(); }
    void seek (double seconds);
    double getPosition() const;
    double getDuration() const;
    void setLoop (bool shouldLoop) { loop.store (shouldLoop); }
    int  getLoopCount() const  { return loopCount.load(); }   // times the song started over by itself
    int  getEndCount() const   { return endCount.load(); }    // times a song ended (not looping)
    // (tests) the decoder has fallen behind: an offline renderer waits for it
    bool starving() const { return loadState.load() == 2 && ! eof.load() && fifo.available() < 16384; }

    // varispeed: the factor the file is read faster (> 1) or slower
    void setSpeed (double factor) { speed.store (juce::jlimit (0.25, 4.0, factor)); }
    void setTempo (double bpm);
    void setMasterBypass (bool b) { masterBypass.store (b); }
    // Loop Interval: inside [start, end) of the song (fractions) it plays round and round;
    // outside it, the song plays on as usual until it reaches the interval
    void setInterval (bool on, double start, double end);
    // the Granulator at the playhead (sizes in ms, density in grains/s, scan/stereo/reverse/mix 0..1+)
    void setGranular (bool on, float sizeMs, float density, float sprayMs, float scan, float pitch,
                      float pitchSpread, float stereo, float reverse, float mix);
    // Scratch (LiveScrub): a finger on the playhead. The song glides after the finger (a moment behind
    // it, faster the further it has to go), heard at its own pitch whatever the speed, and where it has
    // caught up it holds still: a spectral freeze. Let go: the scrub ends at once and the song plays
    // on (or stays paused) from where it is heard.
    void scratchBegin (double seconds);    // the finger lands: the song starts gliding there
    void scratchMove (double seconds);     // where the finger is now
    void scratchEnd();
    bool isScratching() const { return scratchOn.load(); }
    // Inertia 0..1: 0 glides as fast as it needs to (and jumps what lies over 8 s away); above it the
    // glide gets a top speed (32x down to 0.05x) and eases in and out more slowly, never jumping
    void setScratchInertia (float amount) { scratchInertia.store (juce::jlimit (0.0f, 1.0f, amount)); }
    // Smooth 0..2 s: the scrub (and its freeze) hears a slice of the song that long, blended (Scrub.h)
    void setScratchSmooth (float seconds) { scratchSmooth.store (juce::jlimit (0.0f, 2.0f, seconds)); }
    // Scratch's Stretch mode: the song plays on by itself at speedX (0.05 .. 32) times its speed, forwards
    // or backwards, at its own pitch. The Resample comes first: what is stretched is the resampled song
    // (its pitch, and its tempo times speedX). The playhead goes on by itself; a jump (seek) goes there.
    // engine 0: the phase vocoder of Scratch (Scrub.h, with its Stretch care), 1: Rubber Band's R3
    // stretcher (backwards it is fed the song reversed). Off: the song plays on plainly from where it is.
    void setStretch (bool on, double speedX, bool backwards, int engine);
    // (Rubber Band) slower than 0.6x, a chain of two to four passes of about 0.71x each (rbPassesFor)
    void setStretchChain (bool on) { stretchChain.store (on); }
    static constexpr int kStretchChunkForChain = 4096;   // (= kStretchChunk: the most fed or taken at once)
    // how many passes a stretch to sx takes (Chain on): one from 0.6x up; slower, each pass between 0.6x and
    // 0.9x and as near 0.71x as that allows, four at most (slower than 0.13x, four a little slower than 0.6x).
    // `now`: the passes running, kept while they still fit (no landing again for a knob moving a hair)
    static int rbPassesFor (double sx, int now);
    // the output's limiter (and the recorder's): 0 Smooth (SmoothLimiter.h), 1 Classic (1.7.1's), 2 Off;
    // and Smooth's Time (ms): how long it takes to come back up
    void setLimiterMode (int mode) { gLimiterMode.store (juce::jlimit (0, 2, mode)); }
    void setLimiterTime (float ms)
    {
        gLimiterTimeMs.store (std::isfinite (ms) ? juce::jlimit (SmoothLimiter::kMinTimeMs, SmoothLimiter::kMaxTimeMs, ms)
                                                 : SmoothLimiter::kDefaultTimeMs);
    }
    bool isStretchOn() const { return stretchOn.load(); }

    // --- the chain ----------------------------------------------------------------
    bool setSlot (int slot, const juce::String& typeId);       // empty: unload
    juce::String getSlotType (int slot);
    void moveSlot (int from, int to);
    void setBypass (int slot, bool b);
    void setParallel (int slot, bool b);
    void setParam (int slot, const juce::String& id, float value);
    std::vector<float> getParams (int slot);                  // in descriptor order
    void pressButton (int slot, const juce::String& id);
    juce::String getCustomState (int slot);
    void setCustomState (int slot, const juce::String& state);
    void stampSineScale (int slot, int scaleIndex);
    // viewers: fills out, returns the number of values
    int viewerData (int slot, int what, float* out, int maxN);
    // a periodogram (what 1) or `columns` spectrogram columns (what 2), each maxN points from loHz to
    // hiHz, a 2^order FFT; flags: 1 reassigned, 2 smooth. Returns the number of values written.
    int viewerSpectrum (int slot, int what, float* out, int maxN, double loHz, double hiHz, int order, int flags, int columns);
    // the XY Filter's picture now (XYViewer.h: mode, bins, trace points, the points, the trace)
    int xyData (int slot, float* out, int maxN);

    // Automation Lanes (slot 1): lane k drives the knob paramIndex of slot (-1: none), depth 0..1
    void setLaneTarget (int lane, int slot, int paramIndex, float depth);
    void rollLane (int slot, int lane);
    int lanePattern (int slot, int lane, float* out, int n);
    float lanePhase (int slot);

    // Record (slot 5)
    bool recordStart (const juce::String& path, double maxSeconds);
    void recordStop();
    int recordState();
    double recordSeconds();
    void recordAcknowledge();
    // the loudest sample before the output's limit since the last call (tests)
    float takePeak() { return peakSeen.exchange (0.0f); }

    // the playing song's bars in the list: the output's level in four bands. Only while the bars are on
    // does the audio thread keep its last samples (a copy, after everything: the sound is not touched);
    // the bands are worked out when the screen asks, on the screen's thread.
    void setMeterOn (bool on) { meterOn.store (on); }

    // the piano Spectrogram's notes ahead: the playing song read once more, whole (Ahead.h); on, every
    // song loaded is read so
    void setAhead (bool on);
    // MP3s opened with QuickMp3 (quick jumps) or JUCE's own reader: from the next song loaded
    void setQuickMp3 (bool on) { quickMp3.store (on); }
    float aheadProgress() const { return ahead.progress(); }
    int aheadRows (float* out, int maxN, double keyLo, double keyHi, int maxOrder, double t0, double dt, int count, double speed)
        { return ahead.rows (out, maxN, keyLo, keyHi, maxOrder, t0, dt, count, speed); }
    bool meterBands (float* out4);

    static juce::String catalogJson();

private:
    void decoderLoop();
    void flushLocked (int64_t startFrame);
    std::unique_ptr<Unit> makeUnit (const juce::String& typeId, double sr);
    void prepareUnit (Unit& u, double sr);

    juce::AudioFormatManager formats;
    // the same with QuickMp3 (QuickMp3.h) for MP3: quick, sample-exact jumps; which one a song is opened
    // with: quickMp3 (Effects > MP3), at its loading. warmMp3: its frames still to be scanned once (decoder thread).
    juce::AudioFormatManager quickFormats;
    std::atomic<bool> quickMp3 { true };
    bool warmMp3 { false };

    // decoder side
    std::thread decoder;
    std::atomic<bool> running { true };
    std::mutex cmdMutex;
    std::condition_variable cmdCv;
    juce::String pendingPath;
    bool pendingLoad { false };
    int64_t pendingSeek { -1 };
    std::unique_ptr<juce::AudioFormatReader> reader;   // decoder thread only
    int64_t readerPos { 0 };
    std::atomic<bool> eof { false };

    // shared
    FrameFifo fifo { 1 << 19 };
    std::mutex fifoMutex;                    // audio: try_lock per block; decoder: on flush
    std::atomic<double> fileRate { 44100.0 };
    std::atomic<int64_t> fileLength { 0 };
    std::atomic<int> loadState { 0 }, loadGen { 0 };
    std::atomic<bool> autoPlayOnReady { false };
    // where the decoder jumped: the fifo index the jump lands at, the file frame it went to, and
    // whether the song started over (Repeat: counted as a play) or the Loop Interval came round
    std::array<std::atomic<uint64_t>, 64> markers {};
    std::array<std::atomic<int64_t>, 64> markerBase {};
    std::array<std::atomic<bool>, 64> markerIsInterval {};
    std::atomic<int> markW { 0 }, markR { 0 };
    void pushMarker (int64_t base, bool interval);
    // the Loop Interval: fractions of the song
    std::atomic<bool> intervalOn { false };
    std::atomic<double> intervalStart { 0.25 }, intervalEnd { 0.5 };
    std::atomic<int64_t> readerPosShared { 0 };
    int decoderLookahead() const;

    // scratch
    ScratchCache scratch;
    LiveScrub scrub;                                                    // (audio thread, prepared under fifoMutex)
    std::atomic<bool> scratchOn { false }, scratchLanded { false }, awaitingSeek { false };
    std::atomic<double> scratchTarget { 0.0 }, scratchHead { 0.0 };   // file frames
    std::atomic<double> scratchStartVel { 0.0 };
    std::atomic<float> scratchInertia { 0.0f }, scratchSmooth { 0.0f };
    double sPos { 0.0 }, sVel { 0.0 };                                  // (audio thread)
    float declick { 1.0f };                                             // (audio thread) the source fading in
    bool wasScratching { false };
    void fillScratchBlocks();
    void renderScratch (float* outL, float* outR, int n);

    // Stretch (Scratch's third mode)
    std::atomic<bool> stretchOn { false }, stretchBack { false }, stretchLand { false };
    std::atomic<double> stretchSpeed { 1.0 };
    std::atomic<int> stretchEngine { 0 };
    std::atomic<bool> stretchChain { true };         // (Rubber Band) slow stretches as a chain of passes
    std::atomic<int64_t> stretchSeekTo { -1 };       // a jump to land at (file frames)
    std::atomic<double> stretchRead { 0.0 };         // where the audio thread reads (for the decoder)
    static constexpr int kStretchChunk = 4096;       // (Rubber Band) the most fed or taken at once
    LiveScrub stretchVoc;                            // (audio thread, prepared under fifoMutex) 8 frames overlapping
    std::unique_ptr<RubberBand::RubberBandStretcher> rubber;   // (audio thread, made under fifoMutex)
    // (Rubber Band, chained) slower than 0.6x, two to four passes, each fed the sound of the one before, on a
    // thread of their own (four are more than an audio callback can take; one pass stays as it was, above,
    // on the audio thread). The passes are made when first wanted, on that thread. What they made waits in
    // rbRing, in blocks that each say where the song is heard at their end; the audio thread takes it from
    // there. A landing goes to the thread as a request (rbReq odd while it is written, even when done);
    // blocks made for an older one are dropped
    static constexpr int kRbPasses = 4;
    struct RbBlock
    {
        static constexpr int kLen = 128;
        float l[kLen] {}, r[kLen] {};
        int len { 0 };
        uint32_t gen { 0 };
        double heard { 0.0 };
        bool looped { false }, ended { false };
    };
    static constexpr uint32_t kRbRing = 64, kRbAhead = 32;    // (32 blocks ahead: 85 ms at 48 kHz)
    std::vector<RbBlock> rbRing = std::vector<RbBlock> (kRbRing);
    std::atomic<uint32_t> rbWrite { 0 }, rbRead { 0 }, rbReq { 0 };
    std::atomic<double> rbReqAt { 0.0 };
    std::atomic<int> rbReqDir { 1 }, rbReqPasses { 2 };
    std::atomic<bool> rbReqOn { false }, rbRun { false };
    std::thread rbThread;
    // (audio thread) the landing it waits for, its passes (1: the one above), how far into the oldest block,
    // no block yet, the chain's thread asked to work
    uint32_t rbPosted { 0 };
    int rbPassesPosted { 1 }, rbBlockPos { 0 };
    bool rbWaiting { false }, rbChainOn { false };
    // (the chain's thread)
    std::array<std::unique_ptr<RubberBand::RubberBandStretcher>, kRbPasses> rbChain;
    double rbChainRate { 48000.0 };   // (the rate they are made for: set while the thread is stopped)
    uint32_t rbGenNow { 0 };
    bool rbActive { false }, rbcInputEnded { false };
    int rbcPasses { 2 }, rbcDir { 1 };
    double rbcIn { 0.0 }, rbcHeard { 0.0 }, rbcPitch { 0.0 };
    int64_t rbcPadLeft { 0 };
    std::array<int64_t, kRbPasses> rbcDiscard {};
    std::array<double, kRbPasses> rbcRatio {};
    std::array<std::vector<float>, kRbPasses> rbcFeedL, rbcFeedR;
    std::vector<float> rbcTmpL, rbcTmpR;
    void rbPost (bool on, double at, int dir, int passes);
    void rbRest() { if (rbChainOn) { rbPost (false, 0.0, 1, 2); rbChainOn = false; } }
    void rbThreadLoop();
    void rbLand (double at, int dir, int passes);
    bool rbMakeBlock (RbBlock& b);
    void rbStart();
    void rbStop();
    // (audio thread)
    bool stretchPending { true }, wasStretching { false };
    int stretchRunning { -1 }, stretchDirNow { 1 };
    double stretchLandAt { 0.0 }, tHead { 0.0 }, tHeard { 0.0 }, rbIn { 0.0 }, rbRatio { 0.0 }, rbPitch { 0.0 };
    double stretchLead { 0.0 };   // (vocoder) how far an attack let through at its own speed put the song ahead
    int64_t rbDiscard { 0 }, rbPadLeft { 0 };
    bool rbInputEnded { false }, stretchAtEnd { false };
    std::array<double, 16> headHist {};
    int headHistPos { 0 };
    std::vector<float> rbInL, rbInR, rbOutL, rbOutR;
    // the path the song takes from pos, delta frames on (sign: the direction), with the Loop Interval,
    // Repeat and the song's ends as when it plays: looped (Repeat began it again), ended (it ran out)
    struct StretchPath
    {
        double len { 0.0 }, ls { 0.0 }, le { 0.0 };
        bool interval { false }, repeat { false };
        bool inside (double p) const { return interval && p >= ls && p < le; }
    };
    StretchPath stretchPath() const;
    bool rbFill (int k, int need, const StretchPath& sp);   // (the chain's thread)
    static double stepPath (const StretchPath& sp, double pos, double delta, bool& looped, bool& ended);
    bool stretchCacheReady (double pos) const;
    void fillStretchBlocks (int& loaded);
    void prepareStretch (double sr);
    void landStretch (double at, int engine, int dir, double pitch, double sx);
    void renderStretch (float* outL, float* outR, int n);

    // audio side (under fifoMutex)
    SincResampler resampler;
    GranularSettings granSet;
    GranularSource granular { granSet };
    std::atomic<bool> resetGranular { true };
    std::atomic<bool> resetResampler { true };
    uint64_t consumed { 0 }, segStart { 0 };
    int64_t segBase { 0 };
    std::atomic<int64_t> posFrames { 0 };

    std::atomic<double> outRate { 48000.0 };
    std::atomic<bool> playing { false }, loop { true }, masterBypass { false };
    std::atomic<double> speed { 1.0 }, tempo { 120.0 };
    std::atomic<int> loopCount { 0 }, endCount { 0 };
    float fade { 0.0f };
    std::vector<float> tmpL, tmpR;

    // chain
    std::mutex chainMutex;                   // audio: try_lock per block; UI: around swaps
    std::mutex uiMutex;                      // serialises every call from the app
    std::array<std::unique_ptr<Unit>, kNumSlots> slots;

    struct LaneTarget { std::atomic<int> slot { -1 }, param { -1 }; std::atomic<float> depth { 1.0f }; };
    std::array<LaneTarget, 4> laneTargets;
    void clearAllModsLocked();
    std::atomic<float> peakSeen { 0.0f };
    static constexpr int kMeterRing = 2048;
    std::array<float, kMeterRing> meterRing {};
    std::atomic<int> meterPos { 0 };
    std::atomic<bool> meterOn { false };
    SongAhead ahead;
    std::atomic<bool> aheadOn { false };
    juce::String currentPath;   // (the song last loaded; message thread)
    void stepGlides (Unit& u);
    float laneSmooth[4] {};                  // (audio thread) the lanes, rounded off a little more
    SmoothLimiter limiter;                   // the output never passes 0.95, never clipped; below it, nothing at all (SmoothLimiter.h)
    aquanode::SafetyLimiter classicLimiter;  // (Limiter: Classic) 1.7.1's: at once, sample by sample
    int limiterNow { -1 };                   // (audio thread) the mode last used
};

} // namespace aqm
