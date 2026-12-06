// Aquanode Music - SongAhead: the song as the piano Spectrogram's "notes ahead" sees it.
//
// The whole song is read once more, in a thread of its own, into a small copy: mono, at about 11 kHz
// (the piano view shows nothing above C8's 4.2 kHz and a little air: a lowpass at 4.7 kHz first), 16 bit,
// at most 30 minutes. Then any moment of it can be measured - also the moments still to come: rows of
// the piano view (pianoColumn), each window centred on its moment, as the song sounds at a Resample
// speed (every frequency times the speed).
#pragma once

#include <JuceHeader.h>
#include <atomic>
#include <mutex>
#include <thread>
#include <vector>

namespace aqm
{

class SongAhead
{
public:
    ~SongAhead() { stop(); }

    /** read this song (unless it is the one already read or being read) */
    void want (const juce::String& path);
    /** stop reading and let the copy go */
    void stop();
    /** how much of the song is read, 0..1 */
    float progress() const;

    /** count rows at song times t0 + i * dt (seconds), heard at speed; out: count * maxN values in dB,
        maxN points from keyLo to keyHi. maxOrder: the longest window at the copy's rate (11..13) */
    int rows (float* out, int maxN, double keyLo, double keyHi, int maxOrder, double t0, double dt, int count, double speed);

private:
    void run (juce::String path);

    juce::String path;
    std::thread worker;
    std::atomic<bool> cancel { false }, finished { false };
    std::vector<int16_t> data;
    std::atomic<int64_t> length { 0 }, decoded { 0 };
    std::atomic<double> rate { 0.0 };
    std::mutex mutex;   // (rows against want / stop: the copy is not let go while it is read)
};

} // namespace aqm
