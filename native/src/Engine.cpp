#include "Engine.h"
#include "QuickMp3.h"
#include "Catalog.h"
#include "AppModules.h"
#include "LanesAccess.h"
#include "PluginModule.h"
#include "Modules/Effects/Spectral/SineRetunerModule.h"
#include "rubberband/RubberBandStretcher.h"
#if JUCE_ANDROID
 #include <sys/resource.h>
#endif
#include "XYViewer.h"

namespace aqm
{
using namespace aquanode;

//==============================================================================
// SincResampler
//==============================================================================
static double besselI0 (double x)
{
    double sum = 1.0, term = 1.0;
    for (int k = 1; k < 50; ++k)
    {
        term *= (x / (2.0 * k)) * (x / (2.0 * k));
        sum += term;
        if (term < 1e-12 * sum) break;
    }
    return sum;
}

SincResampler::SincResampler()
    : table ((size_t) (kZeroX * kTableRes + 2), 0.0f), bufL (kBuf, 0.0f), bufR (kBuf, 0.0f)
{
    const double beta = 8.6;
    const double i0b = besselI0 (beta);
    for (int i = 0; i <= kZeroX * kTableRes; ++i)
    {
        const double x = (double) i / (double) kTableRes;
        const double sinc = x == 0.0 ? 1.0 : std::sin (juce::MathConstants<double>::pi * x) / (juce::MathConstants<double>::pi * x);
        const double r = x / (double) kZeroX;
        const double w = r >= 1.0 ? 0.0 : besselI0 (beta * std::sqrt (1.0 - r * r)) / i0b;
        table[(size_t) i] = (float) (sinc * w);
    }
    table[(size_t) kZeroX * kTableRes + 1] = 0.0f;
}

void SincResampler::reset()
{
    filled = 0;
    pos = 0.0;
    primed = false;
}

template <typename Pull>
void SincResampler::process (double step, float* outL, float* outR, int n, Pull&& pull)
{
    constexpr int kPad = 600;   // history kept to the left of pos (>= the widest kernel)
    if (! primed)
    {
        std::fill (bufL.begin(), bufL.begin() + kPad, 0.0f);
        std::fill (bufR.begin(), bufR.begin() + kPad, 0.0f);
        filled = kPad;
        pos = (double) kPad;
        primed = true;
        currentStep = step;
    }

    const double startStep = currentStep;
    for (int i = 0; i < n; ++i)
    {
        double s = startStep + (step - startStep) * (double) (i + 1) / (double) n;
        if (std::abs (s - 1.0) < 1e-9) s = 1.0;
        const bool unity = s == 1.0;
        const float fc = unity ? 1.0f : (float) (0.97 * juce::jmin (1.0, 1.0 / s));
        const int hw = (int) std::ceil ((double) kZeroX / fc) + 1;

        const int c = (int) pos;
        const int need = c + hw + 2;
        if (need > filled)
        {
            if (need + 4096 > kBuf)
            {
                // compact: keep kPad frames of history before pos
                const int shift = c - kPad;
                if (shift > 0)
                {
                    std::memmove (bufL.data(), bufL.data() + shift, sizeof (float) * (size_t) (filled - shift));
                    std::memmove (bufR.data(), bufR.data() + shift, sizeof (float) * (size_t) (filled - shift));
                    filled -= shift;
                    pos -= (double) shift;
                }
            }
            const int c2 = (int) pos;
            const int need2 = c2 + hw + 2;
            const int want = juce::jmin (kBuf - filled, need2 - filled + 256);
            const int got = pull (bufL.data() + filled, bufR.data() + filled, want);
            if (got < need2 - filled)
            {
                // nothing more (end of the song, or the decoder fell behind): silence
                const int pad = juce::jmin (kBuf - filled, need2 - filled) - got;
                std::fill (bufL.begin() + filled + got, bufL.begin() + filled + got + pad, 0.0f);
                std::fill (bufR.begin() + filled + got, bufR.begin() + filled + got + pad, 0.0f);
                filled += got + pad;
            }
            else
                filled += got;
        }

        const int ci = (int) pos;
        const float frac = (float) (pos - (double) ci);
        if (unity && frac == 0.0f)
        {
            outL[i] = bufL[(size_t) ci];
            outR[i] = bufR[(size_t) ci];
        }
        else
        {
            float sl = 0.0f, sr = 0.0f, ws = 0.0f;
            for (int k = ci - hw; k <= ci + hw; ++k)
            {
                const float w = kernel (((float) (k - ci) - frac) * fc);
                sl += w * bufL[(size_t) k];
                sr += w * bufR[(size_t) k];
                ws += w;
            }
            const float g = ws > 1.0e-6f ? 1.0f / ws : 0.0f;
            outL[i] = sl * g;
            outR[i] = sr * g;
        }
        pos += s;
    }
    currentStep = step;
}

//==============================================================================
// Engine
//==============================================================================
Engine::Engine()
{
    formats.registerFormat (new juce::WavAudioFormat(), true);
    formats.registerFormat (new juce::FlacAudioFormat(), false);
   #if JUCE_USE_MP3AUDIOFORMAT
    formats.registerFormat (new juce::MP3AudioFormat(), false);
   #endif
    quickFormats.registerFormat (new juce::WavAudioFormat(), true);
    quickFormats.registerFormat (new juce::FlacAudioFormat(), false);
    quickFormats.registerFormat (new quickmp3::QuickMp3Format(), false);
    tmpL.resize (8192);
    tmpR.resize (8192);
    scrub.prepare (48000.0);
    // (the output prepares the engine only for another rate than this: at 48 kHz Stretch and the limiters
    // start from here)
    prepareStretch (48000.0);
    limiter.prepare (48000.0);
    classicLimiter.prepare (48000.0);
    decoder = std::thread ([this] { decoderLoop(); });
    rbStart();
}

Engine::~Engine()
{
    rbStop();
    running.store (false);
    cmdCv.notify_all();
    if (decoder.joinable())
        decoder.join();
}

void Engine::prepare (double sr)
{
    std::lock_guard<std::mutex> ui (uiMutex);
    {
        std::lock_guard<std::mutex> lk (chainMutex);
        outRate.store (sr);
        limiter.prepare (sr);
        classicLimiter.prepare (sr);
        for (auto& s : slots)
            if (s != nullptr)
                prepareUnit (*s, sr);
    }
    rbStop();   // (the chain made again for this rate when next wanted: its thread stopped meanwhile)
    {
        std::lock_guard<std::mutex> lk (fifoMutex);
        scrub.prepare (sr);
        prepareStretch (sr);
    }
    rbStart();
    resetResampler.store (true);
}

void Engine::prepareUnit (Unit& u, double sr)
{
    if (u.mod == nullptr) return;
    u.mod->prepare (sr);
    u.mod->reset();
    HostTransport t;
    t.hasBpm = true;
    t.bpm = tempo.load();
    t.isPlaying = true;
    u.mod->setHostTransport (t);
    u.mod->setTempo (tempo.load());
}

void Engine::setTempo (double bpm)
{
    bpm = juce::jlimit (20.0, 300.0, bpm);
    tempo.store (bpm);
    std::lock_guard<std::mutex> ui (uiMutex);
    std::lock_guard<std::mutex> lk (chainMutex);
    for (auto& s : slots)
        if (s != nullptr && s->mod != nullptr)
        {
            HostTransport t;
            t.hasBpm = true; t.bpm = bpm; t.isPlaying = true;
            s->mod->setHostTransport (t);
            s->mod->setTempo (bpm);
        }
}

//==============================================================================
void Engine::load (const juce::String& path, bool autoPlay)
{
    scratchOn.store (false);
    awaitingSeek.store (false);
    stretchSeekTo.store (0);   // (Stretch: the new song from its start)
    stretchRead.store (0.0);
    loadState.store (1);
    playing.store (false);
    autoPlayOnReady.store (autoPlay);
    currentPath = path;
    if (aheadOn.load()) ahead.want (path);
    {
        std::lock_guard<std::mutex> lk (cmdMutex);
        pendingPath = path;
        pendingLoad = true;
        pendingSeek = -1;
    }
    cmdCv.notify_all();
}

void Engine::setAhead (bool on)
{
    aheadOn.store (on);
    if (on) ahead.want (currentPath); else ahead.stop();
}

void Engine::seek (double seconds)
{
    const auto frame = (int64_t) juce::jmax (0.0, seconds * fileRate.load());
    posFrames.store (frame);
    // (Stretch) it lands there
    stretchSeekTo.store (juce::jmin (frame, juce::jmax ((int64_t) 0, fileLength.load() - 1)));
    stretchRead.store ((double) frame);
    {
        std::lock_guard<std::mutex> lk (cmdMutex);
        pendingSeek = frame;
    }
    cmdCv.notify_all();
}

double Engine::getPosition() const
{
    const double r = fileRate.load();
    return r > 0 ? (double) posFrames.load() / r : 0.0;
}

double Engine::getDuration() const
{
    const double r = fileRate.load();
    return r > 0 ? (double) fileLength.load() / r : 0.0;
}

void Engine::pushMarker (int64_t base, bool interval)
{
    const int w = markW.load();
    if (w - markR.load() >= (int) markers.size()) return;
    const auto slot = (size_t) (w % (int) markers.size());
    markers[slot].store (fifo.written());
    markerBase[slot].store (base);
    markerIsInterval[slot].store (interval);
    markW.store (w + 1);
}

int Engine::decoderLookahead() const
{
    // about 1.5 s of the file: plenty against hiccups, short enough that a changed Loop Interval
    // reaches the ears within moments
    return juce::jlimit (8192, (1 << 19) - 8192, (int) (fileRate.load() * 1.5));
}

void Engine::setInterval (bool on, double start, double end)
{
    start = juce::jlimit (0.0, 1.0, start);
    end = juce::jlimit (start, 1.0, end);
    const bool was = intervalOn.load();
    const double oldEnd = intervalEnd.load();
    intervalStart.store (start);
    intervalEnd.store (end);
    intervalOn.store (on);
    // the decoder already read past the (new) end while the song plays inside it, or a jump back
    // is still queued for an interval just switched off: read again from here
    const double len = (double) fileLength.load();
    if (stretchOn.load()) return;   // (Stretch reads the song itself: it follows the interval as it is)
    if (! on && was && len > 0 && loadState.load() == 2 && markR.load() != markW.load())
        seek ((double) posFrames.load() / juce::jmax (1.0, fileRate.load()));
    if (on && len > 0 && loadState.load() == 2)
    {
        const double pos = (double) posFrames.load();
        const bool insideNow = pos >= start * len && pos < end * len;
        const double readAt = (double) readerPosShared.load();
        if (insideNow && (readAt > end * len || readAt < pos || ! was || oldEnd != end))
            seek (pos / juce::jmax (1.0, fileRate.load()));
    }
}

void Engine::setGranular (bool on, float sizeMs, float density, float sprayMs, float scan, float pitch,
                          float pitchSpread, float stereo, float reverse, float mix)
{
    granSet.sizeMs.store (sizeMs);
    granSet.density.store (density);
    granSet.sprayMs.store (sprayMs);
    granSet.scan.store (scan);
    granSet.pitch.store (pitch);
    granSet.pitchSpread.store (pitchSpread);
    granSet.stereo.store (stereo);
    granSet.reverse.store (reverse);
    granSet.mix.store (mix);
    granSet.on.store (on);
}

//==============================================================================
// Scratch
//==============================================================================
void Engine::scratchBegin (double seconds)
{
    if (loadState.load() != 2) return;
    const double len = (double) fileLength.load();
    const double f = juce::jlimit (0.0, juce::jmax (0.0, len - 1.0), seconds * fileRate.load());
    scratchTarget.store (f);
    if (! scratchOn.load())
    {
        // the glide starts where the song is, at the speed it was playing
        scratchHead.store ((double) posFrames.load());
        scratchStartVel.store (playing.load() ? speed.load() * fileRate.load() / juce::jmax (1.0, outRate.load()) : 0.0);
        scratchLanded.store (true);
        scratchOn.store (true);
    }
    cmdCv.notify_all();
}

void Engine::scratchMove (double seconds)
{
    const double len = (double) fileLength.load();
    scratchTarget.store (juce::jlimit (0.0, juce::jmax (0.0, len - 1.0), seconds * fileRate.load()));
    cmdCv.notify_all();
}

void Engine::scratchEnd()
{
    if (! scratchOn.load()) return;
    // let go: the scrub ends at once, and the song plays on (or stays paused) from where it is heard
    awaitingSeek.store (true);
    scratchOn.store (false);
    seek (scratchHead.load() / juce::jmax (1.0, fileRate.load()));
}

// (decoder thread) the blocks around the hand and where it is heading, nearest first, a few at a time
void Engine::fillScratchBlocks()
{
    constexpr int64_t B = ScratchCache::kBlock;
    const int64_t len = reader->lengthInSamples;
    const int64_t blocks = (len + B - 1) / B;
    const int64_t head = (int64_t) scratchHead.load() / B, tgt = (int64_t) scratchTarget.load() / B;
    const int reach = (int) juce::jlimit ((int64_t) 4, (int64_t) 24, (int64_t) (fileRate.load() * 1.5) / B + 2);
    juce::AudioBuffer<float> buf (2, (int) B);
    int loaded = 0;
    auto want = [&] (int64_t b)
    {
        if (b < 0 || b >= blocks || loaded >= 4) return;
        const auto slot = (size_t) (b % ScratchCache::kSlots);
        if (scratch.index[slot].load (std::memory_order_acquire) == b) return;
        scratch.index[slot].store (-1, std::memory_order_release);
        const int n = (int) juce::jmin (B, len - b * B);
        buf.clear();
        reader->read (&buf, 0, n, b * B, true, true);
        if (reader->numChannels == 1) buf.copyFrom (1, 0, buf, 0, 0, n);
        float* d = scratch.data.data() + slot * (size_t) B * 2;
        const float* l = buf.getReadPointer (0);
        const float* r = buf.getReadPointer (1);
        for (int i = 0; i < (int) B; ++i)
        {
            d[2 * i]     = i < n ? l[i] : 0.0f;
            d[2 * i + 1] = i < n ? r[i] : 0.0f;
        }
        scratch.index[slot].store (b, std::memory_order_release);
        ++loaded;
    };
    want (tgt);
    want (head);
    for (int k = 1; k <= reach && loaded < 4; ++k)
    {
        want (head + k);
        want (head - k);
        if (k <= reach / 2) { want (tgt + k); want (tgt - k); }
    }
}

// (audio thread) the song gliding after the finger, through the phase vocoder (LiveScrub): heard at
// its own pitch at any speed, and frozen where it has caught up
void Engine::renderScratch (float* outL, float* outR, int n)
{
    const double sr = juce::jmax (8000.0, outRate.load()), fr = juce::jmax (1.0, fileRate.load());
    const double len = (double) fileLength.load();
    const double ratio = fr / sr;                    // file frames per output sample at the normal speed
    if (scratchLanded.exchange (false))
    {
        sPos = scratchHead.load();
        sVel = scratchStartVel.load();
        scrub.land();
    }
    const double hop = scrub.hopSize();
    const double tau = 0.3 * sr;                     // the glide: about a third of the way each 0.12 s
    // Inertia: a top speed (32x at 0, down to 0.05x at 1, evenly in octaves) and a slower ease in and out
    const double inertia = (double) scratchInertia.load (std::memory_order_relaxed);
    const double octaves = inertia * std::log2 (32.0 / 0.05);           // (as many octaves down as before per 0.5x step)
    const double aV = 1.0 - std::exp (-hop / ((0.06 + 0.5 * octaves / 6.0) * sr));
    const double vMax = 32.0 * std::pow (0.05 / 32.0, inertia) * ratio;
    const double vMin = juce::jmin (0.08, 0.5 * vMax / ratio) * ratio;   // and it does arrive
    const double maxLag = inertia > 0.0 ? 1.0e18 : 8.0 * fr;             // without inertia, further than 8 s: it jumps the rest
    auto next = [&]() -> double
    {
        const double target = juce::jlimit (0.0, juce::jmax (0.0, len - 1.0), scratchTarget.load (std::memory_order_relaxed));
        double dist = target - sPos;
        if (std::abs (dist) > maxLag) { sPos = target - std::copysign (maxLag, dist); dist = target - sPos; }
        double desired = dist / tau;
        if (std::abs (desired) < vMin) desired = std::copysign (vMin, dist);
        desired = juce::jlimit (-vMax, vMax, desired);
        sVel += (desired - sVel) * aV;
        const double step = sVel * hop;
        if (std::abs (dist) < 0.5 || (dist > 0.0) != (dist - step > 0.0))
        {
            // there: it holds still, frozen, until the finger moves on
            sPos = target;
            sVel = 0.0;
        }
        else
            sPos = juce::jlimit (0.0, juce::jmax (0.0, len - 1.0), sPos + step);
        scratchHead.store (sPos, std::memory_order_relaxed);
        return sPos;
    };
    // the Resample's pitch stays on while scrubbing: each frame is read at its speed (the time is the finger's)
    const double pitch = juce::jlimit (0.25, 4.0, speed.load());
    scrub.setSmooth ((double) scratchSmooth.load (std::memory_order_relaxed));
    scrub.render (outL, outR, n, ratio * pitch, [this] (double f, float& l, float& r) { scratch.at (f, l, r); }, next);
    posFrames.store ((int64_t) sPos);
}

//==============================================================================
// Stretch (Scratch's third mode): the song plays on by itself at a set speed, at its own pitch
//==============================================================================
// (under fifoMutex, or before the decoder runs) the vocoder with eight frames overlapping, and Rubber
// Band's R3 stretcher (live, never a thread of its own; its pitch carries the Resample and the file's rate
// to the output's). Its channels together (as mid and side): apart, R3 lets left and right drift apart in
// phase and level, together it keeps the stereo (closely down to 0.5x, a little looser slower still)
void Engine::prepareStretch (double sr)
{
    stretchVoc.prepare (sr, 8);
    using RBS = RubberBand::RubberBandStretcher;
    rubber = std::make_unique<RBS> ((size_t) sr, 2, RBS::OptionProcessRealTime | RBS::OptionEngineFiner
                                                   | RBS::OptionChannelsTogether | RBS::OptionThreadingNever
                                                   | RBS::OptionPitchHighConsistency);
    rubber->setMaxProcessSize ((size_t) kStretchChunk);
    for (auto* v : { &rbInL, &rbInR, &rbOutL, &rbOutR })
        v->assign ((size_t) kStretchChunk, 0.0f);
    rbRatio = rbPitch = 0.0;
    stretchPending = true;
    stretchRunning = -1;
    // (the chain: made again at this rate when next wanted; its thread is stopped now, or not started)
    for (auto& c : rbChain) c.reset();
    rbChainRate = sr;
}

void Engine::setStretch (bool on, double speedX, bool backwards, int engine)
{
    stretchSpeed.store (juce::jlimit (0.05, 32.0, speedX));
    stretchBack.store (backwards);
    stretchEngine.store (juce::jlimit (0, 1, engine));
    const bool was = stretchOn.exchange (on);
    if (on && ! was)
    {
        // it goes on from where the song is (a jump from before, made playing plainly, is long done)
        stretchSeekTo.store (-1);
        stretchRead.store ((double) posFrames.load());
        stretchLand.store (true);
        cmdCv.notify_all();
    }
    else if (! on && was && loadState.load() == 2)
    {
        // back to plain playing, from where it is heard (quiet until the decoder is there)
        awaitingSeek.store (true);
        seek ((double) posFrames.load() / juce::jmax (1.0, fileRate.load()));
    }
}

Engine::StretchPath Engine::stretchPath() const
{
    StretchPath sp;
    sp.len = (double) fileLength.load();
    sp.ls = std::floor (intervalStart.load() * sp.len);
    sp.le = juce::jmin (sp.len, std::floor (intervalEnd.load() * sp.len));
    // (as the decoder has it: an interval shorter than 20 ms is none)
    sp.interval = intervalOn.load() && sp.le - sp.ls >= 0.02 * fileRate.load();
    sp.repeat = loop.load();
    return sp;
}

// Inside the Loop Interval the song goes round it (forwards from its end to its start, backwards from
// its start to its end); outside it the song plays on into it. Forwards past the song's end: Repeat
// begins it again, else it has ended. Backwards past the start: on from the end.
double Engine::stepPath (const StretchPath& sp, double pos, double delta, bool& looped, bool& ended)
{
    const double len = sp.len;
    if (len < 2.0) return 0.0;
    double p = pos + delta;
    if (delta >= 0.0)
    {
        if (sp.inside (pos) && p >= sp.le)
            p = sp.ls + std::fmod (p - sp.le, sp.le - sp.ls);
        else if (p >= len)
        {
            if (sp.repeat) { p = std::fmod (p - len, len); looped = true; }
            else { p = len - 1.0; ended = true; }
        }
    }
    else
    {
        if (sp.inside (pos) && p < sp.ls)
            p = sp.le - std::fmod (sp.ls - p, sp.le - sp.ls);
        else if (p < 0.0)
            p = len - std::fmod (-p, len);
        if (p >= len) p = len - 1.0;
    }
    return p;
}

// (audio thread) the song around pos is in the cache: Stretch may start there
bool Engine::stretchCacheReady (double pos) const
{
    const double len = (double) fileLength.load();
    auto has = [&] (double p)
    {
        const auto f = (int64_t) juce::jlimit (0.0, juce::jmax (0.0, len - 1.0), p);
        const int64_t b = f / ScratchCache::kBlock;
        return scratch.index[(size_t) (b % ScratchCache::kSlots)].load (std::memory_order_acquire) == b;
    };
    return has (pos) && has (pos - 12000.0) && has (pos + 12000.0);
}

// (decoder thread) the blocks Stretch reads: around where it reads now, then on along its way (through
// the Loop Interval and round the song's ends), nearest first, a few at a time. Those on the way never
// push out one around where it reads.
void Engine::fillStretchBlocks (int& loaded)
{
    constexpr int64_t B = ScratchCache::kBlock;
    const int64_t len = reader->lengthInSamples;
    const int64_t blocks = (len + B - 1) / B;
    const auto sp = stretchPath();
    const int dir = stretchBack.load() ? -1 : 1;
    const double pitch = juce::jlimit (0.25, 4.0, speed.load());
    const double perSecond = stretchSpeed.load() * pitch * fileRate.load();
    const double head = juce::jlimit (0.0, (double) juce::jmax ((int64_t) 0, len - 1), stretchRead.load());
    const int64_t hb = (int64_t) head / B;
    // ahead: about 1.5 s of listening (3 .. 48 blocks: the cache holds 128); around: the frames, and
    // Smooth's slice
    const int ahead = (int) juce::jlimit ((int64_t) 3, (int64_t) 48, (int64_t) (perSecond * 1.5 / (double) B) + 3);
    const double slice = 0.5 * scratchSmooth.load() * outRate.load() * pitch * fileRate.load() / juce::jmax (1.0, outRate.load());
    const int around = (int) juce::jlimit ((int64_t) 2, (int64_t) 30, (int64_t) (slice / (double) B) + 2);
    juce::AudioBuffer<float> buf (2, (int) B);
    loaded = 0;
    auto want = [&] (int64_t b, bool onTheWay)
    {
        if (b < 0 || b >= blocks || loaded >= 6) return;
        const auto slot = (size_t) (b % ScratchCache::kSlots);
        const int64_t had = scratch.index[slot].load (std::memory_order_acquire);
        if (had == b) return;
        if (onTheWay && had >= 0 && std::abs (had - hb) <= around + 1) return;
        scratch.index[slot].store (-1, std::memory_order_release);
        const int n = (int) juce::jmin (B, len - b * B);
        buf.clear();
        reader->read (&buf, 0, n, b * B, true, true);
        if (reader->numChannels == 1) buf.copyFrom (1, 0, buf, 0, 0, n);
        float* d = scratch.data.data() + slot * (size_t) B * 2;
        const float* l = buf.getReadPointer (0);
        const float* r = buf.getReadPointer (1);
        for (int i = 0; i < (int) B; ++i)
        {
            d[2 * i]     = i < n ? l[i] : 0.0f;
            d[2 * i + 1] = i < n ? r[i] : 0.0f;
        }
        scratch.index[slot].store (b, std::memory_order_release);
        ++loaded;
    };
    want (hb, false);
    for (int k = 1; k <= around && loaded < 6; ++k)
    {
        want (hb + dir * k, false);
        want (hb - dir * k, false);
    }
    double p = head;
    for (int k = 1; k <= ahead && loaded < 6; ++k)
    {
        bool looped = false, ended = false;
        p = stepPath (sp, p, dir * (double) B, looped, ended);
        if (ended) break;
        const int64_t b = (int64_t) p / B;
        want (b, true);
        want (b - dir, true);
    }
}

int Engine::rbPassesFor (double sx, int now)
{
    auto pass = [sx] (int k) { return std::pow (sx, 1.0 / (double) k); };
    auto off = [&] (int k) { return std::abs (std::log (pass (k) / 0.7071)); };
    auto fits = [&] (int k, double slack) { return pass (k) >= 0.6 - slack && pass (k) <= 0.9 + slack; };
    if (sx >= 0.6) return now == 2 && sx < 0.62 ? 2 : 1;
    int best = 0;
    for (int k = 2; k <= kRbPasses; ++k)
        if (fits (k, 0.0) && (best == 0 || off (k) < off (best))) best = k;
    if (best == 0) return kRbPasses;   // (slower than 0.6x four times)
    // (the passes running stay while they fit and are not much further from 0.71x)
    if (now >= 2 && now <= kRbPasses && now != best && fits (now, 0.02) && off (now) < off (best) + 0.06) return now;
    return best;
}

// (the chain's thread) one pass of the chain, as the one pass is made
static std::unique_ptr<RubberBand::RubberBandStretcher> makeChainPass (double sr)
{
    using RBS = RubberBand::RubberBandStretcher;
    auto c = std::make_unique<RBS> ((size_t) sr, 2, RBS::OptionProcessRealTime | RBS::OptionEngineFiner
                                                   | RBS::OptionChannelsTogether | RBS::OptionThreadingNever
                                                   | RBS::OptionPitchHighConsistency);
    c->setMaxProcessSize ((size_t) Engine::kStretchChunkForChain);
    return c;
}

// (audio thread) a landing for the chain's thread (or its rest: on false)
void Engine::rbPost (bool on, double at, int dir, int passes)
{
    const uint32_t g = rbReq.load (std::memory_order_relaxed);   // (only the audio thread writes it)
    rbReq.store (g + 1, std::memory_order_relaxed);
    std::atomic_thread_fence (std::memory_order_release);
    rbReqOn.store (on, std::memory_order_relaxed);
    rbReqAt.store (at, std::memory_order_relaxed);
    rbReqDir.store (dir, std::memory_order_relaxed);
    rbReqPasses.store (passes, std::memory_order_relaxed);
    rbReq.store (g + 2, std::memory_order_release);
    rbPosted = g + 2;
    rbBlockPos = 0;
}

void Engine::rbStart()
{
    rbGenNow = rbReq.load();   // (what was asked before is landed again by the audio thread)
    rbActive = false;
    rbRun.store (true);
    rbThread = std::thread ([this] { rbThreadLoop(); });
}

void Engine::rbStop()
{
    rbRun.store (false);
    if (rbThread.joinable())
        rbThread.join();
}

void Engine::rbThreadLoop()
{
   #if JUCE_ANDROID
    setpriority (PRIO_PROCESS, 0, -16);   // (as Android's audio threads; where it is not allowed, as it was)
   #endif
    while (rbRun.load (std::memory_order_relaxed))
    {
        const uint32_t g = rbReq.load (std::memory_order_acquire);
        if ((g & 1u) == 0 && g != rbGenNow)
        {
            const bool on = rbReqOn.load (std::memory_order_relaxed);
            const double at = rbReqAt.load (std::memory_order_relaxed);
            const int dir = rbReqDir.load (std::memory_order_relaxed), passes = rbReqPasses.load (std::memory_order_relaxed);
            std::atomic_thread_fence (std::memory_order_acquire);
            if (rbReq.load (std::memory_order_relaxed) != g) continue;   // (written again meanwhile)
            rbGenNow = g;
            rbActive = on;
            if (on) rbLand (at, dir, passes);
            continue;
        }
        if (! rbActive)
        {
            // (made ahead, one a round, while Rubber Band is chosen with Chain on: the first chained landing quick)
            if (stretchOn.load (std::memory_order_relaxed) && stretchEngine.load (std::memory_order_relaxed) == 1
                && stretchChain.load (std::memory_order_relaxed))
                for (auto& c : rbChain)
                    if (c == nullptr) { c = makeChainPass (rbChainRate); break; }
            std::this_thread::sleep_for (std::chrono::milliseconds (2));
            continue;
        }
        const uint32_t w = rbWrite.load (std::memory_order_relaxed);
        if (w - rbRead.load (std::memory_order_acquire) >= kRbAhead) { std::this_thread::sleep_for (std::chrono::milliseconds (1)); continue; }
        auto& b = rbRing[(size_t) (w % kRbRing)];
        if (! rbMakeBlock (b)) { std::this_thread::sleep_for (std::chrono::milliseconds (1)); continue; }
        b.gen = rbGenNow;
        rbWrite.store (w + 1, std::memory_order_release);
        if (b.ended) rbActive = false;
    }
}

// (the chain's thread) the chain starts at `at`: every pass stretches as much (its own speed `each`), the
// first also carrying the Resample and the file's rate to the output's. Each pass is fed the one before's
// sound from before `at` as its start pad: the first so much earlier that every pass after it gets its
// pad; each drops its own start delay - so what is heard is at `at` at once
void Engine::rbLand (double at, int dir, int passes)
{
    const double sr = rbChainRate, fr = juce::jmax (1.0, fileRate.load());
    const double pitch = juce::jlimit (0.25, 4.0, speed.load());
    const double sx = juce::jlimit (0.05, 32.0, stretchSpeed.load (std::memory_order_relaxed));
    rbcPasses = juce::jlimit (2, kRbPasses, passes);
    rbcDir = dir;
    rbcHeard = at;
    if (rbcTmpL.empty())
    {
        for (auto* v : { &rbcTmpL, &rbcTmpR }) v->assign ((size_t) kStretchChunk, 0.0f);
        for (int k = 0; k < kRbPasses; ++k)
        {
            rbcFeedL[(size_t) k].assign ((size_t) kStretchChunk, 0.0f);
            rbcFeedR[(size_t) k].assign ((size_t) kStretchChunk, 0.0f);
        }
    }
    const double each = std::pow (sx, 1.0 / (double) rbcPasses);
    rbcPitch = pitch * fr / sr;
    for (int k = 0; k < rbcPasses; ++k)
    {
        auto& c = rbChain[(size_t) k];
        if (c == nullptr) c = makeChainPass (sr);
        c->reset();
        rbcRatio[(size_t) k] = k == 0 ? sr / (fr * pitch * each) : 1.0 / each;
        c->setTimeRatio (rbcRatio[(size_t) k]);
        c->setPitchScale (k == 0 ? rbcPitch : 1.0);
        rbcDiscard[(size_t) k] = (int64_t) c->getStartDelay();
    }
    // the start pads, from the last pass back: each pass's input before `at`
    double lead = 0.0;
    for (int k = rbcPasses - 1; k >= 0; --k)
        lead = (double) rbChain[(size_t) k]->getPreferredStartPad() + (k == rbcPasses - 1 ? 0.0 : lead / rbcRatio[(size_t) k]);
    rbcPadLeft = (int64_t) std::lround (lead);
    rbcIn = at - (double) (dir * rbcPadLeft);
    rbcInputEnded = false;
    stretchRead.store (rbcIn, std::memory_order_relaxed);
}

// (the chain's thread) pass k with `need` samples ready, its start delay dropped first: the first pass fed
// the song (backwards: reversed) at the file's rate, one frame a sample, each next pass the sound of the one
// before. False when it can't (the guard)
bool Engine::rbFill (int k, int need, const StretchPath& sp)
{
    auto& rb = *rbChain[(size_t) k];
    float* tmpPtr[2] = { rbcTmpL.data(), rbcTmpR.data() };
    float* inPtr[2] = { rbcFeedL[(size_t) k].data(), rbcFeedR[(size_t) k].data() };
    auto& discard = rbcDiscard[(size_t) k];
    for (int guard = 0; guard < 400; ++guard)
    {
        const int avail = rb.available();
        if (avail < 0) return false;
        if (discard > 0 && avail > 0)
        {
            const int d = (int) juce::jmin ((int64_t) avail, discard, (int64_t) kStretchChunk);
            rb.retrieve (tmpPtr, (size_t) d);
            discard -= d;
            continue;
        }
        if (discard <= 0 && avail >= need) return true;
        const int m = (int) juce::jlimit ((size_t) 64, (size_t) kStretchChunk, rb.getSamplesRequired());
        if (k == 0)
        {
            for (int i = 0; i < m; ++i)
            {
                float l = 0.0f, r = 0.0f;
                if (! rbcInputEnded && rbcIn >= 0.0 && rbcIn < sp.len)
                    scratch.frame ((int64_t) rbcIn, l, r);
                inPtr[0][i] = l;
                inPtr[1][i] = r;
                if (rbcPadLeft > 0) { rbcIn += rbcDir; --rbcPadLeft; }
                else if (! rbcInputEnded)
                {
                    bool lp = false, en = false;
                    rbcIn = stepPath (sp, rbcIn, (double) rbcDir, lp, en);
                    if (en) rbcInputEnded = true;
                }
            }
        }
        else
        {
            if (! rbFill (k - 1, m, sp)) return false;
            rbChain[(size_t) (k - 1)]->retrieve (inPtr, (size_t) m);
        }
        rb.process (inPtr, (size_t) m, false);
    }
    return false;
}

// (the chain's thread) one block more from the chain's last pass, and where the song is heard at its end;
// false when there is none yet
bool Engine::rbMakeBlock (RbBlock& b)
{
    const double sr = rbChainRate, fr = juce::jmax (1.0, fileRate.load());
    const double pitch = juce::jlimit (0.25, 4.0, speed.load());
    const double sx = juce::jlimit (0.05, 32.0, stretchSpeed.load (std::memory_order_relaxed));
    const auto sp = stretchPath();
    if (sp.len < 2.0) return false;
    const double each = std::pow (sx, 1.0 / (double) rbcPasses), wantPitch = pitch * fr / sr;
    for (int k = 0; k < rbcPasses; ++k)
    {
        const double want = k == 0 ? sr / (fr * pitch * each) : 1.0 / each;
        if (want != rbcRatio[(size_t) k]) { rbChain[(size_t) k]->setTimeRatio (want); rbcRatio[(size_t) k] = want; }
    }
    if (wantPitch != rbcPitch) { rbChain[0]->setPitchScale (wantPitch); rbcPitch = wantPitch; }
    const int last = rbcPasses - 1;
    rbFill (last, RbBlock::kLen, sp);
    stretchRead.store (rbcIn, std::memory_order_relaxed);
    const int avail = rbChain[(size_t) last]->available();
    if (rbcDiscard[(size_t) last] > 0 || avail <= 0) return false;
    float* out[2] = { b.l, b.r };
    const int got = (int) rbChain[(size_t) last]->retrieve (out, (size_t) juce::jmin (RbBlock::kLen, avail));
    if (got <= 0) return false;
    bool looped = false, ended = false;
    rbcHeard = stepPath (sp, rbcHeard, (double) rbcDir * sx * pitch * (fr / sr) * (double) got, looped, ended);
    b.len = got;
    b.heard = rbcHeard;
    b.looped = looped;
    b.ended = ended;
    return true;
}

// (audio thread) Stretch starts at `at`: the vocoder from nothing, Rubber Band fed the song just before
// it (behind it, the way it goes) and its first samples, its start delay, dropped - so what is heard is
// at `at` at once
void Engine::landStretch (double at, int engine, int dir, double pitch, double sx)
{
    tHead = tHeard = at;
    stretchLead = 0.0;
    headHist.fill (at);
    headHistPos = 0;
    stretchRunning = engine;
    stretchDirNow = dir;
    stretchAtEnd = false;
    if (engine == 0)
    {
        stretchVoc.restart();
        rbRest();
    }
    else if ((rbPassesPosted = stretchChain.load (std::memory_order_relaxed) ? rbPassesFor (sx, rbPassesPosted) : 1) > 1)
    {
        // chained: on its thread, from `at`; heard from its first block
        rbPost (true, at, dir, rbPassesPosted);
        rbChainOn = true;
        rbWaiting = true;
    }
    else
    {
        rbRest();
        const double sr = juce::jmax (8000.0, outRate.load()), fr = juce::jmax (1.0, fileRate.load());
        rubber->reset();
        rbRatio = sr / (fr * sx * pitch);
        rbPitch = pitch * fr / sr;
        rubber->setTimeRatio (rbRatio);
        rubber->setPitchScale (rbPitch);
        rbPadLeft = (int64_t) rubber->getPreferredStartPad();
        rbDiscard = (int64_t) rubber->getStartDelay();
        rbIn = at - (double) (dir * rbPadLeft);
        rbInputEnded = false;
    }
    declick = 0.0f;
}

void Engine::renderStretch (float* outL, float* outR, int n)
{
    const double sr = juce::jmax (8000.0, outRate.load()), fr = juce::jmax (1.0, fileRate.load());
    const double ratio = fr / sr;                    // file frames per output sample at the normal speed
    const double pitch = juce::jlimit (0.25, 4.0, speed.load());   // the Resample, before
    const double sx = juce::jlimit (0.05, 32.0, stretchSpeed.load (std::memory_order_relaxed));
    const int dir = stretchBack.load (std::memory_order_relaxed) ? -1 : 1;
    // Rubber Band hands over to the vocoder above 8x the song's speed (R3 that fast needs more than a phone
    // has to give; the two sound alike there), and takes over again below 7x
    const double tempo = sx * pitch;
    int engine = stretchEngine.load (std::memory_order_relaxed);
    if (engine == 1 && (tempo > 8.0 || (stretchRunning == 0 && tempo > 7.0))) engine = 0;
    const auto sp = stretchPath();
    auto quiet = [&]
    {
        std::fill (outL, outL + n, 0.0f);
        std::fill (outR, outR + n, 0.0f);
    };
    if (sp.len < 2.0 || rubber == nullptr) { quiet(); return; }
    // (Rubber Band) the passes this speed takes: another count lands again where it is heard
    const int passesWanted = engine == 1 && stretchChain.load (std::memory_order_relaxed) ? rbPassesFor (sx, rbPassesPosted) : 1;

    // where it starts again: a jump; or from where it is heard, when it starts at all, another engine
    // takes over, or Rubber Band turns round
    const int64_t jump = stretchSeekTo.exchange (-1);
    const bool landAgain = stretchLand.exchange (false);
    if (jump >= 0)
    {
        stretchPending = true;
        stretchLandAt = juce::jlimit (0.0, sp.len - 1.0, (double) jump);
    }
    else if (! wasStretching || landAgain || engine != stretchRunning
             || (engine == 1 && (dir != stretchDirNow || passesWanted != rbPassesPosted)))
    {
        // (while it waits for the decoder, posFrames already says where it will start)
        stretchPending = true;
        stretchLandAt = juce::jlimit (0.0, sp.len - 1.0, (double) posFrames.load());
    }
    wasStretching = true;
    if (stretchPending)
    {
        stretchRead.store (stretchLandAt);
        if (! stretchCacheReady (stretchLandAt))
        {
            // (the decoder is reading it in)
            quiet();
            posFrames.store ((int64_t) stretchLandAt);
            return;
        }
        landStretch (stretchLandAt, engine, dir, pitch, sx);
        stretchPending = false;
    }
    if (stretchAtEnd)
    {
        // ran out (no Repeat): played again, it ends again (as the plain way does)
        quiet();
        if (playing.load()) { playing.store (false); endCount.fetch_add (1); }
        return;
    }

    bool looped = false, ended = false;
    if (engine == 0)
    {
        // the vocoder: one frame each hop, read where the song is now, the song moving on by speed x
        // stretch; each frame read at the Resample's speed (its pitch)
        const double slow = sx * pitch * ratio * (double) stretchVoc.hopSize();
        const double unity = pitch * ratio * (double) stretchVoc.hopSize();   // the (resampled) song's own speed
        stretchVoc.setSmooth ((double) scratchSmooth.load (std::memory_order_relaxed));
        // the slower, the looser the noise's phases: not at all from 0.9x up, fully from 0.3x down
        stretchVoc.setStretchCare (true, (float) juce::jlimit (0.0, 1.0, (0.9 - sx) / 0.6));
        bool insideNow = sp.inside (tHead);
        auto frameAt = [&] (double f, float& l, float& r)
        {
            // round the Loop Interval's seam, and round the song's ends the way it goes
            if (insideNow)
            {
                const double span = sp.le - sp.ls;
                if (f >= sp.le) f -= span;
                else if (f < sp.ls) f += span;
            }
            else if (dir < 0 && f < 0.0) f += sp.len;
            else if (dir > 0 && sp.repeat && f >= sp.len) f -= sp.len;
            scratch.at (f, l, r);
        };
        auto next = [&]() -> double
        {
            const double now = tHead;
            insideNow = sp.inside (now);
            headHist[(size_t) headHistPos] = now;
            headHistPos = (headHistPos + 1) & 15;
            // an attack passes at the song's own speed (one hit, not a flam); the time it got ahead is
            // made up after it, a little slower than the speed set, so the playhead keeps its pace
            double step = slow;
            if (sx < 0.9 && stretchVoc.passingAttack()) { step = unity; stretchLead += unity - slow; }
            else if (stretchLead > 0.0)
            {
                const double cut = juce::jmin (stretchLead, 0.75 * slow);
                step = slow - cut;
                stretchLead -= cut;
            }
            stretchVoc.setAttackRoom (stretchLead < 0.5 * stretchVoc.frameSize() * pitch * ratio);
            if (! ended)
                tHead = stepPath (sp, tHead, (double) dir * step, looped, ended);
            return now;
        };
        stretchVoc.render (outL, outR, n, ratio * pitch, frameAt, next);
        // heard now: the frame centred on now was read overlap / 2 hops ago
        tHeard = headHist[(size_t) ((headHistPos - 1 - stretchVoc.overlapFactor() / 2) & 15)];
        stretchRead.store (tHead, std::memory_order_relaxed);
    }
    else if (rbPassesPosted > 1)
    {
        // Rubber Band, chained: its thread made the sound ahead; taken from there, heard where each block
        // says (until the first, where it landed)
        int filled = 0;
        while (filled < n)
        {
            const uint32_t r = rbRead.load (std::memory_order_relaxed);
            if (r == rbWrite.load (std::memory_order_acquire)) break;
            const auto& b = rbRing[(size_t) (r % kRbRing)];
            if (b.gen != rbPosted) { rbRead.store (r + 1, std::memory_order_release); rbBlockPos = 0; continue; }
            const int take = juce::jmin (n - filled, b.len - rbBlockPos);
            std::copy (b.l + rbBlockPos, b.l + rbBlockPos + take, outL + filled);
            std::copy (b.r + rbBlockPos, b.r + rbBlockPos + take, outR + filled);
            filled += take;
            rbBlockPos += take;
            if (rbBlockPos >= b.len)
            {
                tHeard = b.heard;
                looped = looped || b.looped;
                const bool end = b.ended;
                rbRead.store (r + 1, std::memory_order_release);
                rbBlockPos = 0;
                if (end) { ended = true; break; }
            }
        }
        for (int i = filled; i < n; ++i) { outL[i] = 0.0f; outR[i] = 0.0f; }
        // (it fades in from its first sound, not from the landing)
        if (rbWaiting) { if (filled > 0) rbWaiting = false; else declick = 0.0f; }
    }
    else
    {
        // Rubber Band: fed the song (backwards: reversed) at the file's rate, one frame a sample; its
        // time ratio makes the tempo speed x stretch, its pitch the Resample's (and the file's rate the
        // output's)
        const double wantRatio = sr / (fr * sx * pitch), wantPitch = pitch * fr / sr;
        if (wantRatio != rbRatio) { rubber->setTimeRatio (wantRatio); rbRatio = wantRatio; }
        if (wantPitch != rbPitch) { rubber->setPitchScale (wantPitch); rbPitch = wantPitch; }
        float* inPtr[2] = { rbInL.data(), rbInR.data() };
        float* tmpPtr[2] = { rbOutL.data(), rbOutR.data() };
        int guard = 0;
        while (guard++ < 400)
        {
            const int avail = rubber->available();
            if (avail < 0) break;
            if (rbDiscard > 0 && avail > 0)
            {
                const int d = (int) juce::jmin ((int64_t) avail, rbDiscard, (int64_t) kStretchChunk);
                rubber->retrieve (tmpPtr, (size_t) d);
                rbDiscard -= d;
                continue;
            }
            if (rbDiscard <= 0 && avail >= n) break;
            const int m = (int) juce::jlimit ((size_t) 64, (size_t) kStretchChunk, rubber->getSamplesRequired());
            for (int i = 0; i < m; ++i)
            {
                float l = 0.0f, r = 0.0f;
                if (! rbInputEnded && rbIn >= 0.0 && rbIn < sp.len)
                    scratch.frame ((int64_t) rbIn, l, r);
                rbInL[(size_t) i] = l;
                rbInR[(size_t) i] = r;
                if (rbPadLeft > 0) { rbIn += dir; --rbPadLeft; }
                else if (! rbInputEnded)
                {
                    bool lp = false, en = false;
                    rbIn = stepPath (sp, rbIn, (double) dir, lp, en);
                    if (en) rbInputEnded = true;
                }
            }
            rubber->process (inPtr, (size_t) m, false);
        }
        const int avail = juce::jmax (0, rubber->available());
        const int got = rbDiscard > 0 ? 0 : (int) rubber->retrieve (std::array<float*, 2> { outL, outR }.data(), (size_t) juce::jmin (n, avail));
        for (int i = got; i < n; ++i) { outL[i] = 0.0f; outR[i] = 0.0f; }
        // heard now: on by what was heard
        tHeard = stepPath (sp, tHeard, (double) dir * sx * pitch * ratio * (double) n, looped, ended);
        stretchRead.store (rbIn, std::memory_order_relaxed);
    }
    if (looped) loopCount.fetch_add (1);
    if (ended)
    {
        stretchAtEnd = true;
        playing.store (false);
        endCount.fetch_add (1);
    }
    posFrames.store ((int64_t) tHeard);
}

void Engine::flushLocked (int64_t startFrame)
{
    fifo.clear();
    markW.store (0);
    markR.store (0);
    consumed = 0;
    segStart = 0;
    segBase = startFrame;
    posFrames.store (startFrame);
    resetResampler.store (true);
    resetGranular.store (true);
}

void Engine::decoderLoop()
{
    constexpr int kChunk = 4096;
    juce::AudioBuffer<float> buf (2, kChunk), leadIn (2, kChunk);
    int stretchLoaded = 1;   // (Stretch) blocks read last time round: none, and it rests a little longer

    while (running.load())
    {
        juce::String path;
        bool doLoad = false;
        int64_t seekTo = -1;
        {
            std::unique_lock<std::mutex> lk (cmdMutex);
            const bool scratching = scratchOn.load() && reader != nullptr;
            const bool stretching = stretchOn.load() && reader != nullptr;
            const bool wantsFill = reader != nullptr && ! eof.load() && fifo.freeSpace() >= kChunk
                                   && fifo.available() < decoderLookahead();
            if (scratching)
                cmdCv.wait_for (lk, std::chrono::milliseconds (2),
                                [this] { return pendingLoad || pendingSeek >= 0 || ! running.load(); });
            else if (stretching)
                cmdCv.wait_for (lk, std::chrono::milliseconds (stretchLoaded > 0 ? 1 : 8),
                                [this] { return pendingLoad || pendingSeek >= 0 || ! running.load(); });
            else if (! wantsFill)
                cmdCv.wait_for (lk, std::chrono::milliseconds (15),
                                [this] { return pendingLoad || pendingSeek >= 0 || ! running.load(); });
            if (pendingLoad) { doLoad = true; path = pendingPath; pendingLoad = false; }
            if (pendingSeek >= 0) { seekTo = pendingSeek; pendingSeek = -1; }
        }
        if (! running.load()) break;

        if (doLoad)
        {
            reader.reset();
            scratch.clear();
            const juce::File f (path);
            std::unique_ptr<juce::AudioFormatReader> r;
            auto& fm = quickMp3.load() ? quickFormats : formats;   // (Effects > MP3)
            if (f.existsAsFile())
            {
                r.reset (fm.createReaderFor (f));
                if (r == nullptr)   // no extension to go by (a /proc/self/fd/ path): let every format try
                    if (auto in = f.createInputStream())
                        r.reset (fm.createReaderFor (std::unique_ptr<juce::InputStream> (std::move (in))));
            }
            warmMp3 = r != nullptr && quickMp3.load() && r->getFormatName() == "MP3 file";
            {
                std::lock_guard<std::mutex> lk (fifoMutex);
                flushLocked (0);
                if (r != nullptr)
                {
                    fileRate.store (r->sampleRate > 0 ? r->sampleRate : 44100.0);
                    fileLength.store (r->lengthInSamples);
                }
                else
                    fileLength.store (0);
            }
            if (r == nullptr || r->lengthInSamples <= 0)
            {
                eof.store (true);
                loadState.store (3);
                continue;
            }
            reader = std::move (r);
            readerPos = 0;
            eof.store (false);
            seekTo = -1;
        }

        if (seekTo >= 0 && reader != nullptr)
        {
            seekTo = juce::jlimit ((int64_t) 0, juce::jmax ((int64_t) 0, (int64_t) reader->lengthInSamples - 1), seekTo);
            std::lock_guard<std::mutex> lk (fifoMutex);
            flushLocked (seekTo);
            readerPos = seekTo;
            readerPosShared.store (readerPos);
            eof.store (false);
        }
        // a hand on the song: the decoder reads around it instead of on ahead
        if (scratchOn.load() && reader != nullptr && ! doLoad)
        {
            fillScratchBlocks();
            continue;
        }
        // Stretch: around where it reads, and on the way it goes
        if (stretchOn.load() && reader != nullptr && ! doLoad)
        {
            fillStretchBlocks (stretchLoaded);
            continue;
        }

        // fill
        int rounds = 0;
        while (running.load() && reader != nullptr && ! eof.load() && fifo.freeSpace() >= kChunk
               && fifo.available() < decoderLookahead() && rounds++ < 16)
        {
            {
                std::lock_guard<std::mutex> lk (cmdMutex);
                if (pendingLoad || pendingSeek >= 0) break;
            }
            const int64_t len = reader->lengthInSamples;
            if (readerPos >= len)
            {
                if (loop.load())
                {
                    readerPos = 0;
                    pushMarker (0, false);
                    continue;
                }
                eof.store (true);
                break;
            }
            // the Loop Interval: inside it, read no further than its end, then go back to its start
            const bool ion = intervalOn.load();
            const int64_t ls = (int64_t) (intervalStart.load() * (double) len);
            const int64_t le = juce::jmin (len, (int64_t) (intervalEnd.load() * (double) len));
            const bool inside = ion && le - ls >= (int64_t) (0.02 * reader->sampleRate) && readerPos >= ls && readerPos < le;
            int n = (int) juce::jmin ((int64_t) kChunk, len - readerPos);
            if (inside) n = (int) juce::jmin ((int64_t) n, le - readerPos);
            // the seam round the interval: its last 8 ms fade into the song just before its start (so at
            // its end the sound is already the start's: no click, wherever the ends are); a chunk stops
            // short of the fade, so the fade comes whole in the next one
            const int64_t fadeLen = inside ? juce::jmin ((int64_t) (0.008 * reader->sampleRate), (le - ls) / 2, ls, (int64_t) kChunk) : 0;
            if (fadeLen > 0 && readerPos < le - fadeLen && readerPos + n > le - fadeLen)
                n = (int) (le - fadeLen - readerPos);
            buf.clear();
            reader->read (&buf, 0, n, readerPos, true, true);
            if (reader->numChannels == 1)
                buf.copyFrom (1, 0, buf, 0, 0, n);
            if (fadeLen > 0 && readerPos + n >= le)
            {
                const int xf = (int) juce::jmin ((int64_t) n, fadeLen);
                const int from = n - xf;
                leadIn.clear();
                reader->read (&leadIn, 0, xf, ls - xf, true, true);
                if (reader->numChannels == 1)
                    leadIn.copyFrom (1, 0, leadIn, 0, 0, xf);
                for (int c = 0; c < 2; ++c)
                {
                    float* d = buf.getWritePointer (c) + from;
                    const float* in = leadIn.getReadPointer (c);
                    for (int i = 0; i < xf; ++i)
                    {
                        const float w = 0.5f - 0.5f * std::cos (juce::MathConstants<float>::pi * ((float) i + 0.5f) / (float) xf);
                        d[i] = d[i] * (1.0f - w) + in[i] * w;
                    }
                }
            }
            fifo.push (buf.getReadPointer (0), buf.getReadPointer (1), n);
            readerPos += n;
            if (inside && readerPos >= le)
            {
                readerPos = ls;
                pushMarker (ls, true);
            }
            readerPosShared.store (readerPos);
        }

        // after a jump the audio side waited for this first audio
        if ((seekTo >= 0 || reader == nullptr) && ! scratchOn.load())
            awaitingSeek.store (false);

        // QuickMp3: once the song plays with its buffer full, its frames are scanned to the end (headers
        // only, well within the buffer's time), so that every jump after is quick; it reads on where it was, the same
        // samples
        if (warmMp3 && reader != nullptr && ! scratchOn.load() && ! doLoad && fifo.available() >= decoderLookahead() - kChunk)
        {
            warmMp3 = false;
            if (reader->lengthInSamples > 1)
                reader->read (&buf, 0, 1, reader->lengthInSamples - 1, true, true);
        }

        // a freshly loaded song is ready (and starts) once the first audio is waiting
        if (doLoad && reader != nullptr)
        {
            loadState.store (2);
            loadGen.fetch_add (1);
            if (autoPlayOnReady.exchange (false))
                playing.store (true);
        }
    }
}

//==============================================================================
void Engine::render (float* outL, float* outR, int n)
{
    while (n > (int) tmpL.size())
    {
        const int part = (int) tmpL.size();
        render (outL, outR, part);
        outL += part; outR += part; n -= part;
    }

    const bool scratching = scratchOn.load();
    if (! scratching && wasScratching && ! playing.load()) fade = 0.0f;   // let go while paused: quiet at once
    const bool want = playing.load() || scratching;
    if (! want && fade <= 0.0f)
    {
        wasStretching = false;   // (Stretch starts afresh when it plays again)
        rbRest();
        std::fill (outL, outL + n, 0.0f);
        std::fill (outR, outR + n, 0.0f);
        return;
    }

    // ---- the source -----------------------------------------------------------
    {
        std::unique_lock<std::mutex> fl (fifoMutex, std::try_to_lock);
        if (! fl.owns_lock() || loadState.load() != 2)
        {
            std::fill (outL, outL + n, 0.0f);
            std::fill (outR, outR + n, 0.0f);
        }
        else if (scratching)
        {
            if (! wasScratching) declick = 0.0f;
            wasScratching = true;
            wasStretching = false;
            rbRest();
            renderScratch (outL, outR, n);
        }
        else if (stretchOn.load())
        {
            // Stretch: the song on by itself at its speed (it starts again where the hand let go)
            wasScratching = false;
            renderStretch (outL, outR, n);
        }
        else if (awaitingSeek.load() || wasScratching)
        {
            // just let go: until the decoder is where the hand left the song, silence
            wasScratching = false;
            declick = 0.0f;
            std::fill (outL, outL + n, 0.0f);
            std::fill (outR, outR + n, 0.0f);
        }
        else
        {
            wasStretching = false;
            rbRest();
            if (resetResampler.exchange (false))
                resampler.reset();
            if (resetGranular.exchange (false))
                granular.reset();
            const double step = speed.load() * fileRate.load() / juce::jmax (1.0, outRate.load());
            auto plain = [this, step] (float* l, float* r, int k)
            {
                resampler.process (step, l, r, k, [this] (float* fl, float* fr, int kk)
                {
                    const int got = fifo.pop (fl, fr, kk);
                    consumed += (uint64_t) got;
                    return got;
                });
            };
            if (granular.active() || granSet.on.load (std::memory_order_relaxed))
                granular.render (outL, outR, n, outRate.load(), plain, eof.load() && fifo.available() == 0);
            else
                plain (outL, outR, n);

            // the decoder jumped (Repeat started the song over: counted; the Loop Interval came round)
            while (markR.load() != markW.load())
            {
                const int rIdx = markR.load();
                const auto slot = (size_t) (rIdx % (int) markers.size());
                const auto m = markers[slot].load();
                if (consumed < m) break;
                segStart = m;
                segBase = markerBase[slot].load();
                if (! markerIsInterval[slot].load()) loopCount.fetch_add (1);
                markR.store (rIdx + 1);
            }
            // (what the Granulator has read in but not played yet is not where the song is)
            posFrames.store (juce::jmax ((int64_t) 0, segBase + (int64_t) (consumed - segStart)
                                                   - (int64_t) (granular.framesAhead() * step)));

            if (eof.load() && fifo.available() == 0 && want && granular.drained())
            {
                playing.store (false);
                endCount.fetch_add (1);
            }
        }
        // the source fades in over 6 ms after a hand landed or let go
        if (declick < 1.0f)
        {
            const float st = 1.0f / (0.006f * (float) juce::jmax (8000.0, outRate.load()));
            for (int i = 0; i < n; ++i)
            {
                declick = juce::jmin (1.0f, declick + st);
                outL[i] *= declick;
                outR[i] *= declick;
            }
        }
    }

    // ---- the chain ----------------------------------------------------------------
    if (! masterBypass.load())
    {
        std::unique_lock<std::mutex> cl (chainMutex, std::try_to_lock);
        if (cl.owns_lock())
        {
            for (auto& s : slots)
                if (s != nullptr && s->mod != nullptr && ! s->bypass.load())
                {
                    s->mod->blockStart();
                    s->latency = juce::jlimit (0, Unit::kDryRing - 1, s->mod->latencySamples());
                }

            // the lanes' targets, read once a block (they only change with the chain locked)
            int tSlot[4], tParam[4];
            float tDepth[4];
            for (int k = 0; k < 4; ++k)
            {
                tSlot[k] = laneTargets[(size_t) k].slot.load (std::memory_order_relaxed);
                tParam[k] = laneTargets[(size_t) k].param.load (std::memory_order_relaxed);
                tDepth[k] = laneTargets[(size_t) k].depth.load (std::memory_order_relaxed);
            }
            bool bad = false;
            float lane[4] {};
            float blockPeak = 0.0f;
            for (int i = 0; i < n; ++i)
            {
                StereoFrame frame { outL[i], outR[i] };
                bool lanesOn = false;
                for (int si = 0; si < kNumSlots; ++si)
                {
                    auto& s = slots[(size_t) si];
                    if (s == nullptr || s->bypass.load(std::memory_order_relaxed)) continue;
                    if (s->isLanes)
                    {
                        s->mod->processSample (s->in.data(), s->out.data());
                        // 4 ms more rounding on top of the lanes' own Smooth: no step reaches a knob as a click
                        const float a = 1.0f - std::exp (-1.0f / (0.004f * (float) juce::jmax (8000.0, outRate.load (std::memory_order_relaxed))));
                        for (int k = 0; k < 4; ++k)
                        {
                            const float v = s->out[(size_t) juce::jmin (k, (int) s->out.size() - 1)][0];
                            laneSmooth[k] += a * (v - laneSmooth[k]);
                            lane[k] = laneSmooth[k];
                        }
                        lanesOn = true;
                        continue;
                    }
                    if (lanesOn && s->mod != nullptr)
                    {
                        // a lane drives its knob absolutely (0..1 = the knob's whole travel), Depth blending
                        // it with the knob's own setting; through the modules' own cable modulation
                        const auto& ps = s->mod->getDescriptor().params;
                        for (int k = 0; k < 4; ++k)
                        {
                            if (tSlot[k] != si || tParam[k] < 0 || tParam[k] >= (int) ps.size()) continue;
                            const auto& spec = ps[(size_t) tParam[k]];
                            const float v = juce::jlimit (0.0f, 1.0f, lane[k]);
                            const float target = (spec.logarithmic && spec.minValue > 0.0f && spec.maxValue > spec.minValue)
                                ? spec.minValue * std::pow (spec.maxValue / spec.minValue, v)
                                : spec.minValue + v * (spec.maxValue - spec.minValue);
                            s->mod->setParamMod (tParam[k], tDepth[k] * (target - s->mod->getParameterBase (tParam[k])));
                        }
                    }
                    if (s->viewer != nullptr)
                    {
                        s->viewer->push (0.5f * (frame[0] + frame[1]));
                        continue;
                    }
                    if ((i & 15) == 0 && s->gliding.load (std::memory_order_relaxed) && s->mod != nullptr)
                        stepGlides (*s);
                    if (s->feedAll)
                    {
                        int ii = 0;
                        for (auto& sock : s->mod->getDescriptor().sockets)
                            if (sock.direction == SocketDirection::Input)
                            {
                                if (sock.kind == SocketKind::Audio) s->in[(size_t) ii] = frame;
                                ++ii;
                            }
                    }
                    else
                        s->in[(size_t) s->audioIn] = frame;
                    s->mod->processSample (s->in.data(), s->out.data());
                    auto wet = s->out[(size_t) s->audioOut];
                    s->dry[(size_t) s->dryPos] = frame;
                    if (s->parallel.load (std::memory_order_relaxed))
                    {
                        const auto& d = s->dry[(size_t) ((s->dryPos - s->latency) & (Unit::kDryRing - 1))];
                        wet = { wet[0] + d[0], wet[1] + d[1] };
                    }
                    s->dryPos = (s->dryPos + 1) & (Unit::kDryRing - 1);
                    frame = wet;
                }
                if (! std::isfinite (frame[0]) || ! std::isfinite (frame[1])) { bad = true; frame = { 0.0f, 0.0f }; }
                blockPeak = juce::jmax (blockPeak, std::abs (frame[0]), std::abs (frame[1]));
                outL[i] = frame[0];
                outR[i] = frame[1];
            }
            if (blockPeak > peakSeen.load (std::memory_order_relaxed)) peakSeen.store (blockPeak, std::memory_order_relaxed);
            if (bad)
                for (auto& s : slots)
                    if (s != nullptr && s->mod != nullptr)
                        s->mod->reset();
        }
    }

    // ---- fade (play / pause without clicks) and the output's safety ------------------------
    const float target = want ? 1.0f : 0.0f;
    const float stepF = 1.0f / (0.012f * (float) juce::jmax (8000.0, outRate.load()));
    const int lm = gLimiterMode.load (std::memory_order_relaxed);
    if (lm != limiterNow)
    {
        // (the other one starts from nothing)
        limiter.reset();
        classicLimiter.reset();
        limiterNow = lm;
    }
    if (const float tm = gLimiterTimeMs.load (std::memory_order_relaxed); tm != limiter.time())
        limiter.setTime (tm);
    for (int i = 0; i < n; ++i)
    {
        if (fade < target) fade = juce::jmin (target, fade + stepF);
        else if (fade > target) fade = juce::jmax (target, fade - stepF);
        float l = outL[i] * fade, r = outR[i] * fade;
        if (lm == 1) classicLimiter.process (l, r);
        else if (lm == 0) limiter.process (l, r);
        // (Off: nothing but this clip at full scale)
        outL[i] = std::isfinite (l) ? juce::jlimit (-1.0f, 1.0f, l) : 0.0f;
        outR[i] = std::isfinite (r) ? juce::jlimit (-1.0f, 1.0f, r) : 0.0f;
    }

    // the bars' copy of what is heard (only while they are on)
    if (meterOn.load (std::memory_order_relaxed))
    {
        int pos = meterPos.load (std::memory_order_relaxed);
        for (int i = 0; i < n; ++i)
        {
            meterRing[(size_t) pos] = 0.5f * (outL[i] + outR[i]);
            pos = (pos + 1) & (kMeterRing - 1);
        }
        meterPos.store (pos, std::memory_order_release);
    }
}

// (audio thread) the gliding knobs a step nearer where the screen put them
void Engine::stepGlides (Unit& u)
{
    const double sr = juce::jmax (8000.0, outRate.load (std::memory_order_relaxed));
    const float k = (float) (1.0 - std::exp (-16.0 / (0.015 * sr)));
    bool any = false;
    for (size_t j = 0; j < u.glideIndices.size(); ++j)
    {
        const int idx = u.glideIndices[j];
        const float target = u.glideTarget[(size_t) idx].load (std::memory_order_relaxed);
        if (std::isnan (target)) continue;
        const float cur = u.mod->getParameterBase (idx);
        float next;
        if (u.glideLog[j] && cur > 0.0f && target > 0.0f)
        {
            next = cur * std::pow (target / cur, k);
            if (std::abs (std::log (next / target)) < 1.0e-4f) next = target;
        }
        else
        {
            next = cur + (target - cur) * k;
            if (std::abs (next - target) < 1.0e-3f) next = target;
        }
        u.mod->setParameterByIndex (idx, next);
        if (next == target)
        {
            float expected = target;   // (done, unless the screen moved it on meanwhile)
            u.glideTarget[(size_t) idx].compare_exchange_strong (expected, std::numeric_limits<float>::quiet_NaN());
        }
        else
            any = true;
    }
    if (! any) u.gliding.store (false, std::memory_order_relaxed);
}

bool Engine::meterBands (float* out4)
{
    constexpr int order = 10, N = 1 << order;
    if (! meterOn.load()) return false;
    static thread_local juce::dsp::FFT fft (order);
    static thread_local std::vector<float> buf;
    buf.assign ((size_t) N * 2, 0.0f);
    const int end = meterPos.load (std::memory_order_acquire);
    for (int i = 0; i < N; ++i)
    {
        const float w = 0.5f - 0.5f * std::cos (juce::MathConstants<float>::twoPi * (float) i / (float) (N - 1));
        buf[(size_t) i] = meterRing[(size_t) ((end - N + i + kMeterRing) & (kMeterRing - 1))] * w;
    }
    fft.performFrequencyOnlyForwardTransform (buf.data(), true);
    // four bands: lows, low mids, high mids, highs
    const double sr = juce::jmax (8000.0, outRate.load());
    const double edges[5] = { 30.0, 200.0, 1000.0, 4000.0, juce::jmin (14000.0, sr * 0.45) };
    const double ref = (double) N / 4.0;   // a full-scale sine's peak bin (Hann)
    for (int b = 0; b < 4; ++b)
    {
        const int k0 = juce::jlimit (1, N / 2, (int) std::floor (edges[b] * N / sr));
        const int k1 = juce::jlimit (k0, N / 2, (int) std::ceil (edges[b + 1] * N / sr));
        double e = 0.0;
        for (int k = k0; k <= k1; ++k) e += (double) buf[(size_t) k] * buf[(size_t) k];
        out4[b] = (float) (10.0 * std::log10 (e / (ref * ref) + 1.0e-12));
    }
    return true;
}

//==============================================================================
// the chain, from the app
//==============================================================================
std::unique_ptr<Unit> Engine::makeUnit (const juce::String& typeId, double sr)
{
    auto u = std::make_unique<Unit>();
    u->typeId = typeId;
    if (isViewerType (typeId))
    {
        const auto kind = typeId == "view.waveform"    ? Viewer::Waveform
                        : typeId == "view.periodogram" ? Viewer::Periodogram
                                                       : Viewer::Spectrogram;
        u->viewer = std::make_unique<Viewer> (kind);
        return u;
    }
    if (findCatalogEntry (typeId) == nullptr)
        return nullptr;
    u->mod = ModuleFactory::instance().createInstance (typeId);
    if (u->mod == nullptr)
        return nullptr;
    const auto& d = u->mod->getDescriptor();
    u->in.assign ((size_t) juce::jmax (1, d.numInputs()), StereoFrame { 0.0f, 0.0f });
    u->out.assign ((size_t) juce::jmax (1, d.numOutputs()), StereoFrame { 0.0f, 0.0f });
    u->audioIn = 0;
    u->audioOut = 0;
    {
        int ii = 0;
        for (auto& sock : d.sockets)
            if (sock.direction == SocketDirection::Input)
            {
                if (sock.kind == SocketKind::Audio) { u->audioIn = ii; break; }
                ++ii;
            }
        int oi = 0;
        for (auto& sock : d.sockets)
            if (sock.direction == SocketDirection::Output)
            {
                if (sock.kind == SocketKind::Audio) { u->audioOut = oi; break; }
                ++oi;
            }
    }
    u->mod->setInputConnected (u->audioIn, true);
    u->isLanes = typeId == "util.autolanes";
    u->createdMs = juce::Time::getMillisecondCounter();
    if (typeId == "filter.graphic7" && u->mod != nullptr)
    {
        // its filters' knobs glide (it works out its filters from them every 16 samples, without smoothing)
        const auto& ps = u->mod->getDescriptor().params;
        u->glideTarget.reset (new std::atomic<float>[ps.size()]);
        for (size_t i = 0; i < ps.size(); ++i)
        {
            u->glideTarget[i].store (std::numeric_limits<float>::quiet_NaN());
            if (ps[i].type == ParamType::Rotary)
            {
                u->glideIndices.push_back ((int) i);
                u->glideLog.push_back (ps[i].logarithmic && ps[i].minValue > 0.0f);
            }
        }
    }
    u->feedAll = typeId == "fx.vocode";

    if (auto* e = findCatalogEntry (typeId))
        for (auto kv : juce::StringArray::fromTokens (e->forced, " ", ""))
            if (kv.contains ("="))
                u->mod->setParameter (kv.upToFirstOccurrenceOf ("=", false, false),
                                      kv.fromFirstOccurrenceOf ("=", false, false).getFloatValue());
    prepareUnit (*u, sr);
    return u;
}

bool Engine::setSlot (int slot, const juce::String& typeId)
{
    if (slot < 0 || slot >= kNumSlots) return false;
    std::lock_guard<std::mutex> ui (uiMutex);
    std::unique_ptr<Unit> u;
    if (typeId.isNotEmpty())
    {
        u = makeUnit (typeId, outRate.load());
        if (u == nullptr) return false;
    }
    {
        std::lock_guard<std::mutex> lk (chainMutex);
        std::swap (slots[(size_t) slot], u);
        // a lane pointing at this slot lets go (the app points it again where it should)
        for (auto& t : laneTargets)
            if (t.slot.load() == slot || (slot == 0 && (slots[0] == nullptr || ! slots[0]->isLanes)))
                { t.slot.store (-1); t.param.store (-1); }
        clearAllModsLocked();
    }
    u.reset();   // the old one, outside the audio lock
    return true;
}

juce::String Engine::getSlotType (int slot)
{
    std::lock_guard<std::mutex> ui (uiMutex);
    if (slot < 0 || slot >= kNumSlots || slots[(size_t) slot] == nullptr) return {};
    return slots[(size_t) slot]->typeId;
}

void Engine::moveSlot (int from, int to)
{
    if (from < 0 || to < 0 || from >= kNumSlots || to >= kNumSlots || from == to) return;
    std::lock_guard<std::mutex> ui (uiMutex);
    std::lock_guard<std::mutex> lk (chainMutex);
    std::swap (slots[(size_t) from], slots[(size_t) to]);
    for (auto& t : laneTargets)
    {
        const int sl = t.slot.load();
        if (sl == from) t.slot.store (to); else if (sl == to) t.slot.store (from);
    }
    clearAllModsLocked();
}

void Engine::clearAllModsLocked()
{
    for (auto& s : slots)
        if (s != nullptr && s->mod != nullptr && ! s->isLanes)
            s->mod->clearParamMods();
}

void Engine::setLaneTarget (int lane, int slot, int paramIndex, float depth)
{
    if (lane < 0 || lane >= 4) return;
    std::lock_guard<std::mutex> ui (uiMutex);
    std::lock_guard<std::mutex> lk (chainMutex);
    auto& t = laneTargets[(size_t) lane];
    t.slot.store (slot >= 1 && slot < kNumSlots ? slot : -1);
    t.param.store (paramIndex);
    t.depth.store (juce::jlimit (0.0f, 1.0f, depth));
    clearAllModsLocked();
}

void Engine::rollLane (int slot, int lane)
{
    std::lock_guard<std::mutex> ui (uiMutex);
    if (slot >= 0 && slot < kNumSlots && slots[(size_t) slot] != nullptr && slots[(size_t) slot]->isLanes)
        lanesaccess::roll (slots[(size_t) slot]->mod.get(), lane);
}

int Engine::lanePattern (int slot, int lane, float* out, int n)
{
    std::lock_guard<std::mutex> ui (uiMutex);
    if (slot >= 0 && slot < kNumSlots && slots[(size_t) slot] != nullptr && slots[(size_t) slot]->isLanes)
        return lanesaccess::pattern (slots[(size_t) slot]->mod.get(), lane, out, n);
    return 0;
}

float Engine::lanePhase (int slot)
{
    std::lock_guard<std::mutex> ui (uiMutex);
    if (slot >= 0 && slot < kNumSlots && slots[(size_t) slot] != nullptr && slots[(size_t) slot]->isLanes)
        return lanesaccess::phase (slots[(size_t) slot]->mod.get());
    return 0.0f;
}

bool Engine::recordStart (const juce::String& path, double maxSeconds)
{
    return Recorder::instance().start (juce::File (path), outRate.load(), maxSeconds);
}
void Engine::recordStop()            { Recorder::instance().stop(); }
int Engine::recordState()            { return Recorder::instance().getState(); }
double Engine::recordSeconds()       { return Recorder::instance().seconds(); }
void Engine::recordAcknowledge()     { Recorder::instance().acknowledge(); }

void Engine::setBypass (int slot, bool b)
{
    std::lock_guard<std::mutex> ui (uiMutex);
    if (slot >= 0 && slot < kNumSlots && slots[(size_t) slot] != nullptr)
    {
        std::lock_guard<std::mutex> lk (chainMutex);
        slots[(size_t) slot]->bypass.store (b);
        clearAllModsLocked();   // (bypassed lanes let go of their knobs)
    }
}

void Engine::setParallel (int slot, bool b)
{
    std::lock_guard<std::mutex> ui (uiMutex);
    if (slot >= 0 && slot < kNumSlots && slots[(size_t) slot] != nullptr)
        slots[(size_t) slot]->parallel.store (b);
}

void Engine::setParam (int slot, const juce::String& id, float value)
{
    std::lock_guard<std::mutex> ui (uiMutex);
    if (slot >= 0 && slot < kNumSlots && slots[(size_t) slot] != nullptr && slots[(size_t) slot]->mod != nullptr)
    {
        auto& m = *slots[(size_t) slot]->mod;
        if (auto* p = m.getDescriptor().findParam (id))
        {
            auto& u = *slots[(size_t) slot];
            const int idx = (int) (p - m.getDescriptor().params.data());
            const bool glide = u.glideTarget != nullptr && idx >= 0
                               && std::find (u.glideIndices.begin(), u.glideIndices.end(), idx) != u.glideIndices.end()
                               && juce::Time::getMillisecondCounter() - u.createdMs > 400;
            if (glide)
            {
                u.glideTarget[(size_t) idx].store (juce::jlimit (p->minValue, p->maxValue, value));
                u.gliding.store (true);
                return;
            }
            if (u.glideTarget != nullptr && idx >= 0) u.glideTarget[(size_t) idx].store (std::numeric_limits<float>::quiet_NaN());
            m.setParameter (id, juce::jlimit (p->minValue, p->maxValue, value));
            if (slots[(size_t) slot]->isLanes && id.startsWith ("shape"))
                lanesaccess::followShape (&m);
        }
    }
}

std::vector<float> Engine::getParams (int slot)
{
    std::lock_guard<std::mutex> ui (uiMutex);
    std::vector<float> v;
    if (slot >= 0 && slot < kNumSlots && slots[(size_t) slot] != nullptr && slots[(size_t) slot]->mod != nullptr)
    {
        auto& u = *slots[(size_t) slot];
        auto& m = *u.mod;
        int idx = 0;
        for (auto& p : m.getDescriptor().params)
        {
            // (a gliding knob reads where it is going, so the screen doesn't see it lag)
            const float t = u.glideTarget != nullptr ? u.glideTarget[(size_t) idx].load() : std::numeric_limits<float>::quiet_NaN();
            v.push_back (std::isnan (t) ? m.getParameter (p.id) : t);
            ++idx;
        }
    }
    return v;
}

void Engine::pressButton (int slot, const juce::String& id)
{
    std::lock_guard<std::mutex> ui (uiMutex);
    if (slot >= 0 && slot < kNumSlots && slots[(size_t) slot] != nullptr && slots[(size_t) slot]->mod != nullptr)
        slots[(size_t) slot]->mod->uiButtonClicked (id);
}

juce::String Engine::getCustomState (int slot)
{
    std::lock_guard<std::mutex> ui (uiMutex);
    if (slot >= 0 && slot < kNumSlots && slots[(size_t) slot] != nullptr && slots[(size_t) slot]->mod != nullptr)
        return slots[(size_t) slot]->mod->saveCustomState();
    return {};
}

void Engine::setCustomState (int slot, const juce::String& state)
{
    std::lock_guard<std::mutex> ui (uiMutex);
    if (state.isNotEmpty() && slot >= 0 && slot < kNumSlots && slots[(size_t) slot] != nullptr && slots[(size_t) slot]->mod != nullptr)
        slots[(size_t) slot]->mod->loadCustomState (state);
}

void Engine::stampSineScale (int slot, int scaleIndex)
{
    std::lock_guard<std::mutex> ui (uiMutex);
    if (slot < 0 || slot >= kNumSlots || slots[(size_t) slot] == nullptr || slots[(size_t) slot]->mod == nullptr) return;
    if (slots[(size_t) slot]->typeId != "fx.sineretuner") return;
    scaleIndex = juce::jlimit (0, SineRetunerModule::numScales - 1, scaleIndex);
    for (int i = 0; i < 12; ++i)
        slots[(size_t) slot]->mod->setParameter ("matrix" + juce::String (i), (float) SineRetunerModule::scaleTables[scaleIndex][i]);
}

//==============================================================================
// viewers
//==============================================================================
int Engine::viewerData (int slot, int what, float* out, int maxN)
{
    std::lock_guard<std::mutex> ui (uiMutex);
    if (slot < 0 || slot >= kNumSlots || slots[(size_t) slot] == nullptr || slots[(size_t) slot]->viewer == nullptr || maxN <= 0)
        return 0;
    auto& v = *slots[(size_t) slot]->viewer;

    if (what == 0)   // the newest maxN samples
    {
        const int n = juce::jmin (maxN, Viewer::kRing);
        v.latest (out, n);
        return n;
    }

    // a spectrum: periodogram (1), reassigned spectrogram column (2), plain spectrogram column (3)
    const int order = what == 1 ? 13 : 12;
    const int size = 1 << order;
    static thread_local std::vector<float> samples;
    samples.assign ((size_t) size, 0.0f);
    v.latest (samples.data(), size);
    const int now = v.position();
    SpectrumOptions o;
    o.reassign = what == 2;
    o.hop = what == 1 ? 0 : juce::jlimit (64, size / 2, (now - v.lastRead) & (Viewer::kRing - 1));
    if (what != 1) v.lastRead = now;
    spectrumColumn (samples.data(), order, outRate.load(), out, maxN, o);
    return maxN;
}

int Engine::xyData (int slot, float* out, int maxN)
{
    std::lock_guard<std::mutex> ui (uiMutex);
    if (slot < 0 || slot >= kNumSlots || slots[(size_t) slot] == nullptr || slots[(size_t) slot]->mod == nullptr
        || slots[(size_t) slot]->typeId != "fx.xyviewer" || maxN <= 0)
        return 0;
    return static_cast<XYViewerModule*> (slots[(size_t) slot]->mod.get())->displayData (out, maxN);
}

int Engine::viewerSpectrum (int slot, int what, float* out, int maxN, double loHz, double hiHz, int order, int flags, int columns)
{
    std::lock_guard<std::mutex> ui (uiMutex);
    if (slot < 0 || slot >= kNumSlots || slots[(size_t) slot] == nullptr || slots[(size_t) slot]->viewer == nullptr || maxN <= 0)
        return 0;
    auto& v = *slots[(size_t) slot]->viewer;
    const int requestedOrder = order;
    order = juce::jlimit (9, 14, order);
    const int size = 1 << order;
    const double nyq = outRate.load() * 0.5;
    SpectrumOptions o;
    o.lo = juce::jlimit (10.0, nyq * 0.9, loHz);
    o.hi = juce::jlimit (o.lo * 1.1, nyq, hiHz <= 0.0 ? nyq : hiHz);
    o.reassign = (flags & 1) != 0;
    o.smooth = (flags & 2) != 0;
    static thread_local std::vector<float> samples;

    if ((flags & 4) != 0)
    {
        // the piano view: loHz / hiHz are keys here, order the longest window's
        const int maxOrder = juce::jlimit (12, 15, requestedOrder);
        const int len = 1 << maxOrder;
        const double kLo = juce::jlimit (0.0, 86.0, loHz), kHi = juce::jlimit (kLo + 1.0, 87.0, hiHz);
        samples.assign ((size_t) len, 0.0f);
        if (what == 1)
        {
            v.latest (samples.data(), len);
            pianoColumn (samples.data(), maxOrder, outRate.load(), out, maxN, kLo, kHi);
            return maxN;
        }
        columns = juce::jlimit (1, 8, columns);
        const int now = v.position();
        const int since = (now - v.lastRead) & (Viewer::kRing - 1);
        const int hop = juce::jlimit (16, 8192, since / columns);
        for (int c = 0; c < columns; ++c)
        {
            const int end = (now - (columns - 1 - c) * hop) & (Viewer::kRing - 1);
            v.window (samples.data(), len, end);
            pianoColumn (samples.data(), maxOrder, outRate.load(), out + (size_t) c * (size_t) maxN, maxN, kLo, kHi);
        }
        v.lastRead = now;
        return maxN * columns;
    }
    samples.assign ((size_t) size, 0.0f);

    if (what == 1)
    {
        v.latest (samples.data(), size);
        spectrumColumn (samples.data(), order, outRate.load(), out, maxN, o);
        return maxN;
    }

    // the spectrogram: what came in since the last call, split into `columns` columns
    columns = juce::jlimit (1, 16, columns);
    const int now = v.position();
    const int since = (now - v.lastRead) & (Viewer::kRing - 1);
    const int hop = juce::jlimit (16, size, since / columns);
    o.hop = o.reassign ? juce::jmax (hop, 64) : 0;
    for (int c = 0; c < columns; ++c)
    {
        const int end = (now - (columns - 1 - c) * hop) & (Viewer::kRing - 1);
        v.window (samples.data(), size, end);
        spectrumColumn (samples.data(), order, outRate.load(), out + (size_t) c * (size_t) maxN, maxN, o);
    }
    v.lastRead = now;
    return maxN * columns;
}

namespace
{
    // one of the piano view's window lengths: its window, the window's derivative, its FFT
    struct PianoRes
    {
        int order { 0 };
        std::unique_ptr<juce::dsp::FFT> fft;
        std::vector<float> h, dh, fh, fd;
        double wsum { 0.0 };
        void prepare (int o)
        {
            if (order == o) return;
            order = o;
            const int n = 1 << o;
            fft = std::make_unique<juce::dsp::FFT> (o);
            h.resize ((size_t) n); dh.resize ((size_t) n);
            fh.assign ((size_t) n * 2, 0.0f); fd.assign ((size_t) n * 2, 0.0f);
            wsum = 0.0;
            for (int i = 0; i < n; ++i)
            {
                const double a = juce::MathConstants<double>::twoPi * i / (n - 1);
                h[(size_t) i]  = (float) (0.5 - 0.5 * std::cos (a));
                dh[(size_t) i] = (float) (juce::MathConstants<double>::pi / (n - 1) * std::sin (a));
                wsum += h[(size_t) i];
            }
        }
    };

    // the Hann window's response d bins away from a partial, against its peak
    inline double hannGain (double d)
    {
        d = std::abs (d);
        if (d < 1.0e-6) return 1.0;
        if (std::abs (d - 1.0) < 1.0e-6) return 0.5;
        const double pd = juce::MathConstants<double>::pi * d;
        return std::abs (std::sin (pd) / pd / (1.0 - d * d));
    }
}

void pianoColumn (const float* x, int maxOrder, double sr, float* out, int maxN, double keyLo, double keyHi, int minOrder, bool centred)
{
    static thread_local PianoRes res[4];
    static thread_local std::vector<double> acc;
    acc.assign ((size_t) maxN, 0.0);
    const double span = juce::jmax (1.0e-3, keyHi - keyLo);
    const int total = 1 << maxOrder;
    // the bands of keys and their window lengths: below A2, A2 .. A3, A3 .. A4, above A4
    // (the borders lie between two notes, so a note's partial is never counted in two bands)
    const double edges[5] = { -100.0, 23.5, 35.5, 47.5, 200.0 };
    for (int band = 0; band < 4; ++band)
    {
        const double kLo = juce::jmax (edges[band], keyLo - 0.5), kHi = juce::jmin (edges[band + 1], keyHi + 0.5);
        if (kHi <= kLo) continue;
        const int order = juce::jmax (minOrder, maxOrder - band);
        auto& r = res[band];
        r.prepare (order);
        const int n = 1 << order;
        const float* xs = x + (centred ? (total - n) / 2 : total - n);   // (every window ends now, or all share a middle)
        for (int i = 0; i < n; ++i)
        {
            r.fh[(size_t) i] = xs[i] * r.h[(size_t) i];
            r.fd[(size_t) i] = xs[i] * r.dh[(size_t) i];
        }
        std::fill (r.fh.begin() + n, r.fh.end(), 0.0f);
        std::fill (r.fd.begin() + n, r.fd.end(), 0.0f);
        r.fft->performRealOnlyForwardTransform (r.fh.data(), true);
        r.fft->performRealOnlyForwardTransform (r.fd.data(), true);

        const double binHz = sr / n;
        const int bins = n / 2;
        auto pw = [&] (int b) { const double re = r.fh[(size_t) 2 * b], im = r.fh[(size_t) 2 * b + 1]; return re * re + im * im; };
        // a bin's instantaneous frequency, in bins from the bin itself (frequency reassignment)
        auto dkOf = [&] (int b, double p)
        {
            const double re = r.fh[(size_t) 2 * b], im = r.fh[(size_t) 2 * b + 1];
            const double dre = r.fd[(size_t) 2 * b], dim = r.fd[(size_t) 2 * b + 1];
            return -(dim * re - dre * im) / p * n / juce::MathConstants<double>::twoPi;
        };
        const double fLo = 27.5 * std::exp2 (kLo / 12.0), fHi = 27.5 * std::exp2 (kHi / 12.0);
        const int b0 = juce::jmax (2, (int) std::floor (fLo / binHz) - 2);
        const int b1 = juce::jmin (bins - 3, (int) std::ceil (fHi / binHz) + 2);
        const double ampNorm = 2.0 / juce::jmax (1.0, r.wsum);
        for (int b = b0; b <= b1; ++b)
        {
            const double p = pw (b);
            if (p < 1.0e-16 || p <= pw (b - 1) || p < pw (b + 1)) continue;   // a peak
            const double dk = dkOf (b, p);
            if (std::abs (dk) > 0.6) continue;                                  // it is where it says
            // its neighbours point at the same frequency: one steady partial, not noise
            const double here = b + dk;
            bool steady = true;
            for (int j : { b - 1, b + 1 })
            {
                const double pj = pw (j);
                if (pj > 0.1 * p && std::abs (j + dkOf (j, pj) - here) > 0.35) { steady = false; break; }
            }
            if (! steady) continue;
            // and it stands out of what is around it (a tone does by far; noise's chance peaks do not)
            {
                double around[12];
                int m = 0;
                for (int k = 3; k <= 8; ++k) { around[m++] = pw (juce::jmax (0, b - k)); around[m++] = pw (juce::jmin (bins - 1, b + k)); }
                std::nth_element (around, around + m / 2, around + m);
                if (p < 12.0 * around[m / 2]) continue;
            }
            const double f = here * binHz;
            if (f <= 0.0) continue;
            const double key = 12.0 * std::log2 (f / 27.5);
            if (key < kLo || key >= kHi) continue;
            const double amp = std::sqrt (p) * ampNorm / hannGain (dk);
            if (amp < 1.0e-4) continue;   // (-80 dB)
            const long idx = std::lround ((key - keyLo) / span * (maxN - 1));
            if (idx >= 0 && idx < maxN) acc[(size_t) idx] += amp * amp;
        }
    }
    for (int i = 0; i < maxN; ++i)
        out[i] = acc[(size_t) i] > 0.0 ? (float) (10.0 * std::log10 (acc[(size_t) i])) : -120.0f;
}

void spectrumColumn (const float* x, int order, double sr, float* out, int maxN, const SpectrumOptions& o)
{
    const int n = 1 << order;
    static thread_local std::vector<float> fh, fd, ft, h, dh, th;
    if ((int) h.size() != n)
    {
        h.resize ((size_t) n); dh.resize ((size_t) n); th.resize ((size_t) n);
        const double c = (n - 1) * 0.5;
        for (int i = 0; i < n; ++i)
        {
            const double a = juce::MathConstants<double>::twoPi * i / (n - 1);
            h[(size_t) i]  = (float) (0.5 - 0.5 * std::cos (a));
            dh[(size_t) i] = (float) (juce::MathConstants<double>::pi / (n - 1) * std::sin (a));   // dh/dn
            th[(size_t) i] = (float) ((i - c) * h[(size_t) i]);                                     // n * h(n), centred
        }
    }
    const bool reassign = o.reassign;
    fh.assign ((size_t) n * 2, 0.0f);
    fd.assign ((size_t) n * 2, 0.0f);
    ft.assign ((size_t) n * 2, 0.0f);
    double wsum = 0.0;
    for (int i = 0; i < n; ++i)
    {
        fh[(size_t) i] = x[i] * h[(size_t) i];
        fd[(size_t) i] = x[i] * dh[(size_t) i];
        ft[(size_t) i] = x[i] * th[(size_t) i];
        wsum += h[(size_t) i];
    }
    juce::dsp::FFT fft (order);
    fft.performRealOnlyForwardTransform (fh.data(), true);
    if (reassign)
    {
        fft.performRealOnlyForwardTransform (fd.data(), true);
        if (o.hop > 0) fft.performRealOnlyForwardTransform (ft.data(), true);
    }

    const double nyq = sr * 0.5;
    const double lo = juce::jlimit (1.0, nyq * 0.9, o.lo);
    const double hi = juce::jlimit (lo * 1.01, nyq, o.hi > 0.0 ? o.hi : nyq);
    const double logSpan = std::log (hi / lo);
    const int bins = n / 2;
    const double binHz = sr / n;
    const double norm = 2.0 / juce::jmax (1.0, wsum);
    static thread_local std::vector<double> acc;
    acc.assign ((size_t) maxN, 0.0);

    auto power = [&] (int b) { b = juce::jlimit (0, bins - 1, b); const double re = fh[(size_t) 2 * b], im = fh[(size_t) 2 * b + 1]; return re * re + im * im; };

    if (! reassign)
    {
        for (int p = 0; p < maxN; ++p)
        {
            const double f0 = lo * std::exp (logSpan * p / maxN), f1 = lo * std::exp (logSpan * (p + 1) / maxN);
            const double span = (f1 - f0) / binHz;
            if (o.smooth && span < 1.5)
            {
                // finer than the bins: the curve runs round between them (cubic, on the dB values)
                const double fb = std::sqrt (f0 * f1) / binHz;
                const int b = (int) std::floor (fb);
                const double t = fb - b;
                double y[4];
                for (int k = 0; k < 4; ++k) y[k] = 10.0 * std::log10 (power (b - 1 + k) + 1.0e-14);
                const double c1 = 0.5 * (y[2] - y[0]);
                const double c2 = y[0] - 2.5 * y[1] + 2.0 * y[2] - 0.5 * y[3];
                const double c3 = 0.5 * (y[3] - y[0]) + 1.5 * (y[1] - y[2]);
                const double db = ((c3 * t + c2) * t + c1) * t + y[1];
                acc[(size_t) p] = std::pow (10.0, db / 10.0);
                continue;
            }
            // each point: the loudest bin within it
            int b0 = juce::jlimit (1, bins - 1, (int) std::floor (f0 / binHz));
            int b1 = juce::jlimit (b0 + 1, bins, (int) std::ceil (f1 / binHz));
            double m = 0.0;
            for (int b = b0; b < b1; ++b)
                m = juce::jmax (m, power (b));
            acc[(size_t) p] = m;
        }
    }
    else
    {
        const double half = 0.5 * o.hop;
        for (int b = 1; b < bins; ++b)
        {
            const double re = fh[(size_t) 2 * b], im = fh[(size_t) 2 * b + 1];
            const double pw = re * re + im * im;
            if (pw < 1.0e-14) continue;
            const double dre = fd[(size_t) 2 * b], dim = fd[(size_t) 2 * b + 1];
            // instantaneous frequency (in bins)
            const double dk = -(dim * re - dre * im) / pw * n / juce::MathConstants<double>::twoPi;
            if (std::abs (dk) > 2.0) continue;
            if (o.hop > 0)
            {
                // group delay (in samples, from the window's centre)
                const double tre = ft[(size_t) 2 * b], tim = ft[(size_t) 2 * b + 1];
                const double dt = (tre * re + tim * im) / pw;
                if (std::abs (dt) > half) continue;
            }
            const double f = (b + dk) * binHz;
            if (f < lo || f >= hi) continue;
            const int p = (int) std::floor ((double) maxN * std::log (f / lo) / logSpan);
            if (p >= 0 && p < maxN) acc[(size_t) p] += pw;
        }
        if (o.smooth)
        {
            // the spikes rounded off over their neighbours (energy kept)
            static thread_local std::vector<double> tmp;
            tmp = acc;
            for (int p = 0; p < maxN; ++p)
                acc[(size_t) p] = 0.5 * tmp[(size_t) p]
                                + 0.25 * (p > 0 ? tmp[(size_t) p - 1] : 0.0)
                                + 0.25 * (p + 1 < maxN ? tmp[(size_t) p + 1] : 0.0);
        }
    }
    for (int p = 0; p < maxN; ++p)
        out[p] = (float) juce::Decibels::gainToDecibels (std::sqrt (acc[(size_t) p]) * norm, -120.0);
}

//==============================================================================
// the catalogue the Effects tab is built from
//==============================================================================
static juce::String typeName (ParamType t)
{
    switch (t)
    {
        case ParamType::Rotary:            return "rotary";
        case ParamType::RotarySteppedList: return "stepped";
        case ParamType::Combo:             return "combo";
        case ParamType::Button:            return "button";
        case ParamType::HBar:              return "hbar";
    }
    return "rotary";
}

juce::String Engine::catalogJson()
{
    juce::Array<juce::var> modules;
    for (auto& e : catalog())
    {
        auto* m = new juce::DynamicObject();
        m->setProperty ("typeId", juce::String (e.typeId));
        m->setProperty ("group", juce::String (e.group));
        const juce::String t (e.typeId);
        const char* blurb = catalogBlurb (t);

        if (isViewerType (t))
        {
            m->setProperty ("name", t == "view.waveform" ? "Waveform Viewer"
                                  : t == "view.periodogram" ? "Periodogram" : "Spectrogram");
            m->setProperty ("description", t == "view.waveform" ? "An oscilloscope: x = time, y = amplitude."
                                         : t == "view.periodogram" ? "x = frequency, y = amplitude."
                                                                   : "x = time, y = frequency, brightness = amplitude, rolling.");
            if (blurb != nullptr) m->setProperty ("description", juce::String::fromUTF8 (blurb));
            m->setProperty ("viewer", t.fromFirstOccurrenceOf (".", false, false));
            m->setProperty ("params", juce::Array<juce::var>());
            modules.add (juce::var (m));
            continue;
        }

        auto* reg = ModuleFactory::instance().find (t);
        if (reg == nullptr) { delete m; continue; }
        if (reg->complete != nullptr && ! reg->completed)
            ModuleFactory::instance().createInstance (t);   // (a plugin's knobs are read from it once)
        if (e.slotOnly >= 0) m->setProperty ("slotOnly", e.slotOnly);
        const auto* skews = pluginSkews (t);
        const auto& d = reg->descriptor;
        m->setProperty ("name", d.displayName);
        m->setProperty ("description", blurb != nullptr ? juce::String::fromUTF8 (blurb) : d.description);

        const auto hiddenIds = juce::StringArray::fromTokens (e.hidden, " ", "");
        juce::Array<juce::var> params;
        bool curve = false;
        float curveDefault = 0.5f;
        for (auto& p : d.params)
        {
            auto* o = new juce::DynamicObject();
            o->setProperty ("id", p.id);
            o->setProperty ("label", p.label);
            o->setProperty ("type", typeName (p.type));
            o->setProperty ("min", p.minValue);
            o->setProperty ("max", p.maxValue);
            o->setProperty ("def", p.defaultValue);
            o->setProperty ("log", p.logarithmic);
            o->setProperty ("decades", p.evenDecades);
            o->setProperty ("interval", p.interval);
            o->setProperty ("unit", p.unitSuffix);
            o->setProperty ("row", p.row);
            const bool hide = (t == "plugin.floweq" && p.id.startsWith ("draw"))
                           || (t == "plugin.spectralcompress" && p.id.startsWithChar ('c') && p.id.substring (1).containsOnly ("0123456789"))
                           || p.hidden || p.calibration || hiddenIds.contains (p.id);
            o->setProperty ("hidden", hide);
            o->setProperty ("target", ! hide && p.modulatable && ! p.affectsRouting && p.type != ParamType::Button);
            if (skews != nullptr && params.size() < (int) skews->size() && std::abs ((*skews)[(size_t) params.size()] - 1.0f) > 1.0e-4f)
                o->setProperty ("skew", (*skews)[(size_t) params.size()]);
            juce::Array<juce::var> ch;
            for (auto& c : p.choices) ch.add (c);
            o->setProperty ("choices", ch);
            // Resonate keeps a set of knobs per engine: only the chosen engine's are shown
            if (t == "plugin.resonate" && p.id != "engine")
            {
                int eng = 0;
                if (p.id.startsWith ("nat_")) eng = 1; else if (p.id.startsWith ("crs_")) eng = 2; else if (p.id.startsWith ("drk_")) eng = 3;
                const bool perEngine = eng > 0 || d.findParam ("nat_" + p.id) != nullptr;
                if (perEngine) { o->setProperty ("visId", "engine"); o->setProperty ("visEq", eng); o->setProperty ("visFrom", false); }
            }
            if (p.visibleWhenParamId.isNotEmpty())
            {
                o->setProperty ("visId", p.visibleWhenParamId);
                o->setProperty ("visEq", p.visibleWhenEquals);
                o->setProperty ("visFrom", p.visibleFromMin);
            }
            if (p.visibleWhen2ParamId.isNotEmpty())
            {
                o->setProperty ("vis2Id", p.visibleWhen2ParamId);
                o->setProperty ("vis2Eq", p.visibleWhen2Equals);
            }
            params.add (juce::var (o));
            if (p.id == "c0" && hide) { curve = true; curveDefault = p.defaultValue; }
        }
        m->setProperty ("params", params);
        if (curve)
        {
            m->setProperty ("curve", true);
            m->setProperty ("curveDefault", curveDefault);
        }
        if (t == "fx.specquantize") m->setProperty ("matrix", "spq");
        if (t == "fx.sineretuner")
        {
            m->setProperty ("matrix", "sine");
            juce::Array<juce::var> sc;
            for (int i = 0; i < SineRetunerModule::numScales; ++i) sc.add (juce::String (SineRetunerModule::scaleNames[i]));
            m->setProperty ("scales", sc);
        }
        modules.add (juce::var (m));
    }
    return juce::JSON::toString (juce::var (modules), true);
}

} // namespace aqm
