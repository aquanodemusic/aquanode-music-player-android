#include "Scrub.h"

namespace aqm
{

void LiveScrub::prepare (double outputRate)
{
    rate = outputRate;
    order = outputRate > 60000.0 ? 13 : 12;
    size = 1 << order;
    hop = size / 4;
    fft = std::make_unique<juce::dsp::FFT> (order);
    win.resize ((size_t) size);
    for (int i = 0; i < size; ++i)
        win[(size_t) i] = (float) (0.5 - 0.5 * std::cos (juce::MathConstants<double>::twoPi * i / size));   // periodic Hann
    for (int c = 0; c < 2; ++c)
    {
        a[c].assign ((size_t) size, {});
        b[c].assign ((size_t) size, {});
        ola[c].assign ((size_t) size, 0.0f);
        ready[c].assign ((size_t) hop, 0.0f);
        synPhase[c].assign ((size_t) size / 2 + 1, 0.0f);
        avgPow[c].assign ((size_t) size / 2 + 1, 0.0f);
        x[0][c].assign ((size_t) size, {});
        x[1][c].assign ((size_t) size, {});
    }
    spec.assign ((size_t) size, {});
    fa.assign ((size_t) size, {});
    fb.assign ((size_t) size, {});
    mag.assign ((size_t) size / 2 + 1, 0.0f);
    phA.assign ((size_t) size / 2 + 1, 0.0f);
    adv.assign ((size_t) size / 2 + 1, 0.0f);
    peaks.reserve ((size_t) size / 4);
    readIdx = 1 << 30;
    first = true;
}

static inline float wrapPi (float x)
{
    constexpr float twoPi = juce::MathConstants<float>::twoPi;
    x = std::fmod (x + juce::MathConstants<float>::pi, twoPi);
    if (x < 0.0f) x += twoPi;
    return x - juce::MathConstants<float>::pi;
}

void LiveScrub::channel (int c)
{
    const int bins = size / 2 + 1;
    // (JUCE's FFT works out of place)
    fft->perform (a[c].data(), fa.data(), false);
    fft->perform (b[c].data(), fb.data(), false);

    float maxMag = 0.0f;
    for (int k = 0; k < bins; ++k)
    {
        const auto& x = fa[(size_t) k];
        mag[(size_t) k] = std::abs (x);
        phA[(size_t) k] = std::arg (x);
        maxMag = juce::jmax (maxMag, mag[(size_t) k]);
        // how far each bin's phase turns in one hop: from the two frames, around the bin's own turn
        const float expected = juce::MathConstants<float>::twoPi * (float) k * (float) hop / (float) size;
        const float dphi = std::arg (fb[(size_t) k]) - phA[(size_t) k] - expected;
        adv[(size_t) k] = expected + wrapPi (dphi);
    }

    // Smooth: the magnitudes are those of the slice - this frame and two from elsewhere in it, their
    // power averaged, then followed over about half the slice
    if (smoothing)
    {
        const float k = (float) (1.0 - std::exp (-(double) hop / juce::jmax (1.0, 0.5 * smooth * rate)));
        fft->perform (x[0][c].data(), fb.data(), false);   // (fb is free again: adv is worked out)
        fft->perform (x[1][c].data(), spec.data(), false);  // (spec too, until the new frame is built)
        auto& acc = avgPow[c];
        const bool fresh = first || ! smoothedBefore[c];   // (switched on mid-scrub: starts from here)
        smoothedBefore[c] = true;
        maxMag = 0.0f;
        for (int kk = 0; kk < bins; ++kk)
        {
            const float m = mag[(size_t) kk];
            const float pw = (m * m + std::norm (fb[(size_t) kk]) + std::norm (spec[(size_t) kk])) / 3.0f;
            auto& a2 = acc[(size_t) kk];
            a2 = fresh ? pw : a2 + k * (pw - a2);
            mag[(size_t) kk] = std::sqrt (a2);
            maxMag = juce::jmax (maxMag, mag[(size_t) kk]);
        }
    }
    else
        smoothedBefore[c] = false;

    auto& ph = synPhase[c];
    if (first)
    {
        for (int k = 0; k < bins; ++k) ph[(size_t) k] = phA[(size_t) k];
    }
    else
    {
        // the partials (peaks) go on at their own frequency; the bins around a peak keep their phase
        // relation to it, as in the frame
        peaks.clear();
        const float floor = maxMag * 1.0e-4f;
        for (int k = 2; k < bins - 2; ++k)
        {
            const float m = mag[(size_t) k];
            if (m > floor && m > mag[(size_t) k - 1] && m >= mag[(size_t) k + 1] && m > mag[(size_t) k - 2] && m >= mag[(size_t) k + 2])
                peaks.push_back (k);
        }
        if (peaks.empty())
        {
            for (int k = 0; k < bins; ++k) ph[(size_t) k] = wrapPi (ph[(size_t) k] + adv[(size_t) k]);
        }
        else
        {
            for (int kp : peaks)
                ph[(size_t) kp] = wrapPi (ph[(size_t) kp] + adv[(size_t) kp]);
            size_t pi = 0;
            for (int k = 0; k < bins; ++k)
            {
                // the nearest peak (the regions end half way between two peaks)
                while (pi + 1 < peaks.size() && std::abs (peaks[pi + 1] - k) <= std::abs (peaks[pi] - k)) ++pi;
                const int kp = peaks[pi];
                if (k != kp)
                    ph[(size_t) k] = wrapPi (ph[(size_t) kp] + phA[(size_t) k] - phA[(size_t) kp]);
            }
        }
    }

    // the new frame: the magnitudes as they are at the read position, with the carried-on phases
    for (int k = 0; k < bins; ++k)
        spec[(size_t) k] = std::polar (mag[(size_t) k], ph[(size_t) k]);
    for (int k = bins; k < size; ++k)
        spec[(size_t) k] = std::conj (spec[(size_t) (size - k)]);
    fft->perform (spec.data(), fa.data(), true);

    // Hann in and out at 75 % overlap add up to 1.5
    constexpr float norm = 1.0f / 1.5f;
    auto& o = ola[c];
    for (int i = 0; i < size; ++i)
        o[(size_t) i] += fa[(size_t) i].real() * win[(size_t) i] * norm;
}

} // namespace aqm
