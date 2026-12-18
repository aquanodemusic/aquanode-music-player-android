// Aquanode Music - the JNI side of com.aquanode.music.engine.NativeEngine
#include <jni.h>
#include "../Engine.h"
#include "AAudioOut.h"

using aqm::Engine;

namespace
{
Engine* engine = nullptr;
aqm::AAudioOut* output = nullptr;

juce::String str (JNIEnv* env, jstring s)
{
    if (s == nullptr) return {};
    const jsize len = env->GetStringLength (s);
    const jchar* chars = env->GetStringChars (s, nullptr);
    juce::String out (juce::CharPointer_UTF16 (reinterpret_cast<const juce::CharPointer_UTF16::CharType*> (chars)),
                      (size_t) len);
    env->ReleaseStringChars (s, chars);
    return out;
}

jstring jstr (JNIEnv* env, const juce::String& s)
{
    const auto utf16 = s.toUTF16();
    const auto len = (jsize) juce::CharPointer_UTF16 (utf16).length();
    return env->NewString (reinterpret_cast<const jchar*> (utf16.getAddress()), len);
}
}

#define FN(ret, name) extern "C" JNIEXPORT ret JNICALL Java_com_aquanode_music_engine_NativeEngine_##name

FN (void, create) (JNIEnv*, jclass)
{
    if (engine == nullptr)
    {
        engine = new Engine();
        output = new aqm::AAudioOut (*engine);
    }
}

FN (jboolean, startStream) (JNIEnv*, jclass)  { return output != nullptr && output->start(); }
FN (void, stopStream) (JNIEnv*, jclass)       { if (output != nullptr) output->stop(); }

FN (void, load) (JNIEnv* env, jclass, jstring path, jboolean autoPlay) { engine->load (str (env, path), autoPlay); }
FN (jint, loadState) (JNIEnv*, jclass)        { return engine->getLoadState(); }
FN (jint, loadGeneration) (JNIEnv*, jclass)   { return engine->getLoadGeneration(); }
FN (void, play) (JNIEnv*, jclass)             { engine->play(); }
FN (void, pause) (JNIEnv*, jclass)            { engine->pause(); }
FN (jboolean, isPlaying) (JNIEnv*, jclass)    { return engine->isPlaying(); }
FN (void, seek) (JNIEnv*, jclass, jdouble s)  { engine->seek (s); }
FN (jdouble, position) (JNIEnv*, jclass)      { return engine->getPosition(); }
FN (jdouble, duration) (JNIEnv*, jclass)      { return engine->getDuration(); }
FN (void, setLoop) (JNIEnv*, jclass, jboolean b) { engine->setLoop (b); }
FN (jint, loopCount) (JNIEnv*, jclass)        { return engine->getLoopCount(); }
FN (jint, endCount) (JNIEnv*, jclass)         { return engine->getEndCount(); }
FN (void, setSpeed) (JNIEnv*, jclass, jdouble f) { engine->setSpeed (f); }
FN (void, setTempo) (JNIEnv*, jclass, jdouble bpm) { engine->setTempo (bpm); }
FN (void, setMasterBypass) (JNIEnv*, jclass, jboolean b) { engine->setMasterBypass (b); }
FN (jdouble, outputRate) (JNIEnv*, jclass)    { return engine->getOutputRate(); }

FN (jstring, catalog) (JNIEnv* env, jclass)   { return jstr (env, Engine::catalogJson()); }
FN (jboolean, setSlot) (JNIEnv* env, jclass, jint slot, jstring type) { return engine->setSlot (slot, str (env, type)); }
FN (jstring, slotType) (JNIEnv* env, jclass, jint slot) { return jstr (env, engine->getSlotType (slot)); }
FN (void, moveSlot) (JNIEnv*, jclass, jint from, jint to) { engine->moveSlot (from, to); }
FN (void, setBypass) (JNIEnv*, jclass, jint slot, jboolean b) { engine->setBypass (slot, b); }
FN (void, setParallel) (JNIEnv*, jclass, jint slot, jboolean b) { engine->setParallel (slot, b); }
FN (void, setParam) (JNIEnv* env, jclass, jint slot, jstring id, jfloat v) { engine->setParam (slot, str (env, id), v); }
FN (void, pressButton) (JNIEnv* env, jclass, jint slot, jstring id) { engine->pressButton (slot, str (env, id)); }
FN (jstring, customState) (JNIEnv* env, jclass, jint slot) { return jstr (env, engine->getCustomState (slot)); }
FN (void, setCustomState) (JNIEnv* env, jclass, jint slot, jstring s) { engine->setCustomState (slot, str (env, s)); }
FN (void, stampSineScale) (JNIEnv*, jclass, jint slot, jint scale) { engine->stampSineScale (slot, scale); }

FN (jfloatArray, params) (JNIEnv* env, jclass, jint slot)
{
    const auto v = engine->getParams (slot);
    auto arr = env->NewFloatArray ((jsize) v.size());
    if (! v.empty())
        env->SetFloatArrayRegion (arr, 0, (jsize) v.size(), v.data());
    return arr;
}

FN (jint, viewerData) (JNIEnv* env, jclass, jint slot, jint what, jfloatArray out)
{
    const jsize n = env->GetArrayLength (out);
    std::vector<float> tmp ((size_t) n);
    const int got = engine->viewerData (slot, what, tmp.data(), (int) n);
    if (got > 0)
        env->SetFloatArrayRegion (out, 0, got, tmp.data());
    return got;
}

FN (jint, viewerSpectrum) (JNIEnv* env, jclass, jint slot, jint what, jfloatArray out, jint points, jdouble lo, jdouble hi,
                          jint order, jint flags, jint columns)
{
    const jsize n = env->GetArrayLength (out);
    if (points <= 0 || points > n) return 0;
    columns = juce::jlimit (1, juce::jmax (1, (int) n / (int) points), (int) columns);
    std::vector<float> tmp ((size_t) points * (size_t) columns);
    const int got = engine->viewerSpectrum (slot, what, tmp.data(), points, lo, hi, order, flags, columns);
    if (got > 0)
        env->SetFloatArrayRegion (out, 0, got, tmp.data());
    return got;
}

FN (jint, xyData) (JNIEnv* env, jclass, jint slot, jfloatArray out)
{
    const jsize n = env->GetArrayLength (out);
    std::vector<float> tmp ((size_t) n);
    const int got = engine->xyData (slot, tmp.data(), (int) n);
    if (got > 0)
        env->SetFloatArrayRegion (out, 0, got, tmp.data());
    return got;
}

FN (void, scratchBegin) (JNIEnv*, jclass, jdouble seconds) { engine->scratchBegin (seconds); }
FN (void, scratchMove) (JNIEnv*, jclass, jdouble seconds) { engine->scratchMove (seconds); }
FN (void, scratchEnd) (JNIEnv*, jclass) { engine->scratchEnd(); }
FN (jboolean, isScratching) (JNIEnv*, jclass) { return engine->isScratching(); }
FN (void, setScratchInertia) (JNIEnv*, jclass, jfloat amount) { engine->setScratchInertia (amount); }
FN (void, setScratchSmooth) (JNIEnv*, jclass, jfloat seconds) { engine->setScratchSmooth (seconds); }
FN (void, setLimiterMode) (JNIEnv*, jclass, jint mode) { engine->setLimiterMode (mode); }
FN (void, setLimiterTime) (JNIEnv*, jclass, jfloat ms) { engine->setLimiterTime (ms); }
FN (void, setStretchChain) (JNIEnv*, jclass, jboolean on) { engine->setStretchChain (on); }
FN (void, setStretch) (JNIEnv*, jclass, jboolean on, jdouble speed, jboolean backwards, jint which) { engine->setStretch (on, speed, backwards, which); }

FN (void, setLaneTarget) (JNIEnv*, jclass, jint lane, jint slot, jint param, jfloat depth) { engine->setLaneTarget (lane, slot, param, depth); }
FN (void, rollLane) (JNIEnv*, jclass, jint slot, jint lane) { engine->rollLane (slot, lane); }
FN (jfloat, lanePhase) (JNIEnv*, jclass, jint slot) { return engine->lanePhase (slot); }
FN (jint, lanePattern) (JNIEnv* env, jclass, jint slot, jint lane, jfloatArray out)
{
    const jsize n = env->GetArrayLength (out);
    std::vector<float> tmp ((size_t) n);
    const int got = engine->lanePattern (slot, lane, tmp.data(), (int) n);
    if (got > 0) env->SetFloatArrayRegion (out, 0, got, tmp.data());
    return got;
}
FN (jboolean, recordStart) (JNIEnv* env, jclass, jstring path, jdouble maxSeconds) { return engine->recordStart (str (env, path), maxSeconds); }
FN (void, recordStop) (JNIEnv*, jclass)            { engine->recordStop(); }
FN (jint, recordState) (JNIEnv*, jclass)           { return engine->recordState(); }
FN (jdouble, recordSeconds) (JNIEnv*, jclass)      { return engine->recordSeconds(); }
FN (void, recordAcknowledge) (JNIEnv*, jclass)     { engine->recordAcknowledge(); }
FN (void, setInterval) (JNIEnv*, jclass, jboolean on, jdouble start, jdouble end) { engine->setInterval (on, start, end); }
FN (void, setGranular) (JNIEnv*, jclass, jboolean on, jfloat size, jfloat density, jfloat spray, jfloat scan, jfloat pitch,
                        jfloat pitchSpread, jfloat stereo, jfloat reverse, jfloat mix)
{
    engine->setGranular (on, size, density, spray, scan, pitch, pitchSpread, stereo, reverse, mix);
}

// the piano Spectrogram's notes ahead
FN (void, setAhead) (JNIEnv*, jclass, jboolean on) { if (engine != nullptr) engine->setAhead (on); }
FN (void, setQuickMp3) (JNIEnv*, jclass, jboolean on) { if (engine != nullptr) engine->setQuickMp3 (on); }
FN (jfloat, aheadProgress) (JNIEnv*, jclass) { return engine != nullptr ? engine->aheadProgress() : 0.0f; }
FN (jint, aheadRows) (JNIEnv* env, jclass, jfloatArray out, jint points, jdouble keyLo, jdouble keyHi, jint order,
                      jdouble t0, jdouble dt, jint count, jdouble speed)
{
    if (engine == nullptr || out == nullptr || points <= 0) return 0;
    count = juce::jlimit (0, (int) (env->GetArrayLength (out) / points), (int) count);
    if (count <= 0) return 0;
    std::vector<float> tmp ((size_t) points * (size_t) count);
    engine->aheadRows (tmp.data(), points, keyLo, keyHi, order, t0, dt, count, speed);
    env->SetFloatArrayRegion (out, 0, points * count, tmp.data());
    return count;
}

// the playing song's bars: on only while they are shown; four band levels in dB (false: off)
FN (void, setMeter) (JNIEnv*, jclass, jboolean on) { if (engine != nullptr) engine->setMeterOn (on); }
FN (jboolean, meterBands) (JNIEnv* env, jclass, jfloatArray out)
{
    float v[4];
    if (engine == nullptr || out == nullptr || env->GetArrayLength (out) < 4 || ! engine->meterBands (v)) return false;
    env->SetFloatArrayRegion (out, 0, 4, v);
    return true;
}
