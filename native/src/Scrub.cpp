#include "Scrub.h"

namespace aqm
{

void LiveScrub::prepare (double outputRate, int overlapFactor)
{
    rate = outputRate;
    order = outputRate > 60000.0 ? 13 : 12;
    size = 1 << order;
    overlap = overlapFactor >= 8 ? 8 : 4;
    hop = size / overlap;
    fft = std::make_unique<juce::dsp::FFT> (order);
    win.resize ((size_t) size);
    for (int i = 0; i < size; ++i)
        win[(size_t) i] = (float) (0.5 - 0.5 * std::cos (juce::MathConstants<double>::twoPi * i / size));   // periodic Hann
    const auto bins = (size_t) size / 2 + 1;
    for (int c = 0; c < 2; ++c)
    {
        a[c].assign ((size_t) size, {});
        b[c].assign ((size_t) size, {});
        fa[c].assign ((size_t) size, {});
        fb[c].assign ((size_t) size, {});
        fx[c].assign ((size_t) size, {});
        ola[c].assign ((size_t) size, 0.0f);
        ready[c].assign ((size_t) hop, 0.0f);
        avgPow[c].assign (bins, 0.0f);
        mag[c].assign (bins, 0.0f);
        x[0][c].assign ((size_t) size, {});
        x[1][c].assign ((size_t) size, {});
    }
    spec.assign ((size_t) size, {});
    tmp.assign ((size_t) size, {});
    synPhase.assign (bins, 0.0f);
    refA.assign (bins, 0.0f);
    ipd.assign (bins, 0.0f);
    alpha.assign (bins, 0.0f);
    adv.assign (bins, 0.0f);
    both.assign (bins, 0.0f);
    freq.assign (bins, 0.0f);
    tonal.assign (bins, 0);
    peaks.reserve ((size_t) size / 4);
    readIdx = 1 << 30;
    first = true;
    smoothedBefore = false;
    passLeft = 0.0;
    onsetAvg = 0.0f;
    onsetBlocks = 0;
}

static inline float wrapPi (float x)
{
    constexpr float twoPi = juce::MathConstants<float>::twoPi;
    x = std::fmod (x + juce::MathConstants<float>::pi, twoPi);
    if (x < 0.0f) x += twoPi;
    return x - juce::MathConstants<float>::pi;
}

void LiveScrub::stereoFrame()
{
    const int bins = size / 2 + 1;
    constexpr float twoPi = juce::MathConstants<float>::twoPi;
    // (JUCE's FFT works out of place)
    for (int c = 0; c < 2; ++c)
    {
        fft->perform (a[c].data(), fa[c].data(), false);
        fft->perform (b[c].data(), fb[c].data(), false);
    }

    // every bin: the two channels' levels, their phase difference, and one phase for both (blended by
    // their power: the louder channel's, the middle for equal ones) - and how far it turns in one hop
    float maxMag = 0.0f;
    for (int k = 0; k < bins; ++k)
    {
        const auto& l = fa[0][(size_t) k];
        const auto& r = fa[1][(size_t) k];
        const float pl = std::norm (l), pr = std::norm (r);
        mag[0][(size_t) k] = std::sqrt (pl);
        mag[1][(size_t) k] = std::sqrt (pr);
        const float al = pr / (pl + pr + 1.0e-30f);
        const float phL = std::arg (l);
        const float d = wrapPi (std::arg (r) - phL);
        alpha[(size_t) k] = al;
        ipd[(size_t) k] = d;
        refA[(size_t) k] = phL + al * d;

        const auto& lb = fb[0][(size_t) k];
        const auto& rb = fb[1][(size_t) k];
        const float plb = std::norm (lb), prb = std::norm (rb);
        const float alb = prb / (plb + prb + 1.0e-30f);
        const float phLb = std::arg (lb);
        const float refB = phLb + alb * wrapPi (std::arg (rb) - phLb);

        const float expected = twoPi * (float) k * (float) hop / (float) size;
        adv[(size_t) k] = expected + wrapPi (refB - refA[(size_t) k] - expected);
        freq[(size_t) k] = adv[(size_t) k] * (float) size / (twoPi * (float) hop);   // in bins
    }

    // Smooth: the magnitudes are those of the slice - this frame and two from elsewhere in it, their
    // power averaged, then followed over about half the slice (each channel its own)
    if (smoothing)
    {
        const float kk = (float) (1.0 - std::exp (-(double) hop / juce::jmax (1.0, 0.5 * smooth * rate)));
        const bool fresh = first || ! smoothedBefore;   // (switched on mid-scrub: starts from here)
        smoothedBefore = true;
        for (int c = 0; c < 2; ++c)
        {
            fft->perform (x[0][c].data(), fx[0].data(), false);
            fft->perform (x[1][c].data(), fx[1].data(), false);
            auto& acc = avgPow[c];
            for (int k = 0; k < bins; ++k)
            {
                const float m = mag[c][(size_t) k];
                const float pw = (m * m + std::norm (fx[0][(size_t) k]) + std::norm (fx[1][(size_t) k])) / 3.0f;
                auto& a2 = acc[(size_t) k];
                a2 = fresh ? pw : a2 + kk * (pw - a2);
                mag[c][(size_t) k] = std::sqrt (a2);
            }
        }
    }
    else
        smoothedBefore = false;

    for (int k = 0; k < bins; ++k)
    {
        both[(size_t) k] = std::sqrt (mag[0][(size_t) k] * mag[0][(size_t) k] + mag[1][(size_t) k] * mag[1][(size_t) k]);
        maxMag = juce::jmax (maxMag, both[(size_t) k]);
    }

    auto& ph = synPhase;
    if (first)
    {
        // landed: the phases as they are in the song here
        for (int k = 0; k < bins; ++k) ph[(size_t) k] = refA[(size_t) k];
    }
    else
    {
        // the partials (peaks) go on at their own frequency; the bins around a peak keep their phase
        // relation to it, as in the frame
        peaks.clear();
        const float floor = maxMag * 1.0e-4f;
        const auto& m = both;
        for (int k = 2; k < bins - 2; ++k)
        {
            const float v = m[(size_t) k];
            if (v > floor && v > m[(size_t) k - 1] && v >= m[(size_t) k + 1] && v > m[(size_t) k - 2] && v >= m[(size_t) k + 2])
                peaks.push_back (k);
        }
        if (care)
        {
            // Stretch: a tone is a peak whose neighbours agree on its frequency (noise's don't)
            for (int kp : peaks)
            {
                const float f = freq[(size_t) kp];
                tonal[(size_t) kp] = std::abs (f - (float) kp) < 1.0f
                                     && std::abs (freq[(size_t) kp - 1] - f) < 0.3f
                                     && std::abs (freq[(size_t) kp + 1] - f) < 0.3f;
            }
        }
        // noise's phases: their own way on, loosened (Stretch, the slower the more). While an attack passes
        // at the song's own speed they are the song's (the frames lie a hop apart as in the song, so they
        // add up to the hit as it is); the tones go on undisturbed
        const bool passing = care && passLeft > 0.0;
        const float jitter = care ? loose * juce::MathConstants<float>::pi : 0.0f;
        auto onward = [&] (int k)
        {
            if (passing) { ph[(size_t) k] = refA[(size_t) k]; return; }
            float p = ph[(size_t) k] + adv[(size_t) k];
            if (jitter > 0.0f) p += jitter * (2.0f * rng.nextFloat() - 1.0f);
            ph[(size_t) k] = wrapPi (p);
        };
        if (peaks.empty())
        {
            for (int k = 0; k < bins; ++k)
            {
                if (care) onward (k);
                else ph[(size_t) k] = wrapPi (ph[(size_t) k] + adv[(size_t) k]);
            }
        }
        else
        {
            for (int kp : peaks)
            {
                if (care && ! tonal[(size_t) kp]) onward (kp);
                else ph[(size_t) kp] = wrapPi (ph[(size_t) kp] + adv[(size_t) kp]);
            }
            size_t pi = 0;
            for (int k = 0; k < bins; ++k)
            {
                // the nearest peak (the regions end half way between two peaks)
                while (pi + 1 < peaks.size() && std::abs (peaks[pi + 1] - k) <= std::abs (peaks[pi] - k)) ++pi;
                const int kp = peaks[pi];
                if (k == kp) continue;
                // (Stretch) locked only to a tone, and only where this bin hears that tone
                if (care && (! tonal[(size_t) kp] || std::abs (freq[(size_t) k] - freq[(size_t) kp]) > 0.5f))
                    onward (k);
                else
                    ph[(size_t) k] = wrapPi (ph[(size_t) kp] + refA[(size_t) k] - refA[(size_t) kp]);
            }
        }

    }

    // the new frames: each channel's magnitudes as they are at the read position, with the carried-on
    // phase and the channel's own phase difference to it (the song's stereo, as it is there)
    // Hann in and out add up to 1.5 at 75 % overlap, 3 at 87.5 %
    const float norm = 1.0f / (0.375f * (float) overlap);
    for (int c = 0; c < 2; ++c)
    {
        for (int k = 0; k < bins; ++k)
        {
            const float side = c == 0 ? -alpha[(size_t) k] * ipd[(size_t) k] : (1.0f - alpha[(size_t) k]) * ipd[(size_t) k];
            spec[(size_t) k] = std::polar (mag[c][(size_t) k], ph[(size_t) k] + side);
        }
        for (int k = bins; k < size; ++k)
            spec[(size_t) k] = std::conj (spec[(size_t) (size - k)]);
        fft->perform (spec.data(), tmp.data(), true);
        auto& o = ola[c];
        for (int i = 0; i < size; ++i)
            o[(size_t) i] += tmp[(size_t) i].real() * win[(size_t) i] * norm;
    }
}

} // namespace aqm
