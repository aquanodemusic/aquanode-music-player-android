// Aquanode Music - the Granulator at the playhead: the song (after Resample) goes into a ring,
// a playhead moves through it at Scan speed, and grains read around the playhead make the sound.
// Audio thread only, except the settings (atomics).
#pragma once

#include <JuceHeader.h>
#include <array>
#include <atomic>
#include <functional>
#include <random>
#include <vector>

namespace aqm
{
struct GranularSettings
{
    std::atomic<bool> on { false };
    std::atomic<float> sizeMs { 80.0f }, density { 25.0f }, sprayMs { 60.0f }, scan { 1.0f },
                       pitch { 0.0f }, pitchSpread { 0.0f }, stereo { 0.5f }, reverse { 0.0f }, mix { 1.0f };
};

class GranularSource
{
public:
    using Pull = std::function<void (float*, float*, int)>;   // n frames of the song, after Resample

    explicit GranularSource (GranularSettings& s);

    void prepare (double outputRate);
    void reset();                    // (a seek, a new song)
    bool active() const { return running; }
    // frames taken from the song but not yet played (the position shown is this much behind)
    double framesAhead() const { return running ? juce::jmax (0.0, (double) written - playhead) : 0.0; }
    bool drained() const { return ! running || (double) written - playhead < 3.0; }

    void render (float* outL, float* outR, int n, double outputRate, const Pull& pull, bool songEnded);

private:
    struct Grain
    {
        double pos { 0.0 }, inc { 1.0 };
        int age { 0 }, len { 0 };
        float gl { 1.0f }, gr { 1.0f };
        bool alive { false };
    };

    static constexpr int kRing = 1 << 19;   // ~11 s at 48 kHz
    static constexpr int kGrains = 64;
    float readL (double p) const;
    float readR (double p) const;
    void fillTo (double upTo, const Pull& pull);
    void spawn();

    GranularSettings& set;
    double sr { 48000.0 };
    std::vector<float> ringL, ringR;
    std::vector<float> tmpL, tmpR;
    std::array<float, 1025> window {};
    std::array<Grain, kGrains> grains;
    double playhead { 0.0 };       // in ring-stream frames
    juce::int64 written { 0 };
    double untilNext { 0.0 };
    bool running { false };
    float blend { 0.0f };          // 0 = straight playback at the playhead, 1 = grains (switching glides)
    std::mt19937 rng { 12345 };
    std::uniform_real_distribution<float> uni { 0.0f, 1.0f };
};
}
