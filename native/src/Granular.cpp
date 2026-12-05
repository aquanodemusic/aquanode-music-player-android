#include "Granular.h"

namespace aqm
{
GranularSource::GranularSource (GranularSettings& s)
    : set (s), ringL ((size_t) kRing, 0.0f), ringR ((size_t) kRing, 0.0f), tmpL (8192), tmpR (8192)
{
    for (int i = 0; i <= 1024; ++i)
        window[(size_t) i] = 0.5f - 0.5f * std::cos (juce::MathConstants<float>::twoPi * (float) i / 1024.0f);
}

void GranularSource::prepare (double outputRate)
{
    sr = outputRate;
    reset();
}

void GranularSource::reset()
{
    playhead = 0.0;
    written = 0;
    untilNext = 0.0;
    running = false;
    blend = 0.0f;
    for (auto& g : grains) g.alive = false;
}

float GranularSource::readL (double p) const
{
    // cubic (Catmull-Rom) between the ring's frames
    const double f = std::floor (p);
    const float t = (float) (p - f);
    const auto i = (juce::int64) f;
    auto at = [this] (juce::int64 k) { return ringL[(size_t) (k & (kRing - 1))]; };
    const float a = at (i - 1), b = at (i), c = at (i + 1), d = at (i + 2);
    return b + 0.5f * t * (c - a + t * (2.0f * a - 5.0f * b + 4.0f * c - d + t * (3.0f * (b - c) + d - a)));
}

float GranularSource::readR (double p) const
{
    const double f = std::floor (p);
    const float t = (float) (p - f);
    const auto i = (juce::int64) f;
    auto at = [this] (juce::int64 k) { return ringR[(size_t) (k & (kRing - 1))]; };
    const float a = at (i - 1), b = at (i), c = at (i + 1), d = at (i + 2);
    return b + 0.5f * t * (c - a + t * (2.0f * a - 5.0f * b + 4.0f * c - d + t * (3.0f * (b - c) + d - a)));
}

void GranularSource::fillTo (double upTo, const Pull& pull)
{
    while ((double) written < upTo)
    {
        const int k = (int) juce::jmin ((double) tmpL.size(), std::ceil (upTo - (double) written));
        pull (tmpL.data(), tmpR.data(), k);
        for (int i = 0; i < k; ++i)
        {
            const auto w = (size_t) ((written + i) & (kRing - 1));
            ringL[w] = tmpL[(size_t) i];
            ringR[w] = tmpR[(size_t) i];
        }
        written += k;
    }
}

void GranularSource::spawn()
{
    Grain* g = nullptr;
    for (auto& c : grains) if (! c.alive) { g = &c; break; }
    if (g == nullptr) return;

    const float sizeMs = juce::jlimit (5.0f, 1000.0f, set.sizeMs.load (std::memory_order_relaxed));
    const int len = juce::jmax (16, (int) (sizeMs * 0.001 * sr));
    const float semis = set.pitch.load (std::memory_order_relaxed)
                      + set.pitchSpread.load (std::memory_order_relaxed) * (uni (rng) * 2.0f - 1.0f);
    const double ratio = std::pow (2.0, (double) juce::jlimit (-36.0f, 36.0f, semis) / 12.0);
    const bool rev = uni (rng) < set.reverse.load (std::memory_order_relaxed);
    const double span = (double) len * ratio;               // ring frames the grain passes over

    // around the playhead, never past what has been read in, never into what the ring forgot
    const double spray = (double) set.sprayMs.load (std::memory_order_relaxed) * 0.001 * sr;
    double start = playhead + spray * (double) (uni (rng) * 2.0f - 1.0f);
    const double newest = (double) written - 3.0 - span;
    const double oldest = (double) written - (double) kRing + 4.0 + 2.0 * sr;   // (a margin of 2 s the ring keeps)
    start = juce::jlimit (juce::jmin (oldest, newest), newest, start);

    g->alive = true;
    g->age = 0;
    g->len = len;
    g->inc = rev ? -ratio : ratio;
    g->pos = rev ? start + span : start;
    const float pan = juce::jlimit (-1.0f, 1.0f, set.stereo.load (std::memory_order_relaxed) * (uni (rng) * 2.0f - 1.0f));
    g->gl = std::sqrt (0.5f * (1.0f - pan)) * 1.41421356f;
    g->gr = std::sqrt (0.5f * (1.0f + pan)) * 1.41421356f;
}

void GranularSource::render (float* outL, float* outR, int n, double outputRate, const Pull& pull, bool songEnded)
{
    sr = outputRate;
    const bool want = set.on.load (std::memory_order_relaxed);
    if (! running && ! want)
    {
        pull (outL, outR, n);   // the plain song
        return;
    }
    if (! running)
    {
        // start where the song is: the ring begins here
        running = true;
        playhead = 0.0;
        written = 0;
        untilNext = 0.0;
        blend = 0.0f;
        for (auto& g : grains) g.alive = false;
    }

    const float scan = want ? juce::jlimit (0.0f, 4.0f, set.scan.load (std::memory_order_relaxed)) : 1.0f;
    const float pitchMax = std::abs (set.pitch.load (std::memory_order_relaxed)) + set.pitchSpread.load (std::memory_order_relaxed);
    const double maxRatio = std::pow (2.0, juce::jlimit (0.0, 36.0, (double) pitchMax) / 12.0);
    const double grainFrames = juce::jlimit (5.0f, 1000.0f, set.sizeMs.load (std::memory_order_relaxed)) * 0.001 * sr;
    const double ahead = want ? grainFrames * maxRatio + (double) set.sprayMs.load (std::memory_order_relaxed) * 0.001 * sr + 256.0
                              : 0.0;   // (switched off: play out what is in the ring, read nothing more)
    if (want && ! songEnded)
        fillTo (playhead + (double) n * scan + ahead + 4.0, pull);

    const float density = juce::jlimit (0.5f, 400.0f, set.density.load (std::memory_order_relaxed));
    const float overlap = juce::jmax (1.0f, density * (float) (grainFrames / sr));
    const float grainGain = 1.0f / std::sqrt (overlap);
    const float mix = juce::jlimit (0.0f, 1.0f, set.mix.load (std::memory_order_relaxed));
    const float blendStep = 1.0f / (0.03f * (float) sr);
    const double period = sr / density;

    for (int i = 0; i < n; ++i)
    {
        blend = want ? juce::jmin (1.0f, blend + blendStep) : juce::jmax (0.0f, blend - blendStep);

        if (want && (untilNext -= 1.0) <= 0.0)
        {
            spawn();
            untilNext += period * (0.5 + (double) uni (rng));   // a little irregular, as grains are
        }

        float gl = 0.0f, gr = 0.0f;
        for (auto& g : grains)
        {
            if (! g.alive) continue;
            const float wpos = (float) g.age / (float) g.len * 1024.0f;
            const int wi = juce::jmin (1023, (int) wpos);
            const float w = window[(size_t) wi] + (wpos - (float) wi) * (window[(size_t) wi + 1] - window[(size_t) wi]);
            gl += readL (g.pos) * w * g.gl;
            gr += readR (g.pos) * w * g.gr;
            g.pos += g.inc;
            if (++g.age >= g.len) g.alive = false;
        }
        gl *= grainGain;
        gr *= grainGain;

        // the song itself at the playhead (Mix below 100 %, and the glide in and out)
        const bool haveDry = playhead < (double) written - 2.0;
        if (! want && ! haveDry)
        {
            // switched off and the ring played out: the plain song from here on, without a gap
            pull (outL + i, outR + i, n - i);
            running = false;
            return;
        }
        const float dl = haveDry ? readL (playhead) : 0.0f;
        const float dr = haveDry ? readR (playhead) : 0.0f;
        const float wet = blend * mix;
        outL[i] = gl * wet + dl * (1.0f - wet);
        outR[i] = gr * wet + dr * (1.0f - wet);

        if (haveDry) playhead += scan;
    }

    // switched off and the ring played out: back to the plain song
    if (! want && blend <= 0.0f && (double) written - playhead < 2.0)
        running = false;
}
}
