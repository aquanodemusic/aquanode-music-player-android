// Aquanode Music - LiveScrub: the song heard wherever the finger holds it, at the pitch it has.
//
// A phase vocoder that reads the file at any position and any speed, forwards, backwards or not at
// all. Every hop it takes two analysis frames at the read position, one hop of unit-speed time apart,
// and measures each partial's frequency from their phase difference. The partials are then synthesised
// on with that frequency, wherever the read position went. So the speed changes the time and never the
// pitch, and at speed zero the sound holds still: a spectral freeze of that moment. Peaks keep the
// phases of the bins around them (identity phase locking), which keeps a frozen chord from smearing.
//
// Stereo: left and right are carried on together. One phase per bin goes on through time (the two
// channels' phases blended by their power), and each channel keeps the phase difference to it that it
// has in the song at the read position - so the left / right phase relation of every frequency, and
// with the levels the whole stereo image, is the song's own at any speed (a centred voice stays in the
// centre, a wide reverb stays wide, nothing drifts apart).
//
// Smooth (0 .. 2 s): what is heard is not one moment but a slice of the song that long around the read
// position, blended into one: every hop two more frames are read at random places in the slice, and the
// magnitudes follow the average of all of them (over about half the slice). Held still, the freeze
// is the slice's sound instead of one 85 ms snapshot; at 0 it is exactly as without.
//
// Stretch care (Scratch's Stretch mode, the song playing on by itself at a set speed): eight frames
// overlap instead of four (the frame rate's flutter, the "robotic" buzz of a slow phase vocoder, moves
// up and away), only real tones are phase locked (a peak whose neighbouring bins agree on its
// frequency; the noisy rest - breath, cymbals, reverb - is not forced into fake partials but goes on
// with its own phases, loosened the slower it plays, so it stays noise instead of turning metallic),
// and an attack coming into the frames' reach is let through at the song's own speed (every frame
// holding it holds it at the same moment, so a drum stays one hit instead of a flam of copies; the
// engine makes the time up after it).
#pragma once

#include <JuceHeader.h>
#include <complex>
#include <vector>

namespace aqm
{

class LiveScrub
{
public:
    // order 12 (4096) at 44.1 / 48 kHz, 13 above; overlap 4 (Scratch) or 8 (Stretch)
    void prepare (double outputRate, int overlap = 4);
    // the next frame starts from the sound as it is there (no phases carried over)
    void land() { first = true; }
    // (Stretch) all over again from the next sample: nothing of before is heard
    void restart()
    {
        for (int c = 0; c < 2; ++c)
        {
            std::fill (ola[c].begin(), ola[c].end(), 0.0f);
            std::fill (ready[c].begin(), ready[c].end(), 0.0f);
        }
        readIdx = 1 << 30;
        first = true;
        passLeft = 0.0;
        onsetAvg = 0.0f;
        onsetBlocks = 0;
    }
    int overlapFactor() const { return overlap; }
    void setSmooth (double sliceSeconds) { smooth = juce::jlimit (0.0, 2.0, sliceSeconds); }
    // (Stretch) tonal-only locking, noise phases loosened by `looseness` (0 .. 1); above 0 attacks pass
    void setStretchCare (bool on, float looseness)
    {
        care = on;
        loose = juce::jlimit (0.0f, 1.0f, looseness);
    }
    int hopSize() const { return hop; }
    // (Stretch) an attack is passing: the song should be read on at its own speed meanwhile
    bool passingAttack() const { return passLeft > 0.0; }
    // (Stretch) how far ahead of its pace the song may still be read (the engine says): new attacks
    // pass only while it is not too far ahead (else dense ones would carry it along at their speed)
    void setAttackRoom (bool room) { roomForAttack = room; }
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
        // (Stretch, slower than the song) an attack coming into the frames' reach is let through at the
        // song's own speed: then all the frames that hold it hold it at the same moment, and it is one hit
        // again (slower, the frames would each put it somewhere else: a hit heard as a flam)
        if (care && loose > 0.0f && ! first)
        {
            const double moved = std::abs (pos - lastPos);
            passLeft -= moved / juce::jmax (1.0e-9, ratio);
            const double sgn = pos >= lastPos ? 1.0 : -1.0;
            // what came into reach: from the last frame's edge to this one's, a sample at a time
            const double from = lastPos + sgn * half * ratio;
            const int count = (int) juce::jmin (16384.0, moved / juce::jmax (1.0e-9, ratio));
            float pl = 0.0f, pr = 0.0f, e = 0.0f;
            frameAt (from, pl, pr);
            for (int i = 1; i <= count; ++i)
            {
                float l, r;
                frameAt (from + sgn * (double) i * ratio, l, r);
                e += (l - pl) * (l - pl) + (r - pr) * (r - pr);
                pl = l; pr = r;
                if ((i & 63) == 0 || i == count)
                {
                    const float blockE = e / (float) ((i - 1) % 64 + 1);
                    // (the highs' usual level is learnt over the first blocks after a start)
                    if (onsetBlocks > 12 && blockE > 5.0f * onsetAvg && blockE > 1.0e-5f && passLeft <= 0.0 && attackRoom())
                        passLeft = 1.1 * size;
                    onsetAvg += (onsetBlocks < 12 ? 1.0f / (float) (onsetBlocks + 1) : 0.02f) * (blockE - onsetAvg);
                    ++onsetBlocks;
                    e = 0.0f;
                }
            }
        }
        else
        {
            passLeft = 0.0;
            onsetBlocks = 0;
        }
        lastPos = pos;
        stereoFrame();
        first = false;

        // hand out the oldest hop, move the overlap-add on
        for (int c = 0; c < 2; ++c)
        {
            std::copy (ola[c].begin(), ola[c].begin() + hop, ready[c].begin());
            std::copy (ola[c].begin() + hop, ola[c].end(), ola[c].begin());
            std::fill (ola[c].end() - hop, ola[c].end(), 0.0f);
        }
    }

    void stereoFrame();

    int order = 12, size = 4096, hop = 1024, overlap = 4;
    double rate = 48000.0, smooth = 0.0;
    bool smoothing = false;
    bool care = false, roomForAttack = true;
    bool attackRoom() const { return roomForAttack; }
    float loose = 0.0f;
    std::vector<std::complex<float>> x[2][2];   // (Smooth) the extra frames: [frame][channel]
    std::vector<float> avgPow[2];               // (Smooth) each bin's power, averaged over the slice
    bool smoothedBefore = false;
    juce::Random rng;
    std::unique_ptr<juce::dsp::FFT> fft;
    std::vector<float> win;
    std::vector<std::complex<float>> a[2], b[2], fa[2], fb[2], fx[2], spec, tmp;
    std::vector<float> ola[2], ready[2];
    std::vector<float> synPhase;               // the one phase per bin that goes on through time
    std::vector<float> mag[2], refA, ipd, alpha, adv, both, freq;
    std::vector<int> peaks;
    std::vector<char> tonal;                  // (Stretch) the peaks that are tones
    int readIdx = 1 << 30;
    bool first = true;
    // (Stretch) attacks: where the frames read last, how much of an attack is still to pass (song samples
    // at the output's rate), the highs' usual level
    double lastPos = 0.0, passLeft = 0.0;
    float onsetAvg = 0.0f;
    int onsetBlocks = 0;
};

} // namespace aqm
