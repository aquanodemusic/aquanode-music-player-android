// Aquanode Music - the app's own slot modules: Reroute Send / Reroute Return (a feedback loop
// across slots) and Record (what reaches slot 5, written to a FLAC file as it comes).
#include "AppModules.h"
#include "Modules/Shared/SafetyLimiter.h"
#include "SmoothLimiter.h"
#include <cstdio>
#include <unistd.h>

namespace aqm
{
using namespace aquanode;

//==============================================================================
// the loop bus: Send writes, Return reads (both on the audio thread)
//==============================================================================
namespace
{
    struct LoopBus
    {
        static constexpr int kSize = 1 << 17;   // 2.7 s at 48 kHz
        std::vector<StereoFrame> ring = std::vector<StereoFrame> ((size_t) kSize, StereoFrame { 0.0f, 0.0f });
        int pos { 0 };
        std::atomic<bool> clearRequest { true };
        void clearIfAsked()
        {
            if (clearRequest.exchange (false, std::memory_order_acq_rel))
                std::fill (ring.begin(), ring.end(), StereoFrame { 0.0f, 0.0f });
        }
    };
    LoopBus& bus() { static LoopBus b; return b; }
}

class LoopSendModule final : public SynthModule
{
public:
    LoopSendModule() { bus().clearRequest.store (true); }
    ~LoopSendModule() override { bus().clearRequest.store (true); }

    void processSample (const StereoFrame* in, StereoFrame* out) override
    {
        auto& b = bus();
        b.clearIfAsked();
        const float lvl = param (0) * 0.01f;
        b.ring[(size_t) b.pos] = { in[0][0] * lvl, in[0][1] * lvl };
        b.pos = (b.pos + 1) & (LoopBus::kSize - 1);
        out[0] = in[0];
    }

    static ModuleDescriptor descriptor()
    {
        ModuleDescriptor d;
        d.typeId = "loop.send";
        d.displayName = "Reroute Send";
        d.description = "Sends what reaches it back to a Reroute Return in an earlier slot: the slots between them run in a loop. "
                        "The sound itself passes on unchanged.";
        d.section = ModuleSection::Utility;
        d.sockets = { audioIn ("audioIn", "Audio In"), audioOut ("audioOut", "Audio Out") };
        d.params = { makeRotary ("send", "Send", 0.0f, 100.0f, 100.0f, 0, "%") };
        return d;
    }
};

class LoopReturnModule final : public SynthModule
{
public:
    void prepare (double sr) override { SynthModule::prepare (sr); reset(); }
    void reset() override { lpL = lpR = 0.0f; delay = -1.0; }

    void processSample (const StereoFrame* in, StereoFrame* out) override
    {
        auto& b = bus();
        b.clearIfAsked();
        const float fb = param (0) * 0.01f;
        const double want = juce::jlimit (1.0, (double) LoopBus::kSize - 4.0, (double) param (1) * 0.001 * sampleRate);
        if (delay < 0.0) delay = want;
        delay += (want - delay) * glide;                  // a turned Delay glides (no clicks)
        // read `delay` samples behind where the Send writes next (fractional, linear)
        const double rp = (double) b.pos - delay;
        const double fl = std::floor (rp);
        const float t = (float) (rp - fl);
        const int i0 = ((int) fl) & (LoopBus::kSize - 1);
        const int i1 = (i0 + 1) & (LoopBus::kSize - 1);
        float l = b.ring[(size_t) i0][0] + t * (b.ring[(size_t) i1][0] - b.ring[(size_t) i0][0]);
        float r = b.ring[(size_t) i0][1] + t * (b.ring[(size_t) i1][1] - b.ring[(size_t) i0][1]);
        // Damp: a gentle low-pass on each pass; then a soft limit, so a loop never runs away
        const float c = 1.0f - std::exp (-juce::MathConstants<float>::twoPi * param (2) / (float) sampleRate);
        lpL += c * (l - lpL);
        lpR += c * (r - lpR);
        l = soft (lpL) * fb;
        r = soft (lpR) * fb;
        if (! std::isfinite (l) || ! std::isfinite (r)) { l = r = 0.0f; lpL = lpR = 0.0f; }
        out[0] = { in[0][0] + l, in[0][1] + r };
    }

    static ModuleDescriptor descriptor()
    {
        ModuleDescriptor d;
        d.typeId = "loop.return";
        d.displayName = "Reroute Return";
        d.description = "Brings back what a Reroute Send in a later slot sends, mixed into the sound here: the slots between "
                        "them run in a loop. Feedback sets how much comes round, Delay how long a round takes, Damp darkens "
                        "each pass; a soft limit keeps the loop from running away.";
        d.section = ModuleSection::Utility;
        d.sockets = { audioIn ("audioIn", "Audio In"), audioOut ("audioOut", "Audio Out") };
        d.params = {
            makeRotary ("feedback", "Feedback", 0.0f, 100.0f, 50.0f, 0, "%"),
            makeRotary ("delay", "Delay", 0.1f, 2000.0f, 120.0f, 0, "ms", true),
            makeRotary ("damp", "Damp", 300.0f, 20000.0f, 9000.0f, 0, "Hz", true)
        };
        return d;
    }

private:
    static float soft (float x) { return x / std::sqrt (1.0f + 0.25f * x * x); }   // ~x below 1, never past 2
    float lpL { 0.0f }, lpR { 0.0f };
    double delay { -1.0 };
    const double glide { 0.0005 };
};

AQUANODE_REGISTER_MODULE (LoopSendModule, LoopSendModule::descriptor)
AQUANODE_REGISTER_MODULE (LoopReturnModule, LoopReturnModule::descriptor)

//==============================================================================
// Record
//==============================================================================
// A plain file stream for the take. juce::FileOutputStream on Android asks the Java media scanner
// about the file on every flush (through JNI, from our writer thread, with JUCE's Java side never
// set up) -- that aborted the app when a recording ended. The take lives in the app's private
// folder and is handed to the media store by the app, so nothing needs scanning here.
namespace
{
class PlainFileOutputStream final : public juce::OutputStream
{
public:
    explicit PlainFileOutputStream (const juce::File& f) : fp (std::fopen (f.getFullPathName().toRawUTF8(), "wb")) {}
    ~PlainFileOutputStream() override
    {
        if (fp != nullptr) { std::fflush (fp); ::fsync (fileno (fp)); std::fclose (fp); }
    }
    bool failedToOpen() const noexcept { return fp == nullptr; }
    void flush() override { if (fp != nullptr) std::fflush (fp); }
    juce::int64 getPosition() override { return fp != nullptr ? (juce::int64) ftello (fp) : 0; }
    bool setPosition (juce::int64 pos) override { return fp != nullptr && fseeko (fp, (off_t) pos, SEEK_SET) == 0; }
    bool write (const void* data, size_t n) override { return fp != nullptr && std::fwrite (data, 1, n, fp) == n; }
private:
    FILE* fp = nullptr;
};
}

Recorder& Recorder::instance() { static Recorder r; return r; }

Recorder::~Recorder()
{
    stopRequest.store (true);
    if (thread.joinable()) thread.join();
}

bool Recorder::start (const juce::File& file, double sr, double maxSeconds)
{
    if (state.load() == Recording || state.load() == Finishing) return false;
    if (thread.joinable()) thread.join();

    file.deleteFile();
    auto plain = std::make_unique<PlainFileOutputStream> (file);
    if (plain->failedToOpen()) { state.store (Failed); return false; }
    std::unique_ptr<juce::OutputStream> os = std::move (plain);
    juce::FlacAudioFormat flac;
    auto w = flac.createWriterFor (os, juce::AudioFormatWriterOptions{}
                                          .withSampleRate (sr)
                                          .withNumChannels (2)
                                          .withBitsPerSample (24));
    if (w == nullptr) { state.store (Failed); return false; }
    writer = std::move (w);
    rate = sr;
    maxFrames = (juce::int64) (maxSeconds * sr);
    written.store (0);
    queued = 0;
    stopRequest.store (false);
    fifo.reset (new FrameFifo (1 << 18));
    state.store (Recording);
    thread = std::thread ([this] { writerLoop(); });
    return true;
}

void Recorder::stop()
{
    stopRequest.store (true);
}

void Recorder::push (const StereoFrame& f)   // audio thread
{
    if (state.load (std::memory_order_relaxed) != Recording || stopRequest.load (std::memory_order_relaxed)) return;
    if (queued >= maxFrames) { stopRequest.store (true); return; }   // 3:00 reached
    if (fifo->freeSpace() > 0)
    {
        fifo->push (&f[0], &f[1], 1);
        ++queued;
    }
}

void Recorder::writerLoop()
{
    std::vector<float> l (4096), r (4096);
    for (;;)
    {
        const int n = fifo->pop (l.data(), r.data(), (int) l.size());
        if (n > 0)
        {
            const float* chans[2] = { l.data(), r.data() };
            writer->writeFromFloatArrays (chans, 2, n);
            written.fetch_add (n);
            continue;
        }
        if (stopRequest.load())
        {
            // whatever is still on its way, then the file is finished (its header written)
            int m;
            while ((m = fifo->pop (l.data(), r.data(), (int) l.size())) > 0)
            {
                const float* chans[2] = { l.data(), r.data() };
                writer->writeFromFloatArrays (chans, 2, m);
                written.fetch_add (m);
            }
            state.store (Finishing);
            writer.reset();
            state.store (written.load() > 0 ? Done : Failed);
            return;
        }
        std::this_thread::sleep_for (std::chrono::milliseconds (20));
    }
}

void Recorder::acknowledge()
{
    if (state.load() == Done || state.load() == Failed) state.store (Idle);
}

class RecordModule final : public SynthModule
{
public:
    void prepare (double sr) override
    {
        SynthModule::prepare (sr);
        limiter.prepare (sr);
        classic.prepare (sr);
    }
    void reset() override { limiter.reset(); classic.reset(); }

    void processSample (const StereoFrame* in, StereoFrame* out) override
    {
        // the file gets the same safety as the speakers: what goes over 0.95 is turned down smoothly as
        // at the output (SmoothLimiter.h, 4 ms late), never clipped (what passes on is untouched: the
        // output's own limiter follows)
        StereoFrame f = in[0];
        const int lm = gLimiterMode.load (std::memory_order_relaxed);
        if (lm != modeNow) { limiter.reset(); classic.reset(); modeNow = lm; }
        if (const float tm = gLimiterTimeMs.load (std::memory_order_relaxed); tm != limiter.time()) limiter.setTime (tm);
        if (lm == 1) classic.process (f[0], f[1]);
        else if (lm == 0) limiter.process (f[0], f[1]);
        else for (auto& v : f) v = std::isfinite (v) ? juce::jlimit (-1.0f, 1.0f, v) : 0.0f;   // (Off: the file's own full scale)
        Recorder::instance().push (f);
        out[0] = in[0];
    }

    static ModuleDescriptor descriptor()
    {
        ModuleDescriptor d;
        d.typeId = "rec.flac";
        d.displayName = "Record";
        d.description = "Records what reaches it (the song with Resample and every effect before it), up to 3 minutes, "
                        "and saves it as a FLAC file in Music/AquanodeMusic. Loud peaks are kept below full scale "
                        "as you hear them, never clipped.";
        d.section = ModuleSection::Utility;
        d.sockets = { audioIn ("audioIn", "Audio In"), audioOut ("audioOut", "Audio Out") };
        return d;
    }

private:
    SmoothLimiter limiter;
    aquanode::SafetyLimiter classic;
    int modeNow { -1 };
};

AQUANODE_REGISTER_MODULE (RecordModule, RecordModule::descriptor)
}
