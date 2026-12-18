// Aquanode Music - the output's limiter: nothing ever passes the ceiling (0.95), and it never clips.
//
// It sees each peak 4 ms ahead (the sound comes out 4 ms later) and lowers the gain towards it in a smooth
// curve, so the waveform keeps its shape: turned down, never shaved flat (a wave cut flat at the ceiling
// is a crackle all up the highs, wherever the loud part of the sound was). Once down, the gain holds
// there 15 ms, then comes back up over the Time (150 ms unless set, 1 ms - 5 s): between the peaks of a
// bass (a 33 Hz one has its next peak 15 ms later) it does not rise and fall again, which would wobble
// the bass into a buzz. (A Time shorter than 15 ms holds only that long, 4 ms the least.) Stereo-linked.
// Below the ceiling it does nothing at all but the 4 ms.
//
// How it is sure: the gain each sample needs (ceiling / its peak) goes through the smallest of the last H
// samples (the hold, H >= L), is released slowly upwards (down at once), then averaged over the last L;
// the sound is delayed L - 1 samples. Every value averaged for a sample's moment is at most the gain that
// sample needs (the hold covers it, the release only ever lags below), so the average is too - and an
// average of minimums has no corners: the gain never moves fast.
//
// gLimiterMode picks the output's (and the recorder's) limiter: 0 this one, 1 the classic one of 1.7.1
// (Aquanode Modular's SafetyLimiter: at once, sample by sample - it clips the peaks, which crackles),
// 2 none (only the last clip at full scale). gLimiterTimeMs is this one's Time.
#pragma once

#include <JuceHeader.h>
#include <vector>

namespace aqm
{

inline std::atomic<int> gLimiterMode { 0 };            // 0: SmoothLimiter, 1: the classic SafetyLimiter, 2: none
inline std::atomic<float> gLimiterTimeMs { 150.0f };   // SmoothLimiter's Time

struct SmoothLimiter
{
    static constexpr float kMinTimeMs = 1.0f, kMaxTimeMs = 5000.0f, kDefaultTimeMs = 150.0f;
    float ceiling { 0.95f };

    // (ready for 48 kHz from the start: the output may never be prepared at that rate)
    SmoothLimiter() { prepare (48000.0); }

    void prepare (double sr)
    {
        rate = juce::jmax (8000.0, sr);
        len = juce::jmax (8, (int) std::lround (0.004 * rate));
        maxHold = juce::jmax (len, (int) std::lround (0.015 * rate));
        delayL.assign ((size_t) len, 0.0f);
        delayR.assign ((size_t) len, 0.0f);
        mins.assign ((size_t) len, 1.0f);
        dequeVal.assign ((size_t) maxHold + 1, 1.0f);
        dequeIdx.assign ((size_t) maxHold + 1, 0);
        setTime (timeMs);
        reset();
    }

    // how long it takes to come back up after the hold (ms; the hold is never longer than this)
    void setTime (float ms)
    {
        timeMs = std::isfinite (ms) ? juce::jlimit (kMinTimeMs, kMaxTimeMs, ms) : kDefaultTimeMs;
        releaseCoef = 1.0f - std::exp (-1.0f / (timeMs * 0.001f * (float) rate));
        hold = juce::jlimit (len, maxHold, (int) std::lround (timeMs * 0.001 * rate));
    }
    float time() const { return timeMs; }

    void reset()
    {
        std::fill (delayL.begin(), delayL.end(), 0.0f);
        std::fill (delayR.begin(), delayR.end(), 0.0f);
        std::fill (mins.begin(), mins.end(), 1.0f);
        pos = 0;
        t = 0;
        released = 1.0f;
        sum = (double) len;
        head = tail = 0;
    }

    // one stereo sample in, the one from L - 1 samples ago out (turned down if it must be)
    void process (float& l, float& r)
    {
        if (len == 0) return;
        float peak = juce::jmax (std::abs (l), std::abs (r));
        if (! std::isfinite (peak)) { reset(); l = r = 0.0f; return; }
        const float need = peak > ceiling ? ceiling / peak : 1.0f;

        // the smallest of the last hold: a deque of rising values (oldest first)
        const int cap = maxHold + 1;
        while (head != tail && dequeVal[(size_t) ((tail + cap - 1) % cap)] >= need)
            tail = (tail + cap - 1) % cap;
        dequeVal[(size_t) tail] = need;
        dequeIdx[(size_t) tail] = t;
        tail = (tail + 1) % cap;
        while (dequeIdx[(size_t) head] <= t - hold) head = (head + 1) % cap;
        const float held = dequeVal[(size_t) head];

        // down at once, back up over the Time
        released = held < released ? held : released + releaseCoef * (held - released);
        const float m = released;

        // the average of the last len of those
        sum += (double) m - (double) mins[(size_t) pos];
        mins[(size_t) pos] = m;
        const float gain = juce::jmin (1.0f, (float) (sum / (double) len));

        // the sound, len - 1 samples late
        const int out = (pos + 1) % len;
        const float dl = delayL[(size_t) out], dr = delayR[(size_t) out];
        delayL[(size_t) pos] = l;
        delayR[(size_t) pos] = r;
        pos = out;
        ++t;
        // (now and then the running sum starts over from its values: no drift)
        if ((t & 0xffff) == 0)
        {
            sum = 0.0;
            for (float v : mins) sum += (double) v;
        }
        l = dl * gain;
        r = dr * gain;
    }

    int latency() const { return len - 1; }

private:
    int len { 0 }, hold { 0 }, maxHold { 0 }, pos { 0 }, head { 0 }, tail { 0 };
    int64_t t { 0 };
    double rate { 48000.0 };
    float released { 1.0f }, releaseCoef { 0.0f }, timeMs { kDefaultTimeMs };
    double sum { 0.0 };
    std::vector<float> delayL, delayR, mins, dequeVal;
    std::vector<int64_t> dequeIdx;
};

} // namespace aqm
