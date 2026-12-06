#include "Ahead.h"
#include "Engine.h"

namespace aqm
{

void SongAhead::want (const juce::String& p)
{
    if (p.isEmpty()) { stop(); return; }
    if (p == path && (worker.joinable() || finished.load())) return;
    stop();
    path = p;
    worker = std::thread ([this, p] { run (p); });
}

void SongAhead::stop()
{
    cancel.store (true);
    if (worker.joinable()) worker.join();
    cancel.store (false);
    std::lock_guard<std::mutex> lk (mutex);
    decoded.store (0);
    length.store (0);
    finished.store (false);
    data.clear();
    data.shrink_to_fit();
    path = {};
}

float SongAhead::progress() const
{
    const auto len = length.load();
    if (finished.load()) return 1.0f;
    return len > 0 ? (float) ((double) decoded.load() / (double) len) : 0.0f;
}

void SongAhead::run (juce::String p)
{
    juce::AudioFormatManager fm;
    fm.registerFormat (new juce::WavAudioFormat(), true);
    fm.registerFormat (new juce::FlacAudioFormat(), false);
   #if JUCE_USE_MP3AUDIOFORMAT
    fm.registerFormat (new juce::MP3AudioFormat(), false);
   #endif
    const juce::File f (p);
    std::unique_ptr<juce::AudioFormatReader> r;
    if (f.existsAsFile())
    {
        r.reset (fm.createReaderFor (f));
        if (r == nullptr)   // (a /proc/self/fd/ path has no extension to go by: every format tries)
            if (auto in = f.createInputStream())
                r.reset (fm.createReaderFor (std::unique_ptr<juce::InputStream> (std::move (in))));
    }
    if (r == nullptr || r->lengthInSamples <= 0 || r->sampleRate <= 0.0) { finished.store (true); return; }

    const double fr = r->sampleRate;
    const int D = juce::jmax (1, (int) std::floor (fr / 10000.0));   // 44.1 / 48 kHz: 4
    const double outRate = fr / D;
    const int64_t len = r->lengthInSamples;
    const int64_t outLen = juce::jmin (len / D, (int64_t) (outRate * 1800.0));
    data.assign ((size_t) outLen, 0);
    rate.store (outRate);
    length.store (outLen);

    // the lowpass before keeping every D-th sample: a Blackman-windowed sinc at 4.7 kHz
    const int M = 16 * D, taps = 2 * M + 1;
    std::vector<float> h ((size_t) taps);
    {
        const double fc = juce::jmin (0.45 / D, 4700.0 / fr);
        double sum = 0.0;
        for (int k = 0; k < taps; ++k)
        {
            const double n = k - M;
            const double sinc = n == 0 ? 2.0 * fc : std::sin (juce::MathConstants<double>::twoPi * fc * n) / (juce::MathConstants<double>::pi * n);
            const double w = 0.42 - 0.5 * std::cos (juce::MathConstants<double>::twoPi * k / (taps - 1))
                                  + 0.08 * std::cos (2.0 * juce::MathConstants<double>::twoPi * k / (taps - 1));
            h[(size_t) k] = (float) (sinc * w);
            sum += sinc * w;
        }
        for (auto& v : h) v = (float) (v / sum);
    }

    constexpr int chunk = 1 << 16;
    juce::AudioBuffer<float> buf (2, chunk);
    std::vector<float> x ((size_t) M, 0.0f);   // the mono input; x[0] is input sample xBase (silence before 0)
    int64_t xBase = -M, next = 0;
    auto produce = [&] (bool all)
    {
        while (next < outLen && (all || next * D + M < xBase + (int64_t) x.size()))
        {
            const int64_t at = next * D - M - xBase;
            float acc = 0.0f;
            for (int k = 0; k < taps; ++k)
            {
                const int64_t i = at + k;
                if (i >= 0 && i < (int64_t) x.size()) acc += h[(size_t) k] * x[(size_t) i];
            }
            data[(size_t) next++] = (int16_t) juce::jlimit (-32767.0f, 32767.0f, acc * 32767.0f);
        }
        decoded.store (next, std::memory_order_release);
        // what is used up goes
        const int64_t keep = next * D - M;
        if (keep > xBase)
        {
            const auto drop = (size_t) juce::jmin ((int64_t) x.size(), keep - xBase);
            x.erase (x.begin(), x.begin() + (std::ptrdiff_t) drop);
            xBase += (int64_t) drop;
        }
    };
    for (int64_t pos = 0; pos < len && next < outLen && ! cancel.load(); pos += chunk)
    {
        const int n = (int) juce::jmin ((int64_t) chunk, len - pos);
        buf.clear();
        r->read (&buf, 0, n, pos, true, true);
        const float* L = buf.getReadPointer (0);
        const float* R = r->numChannels > 1 ? buf.getReadPointer (1) : L;
        for (int i = 0; i < n; ++i) x.push_back (0.5f * (L[i] + R[i]));
        produce (false);
    }
    if (! cancel.load())
    {
        produce (true);
        finished.store (true);
    }
}

int SongAhead::rows (float* out, int maxN, double keyLo, double keyHi, int maxOrder, double t0, double dt, int count, double speed)
{
    std::lock_guard<std::mutex> lk (mutex);
    const int64_t dec = decoded.load (std::memory_order_acquire);
    const double sr = rate.load();
    std::fill (out, out + (size_t) maxN * (size_t) count, -120.0f);
    if (dec <= 0 || sr <= 0.0) return count;
    maxOrder = juce::jlimit (10, 14, maxOrder);
    const int n = 1 << maxOrder;
    static thread_local std::vector<float> buf;
    buf.assign ((size_t) n, 0.0f);
    const bool done = finished.load();
    for (int i = 0; i < count; ++i)
    {
        const double t = t0 + i * dt;
        if (t < 0.0) continue;
        const int64_t centre = (int64_t) std::llround (t * sr);
        if (! done && centre + n / 2 > dec) continue;   // (not read yet: stays blank)
        const int64_t start = centre - n / 2;
        for (int k = 0; k < n; ++k)
        {
            const int64_t idx = start + k;
            buf[(size_t) k] = idx >= 0 && idx < dec ? data[(size_t) idx] * (1.0f / 32768.0f) : 0.0f;
        }
        // heard at the Resample's speed: every frequency in it times the speed
        pianoColumn (buf.data(), maxOrder, sr * juce::jlimit (0.25, 4.0, speed), out + (size_t) i * (size_t) maxN, maxN,
                     keyLo, keyHi, juce::jmax (8, maxOrder - 3), true);
    }
    return count;
}

} // namespace aqm
