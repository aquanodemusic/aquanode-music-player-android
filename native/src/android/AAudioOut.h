// Aquanode Music - the AAudio output stream feeding Engine::render.
#pragma once

#include <aaudio/AAudio.h>
#include <atomic>
#include <mutex>
#include <vector>

namespace aqm
{
class Engine;

class AAudioOut
{
public:
    explicit AAudioOut (Engine& e) : engine (e) {}
    ~AAudioOut() { stop(); }

    bool start();     // opens (if needed) and starts the stream
    void stop();      // stops and closes it
    bool isRunning() const { return stream != nullptr; }

private:
    static aaudio_data_callback_result_t dataCallback (AAudioStream*, void* user, void* audioData, int32_t numFrames);
    static void errorCallback (AAudioStream*, void* user, aaudio_result_t error);
    bool openLocked();
    void closeLocked();

    Engine& engine;
    std::mutex lock;
    AAudioStream* stream { nullptr };
    std::atomic<bool> wanted { false };
    std::vector<float> l, r;
};
}
