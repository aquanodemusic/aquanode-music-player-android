// Aquanode Music - LiveScrub: the song heard wherever the finger holds it, at the pitch it has.
//
// A phase vocoder that reads the file at any position and any speed, forwards, backwards or not at
// all. Every hop it takes two analysis frames at the read position, one hop of unit-speed time apart,
// and measures each partial's frequency from their phase difference. The partials are then synthesised
// on with that frequency, wherever the read position went. So the speed changes the time and never the
// pitch, and at speed zero the sound holds still: a spectral freeze of that moment. Peaks keep the
// phases of the bins around them (identity phase locking), which keeps a frozen chord from smearing.
//
// Smooth (0 .. 2 s): what is heard is not one moment but a slice of the song that long around the read
// position, blended into one: every hop two more frames are read at random places in the slice, and the
// magnitudes follow the average of all of them (over about half the slice). Held still, the freeze
// is the slice's sound instead of one 85 ms snapshot; at 0 it is exactly as without.
#pragma once

#include <JuceHeader.h>
#include <complex>
#include <vector>

namespace aqm
{

class LiveScrub
{
public:
    // order 12 (4096) at 44.1 / 48 kHz, 13 above
    void prepare (double outputRate);
    // the next frame starts from the sound as it is there (no phases carried over)
    void land() { first = true; }
    void setSmooth (double sliceSeconds) { smooth = juce::jlimit (0.0, 2.0, sliceSeconds); }
    int hopSize() const { return hop; }
    int frameSize() const { return size; }

    // n output samples. frameAt (double fileFrame, float& l, float& r) reads the song (fractional
    // positions included); nextPosition() is asked once a hop for where to read (in file frames);
    // ratio = the file's rate / the output's
    template <typename FrameAt, typename NextPosition>
    void render (float* outL, float* outR, int n, double ratio, FrameAt&& frameAt, NextPosition&& nextPosition)
    {
        for (int i = 0; i < n; ++i)
        {
            if (readIdx >= hop)
            {
                const double pos = nextPosition();
                produce (pos, ratio, frameAt);
                readIdx = 0;
            }
            outL[i] = ready[0][(size_t) readIdx];
            outR[i] = ready[1][(size_t) readIdx];
            ++readIdx;
        }
    }

private:
    template <typename FrameAt>
    void produce (double pos, double ratio, FrameAt& frameAt)
    {
        // the two analysis frames, centred on pos and on one unit-speed hop later, at the output's rate
        const double half = 0.5 * size;
        for (int i = 0; i < size; ++i)
        {
            float l, r;
            frameAt (pos + ((double) i - half) * ratio, l, r);
            a[0][(size_t) i] = l * win[(size_t) i];
            a[1][(size_t) i] = r * win[(size_t) i];
            frameAt (pos + ((double) i - half + hop) * ratio, l, r);
            b[0][(size_t) i] = l * win[(size_t) i];
            b[1][(size_t) i] = r * win[(size_t) i];
        }
        // Smooth: two frames more, somewhere in the slice around pos (for their magnitudes only)
        smoothing = smooth > 0.001;
        if (smoothing)
            for (int e = 0; e < 2; ++e)
            {
                const double off = (rng.nextDouble() - 0.5) * smooth * rate * ratio;
                for (int i = 0; i < size; ++i)
                {
                    float l, r;
                    frameAt (pos + off + ((double) i - half) * ratio, l, r);
                    x[e][0][(size_t) i] = l * win[(size_t) i];
                    x[e][1][(size_t) i] = r * win[(size_t) i];
                }
            }
        for (int c = 0; c < 2; ++c)
            channel (c);
        first = false;

        // hand out the oldest hop, move the overlap-add on
        for (int c = 0; c < 2; ++c)
        {
            std::copy (ola[c].begin(), ola[c].begin() + hop, ready[c].begin());
            std::copy (ola[c].begin() + hop, ola[c].end(), ola[c].begin());
            std::fill (ola[c].end() - hop, ola[c].end(), 0.0f);
        }
    }

    void channel (int c);

    int order = 12, size = 4096, hop = 1024;
    double rate = 48000.0, smooth = 0.0;
    bool smoothing = false;
    std::vector<std::complex<float>> x[2][2];   // (Smooth) the extra frames: [frame][channel]
    std::vector<float> avgPow[2];               // (Smooth) each bin's power, averaged over the slice
    bool smoothedBefore[2] { false, false };
    juce::Random rng;
    std::unique_ptr<juce::dsp::FFT> fft;
    std::vector<float> win;
    std::vector<std::complex<float>> a[2], b[2], spec, fa, fb;
    std::vector<float> ola[2], ready[2], synPhase[2], mag, phA, adv;
    std::vector<int> peaks;
    int readIdx = 1 << 30;
    bool first = true;
};

} // namespace aqm
