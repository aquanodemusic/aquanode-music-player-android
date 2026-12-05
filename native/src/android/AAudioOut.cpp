#include "AAudioOut.h"
#include "../Engine.h"
#include <android/log.h>
#include <thread>

#define AQLOG(...) __android_log_print (ANDROID_LOG_INFO, "AquanodeMusic", __VA_ARGS__)

namespace aqm
{
bool AAudioOut::openLocked()
{
    AAudioStreamBuilder* b = nullptr;
    if (AAudio_createStreamBuilder (&b) != AAUDIO_OK || b == nullptr)
        return false;
    AAudioStreamBuilder_setDirection (b, AAUDIO_DIRECTION_OUTPUT);
    AAudioStreamBuilder_setFormat (b, AAUDIO_FORMAT_PCM_FLOAT);
    AAudioStreamBuilder_setChannelCount (b, 2);
    AAudioStreamBuilder_setSharingMode (b, AAUDIO_SHARING_MODE_SHARED);
    AAudioStreamBuilder_setPerformanceMode (b, AAUDIO_PERFORMANCE_MODE_NONE);
    AAudioStreamBuilder_setUsage (b, AAUDIO_USAGE_MEDIA);
    AAudioStreamBuilder_setContentType (b, AAUDIO_CONTENT_TYPE_MUSIC);
    AAudioStreamBuilder_setDataCallback (b, &AAudioOut::dataCallback, this);
    AAudioStreamBuilder_setErrorCallback (b, &AAudioOut::errorCallback, this);

    AAudioStream* s = nullptr;
    const auto res = AAudioStreamBuilder_openStream (b, &s);
    AAudioStreamBuilder_delete (b);
    if (res != AAUDIO_OK || s == nullptr)
    {
        AQLOG ("openStream failed: %s", AAudio_convertResultToText (res));
        return false;
    }

    const int32_t rate = AAudioStream_getSampleRate (s);
    const int32_t burst = AAudioStream_getFramesPerBurst (s);
    // a few bursts of buffer: knob turns stay quick, the screen-off playback stays safe
    AAudioStream_setBufferSizeInFrames (s, burst * 4);
    if (rate > 0 && std::abs (engine.getOutputRate() - (double) rate) > 0.5)
        engine.prepare ((double) rate);
    l.assign (8192, 0.0f);
    r.assign (8192, 0.0f);

    stream = s;
    if (AAudioStream_requestStart (s) != AAUDIO_OK)
    {
        closeLocked();
        return false;
    }
    AQLOG ("stream started: %d Hz, burst %d", rate, burst);
    return true;
}

void AAudioOut::closeLocked()
{
    if (stream != nullptr)
    {
        AAudioStream_requestStop (stream);
        AAudioStream_close (stream);
        stream = nullptr;
    }
}

bool AAudioOut::start()
{
    std::lock_guard<std::mutex> g (lock);
    wanted.store (true);
    if (stream != nullptr) return true;
    return openLocked();
}

void AAudioOut::stop()
{
    std::lock_guard<std::mutex> g (lock);
    wanted.store (false);
    closeLocked();
}

aaudio_data_callback_result_t AAudioOut::dataCallback (AAudioStream*, void* user, void* audioData, int32_t numFrames)
{
    auto* self = static_cast<AAudioOut*> (user);
    auto* out = static_cast<float*> (audioData);
    int done = 0;
    while (done < numFrames)
    {
        const int n = std::min ((int) self->l.size(), (int) numFrames - done);
        self->engine.render (self->l.data(), self->r.data(), n);
        for (int i = 0; i < n; ++i)
        {
            out[2 * (done + i)]     = self->l[(size_t) i];
            out[2 * (done + i) + 1] = self->r[(size_t) i];
        }
        done += n;
    }
    return AAUDIO_CALLBACK_RESULT_CONTINUE;
}

void AAudioOut::errorCallback (AAudioStream*, void* user, aaudio_result_t error)
{
    auto* self = static_cast<AAudioOut*> (user);
    AQLOG ("stream error: %s", AAudio_convertResultToText (error));
    if (error != AAUDIO_ERROR_DISCONNECTED)
        return;
    // the device changed (headphones, Bluetooth): reopen on the new one, off this thread
    std::thread ([self]
    {
        std::lock_guard<std::mutex> g (self->lock);
        self->closeLocked();
        if (self->wanted.load())
            self->openLocked();
    }).detach();
}
}
