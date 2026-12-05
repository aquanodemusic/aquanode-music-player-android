// Aquanode Music - the recorder behind the Record module
#pragma once

#include "Engine.h"

namespace aqm
{
class Recorder
{
public:
    enum State { Idle = 0, Recording, Finishing, Done, Failed };
    static Recorder& instance();
    ~Recorder();

    bool start (const juce::File& file, double sampleRate, double maxSeconds);   // UI thread
    void stop();                                                                 // UI thread (or the 3:00 limit)
    void push (const aquanode::StereoFrame& f);                                  // audio thread
    int getState() const { return state.load(); }
    double seconds() const { return rate > 0 ? (double) written.load() / rate : 0.0; }
    void acknowledge();                                                          // the app has taken the file

private:
    void writerLoop();

    std::unique_ptr<juce::AudioFormatWriter> writer;
    std::unique_ptr<FrameFifo> fifo;
    std::thread thread;
    std::atomic<int> state { Idle };
    std::atomic<bool> stopRequest { false };
    std::atomic<juce::int64> written { 0 };
    juce::int64 queued { 0 }, maxFrames { 0 };
    double rate { 48000.0 };
};
}
