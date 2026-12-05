// Aquanode Music - a whole Aquanode Modular plugin (its own AudioProcessor, unchanged) as a slot
// module: its parameters become the module's knobs, it runs in blocks of 32 samples (as Aquanode
// Modular hosts plugins), a play head gives it the Tempo, and its state is kept with the chain.
#pragma once

#include <JuceHeader.h>
#include "Modules/Core/ModuleCore.h"
#include <map>

namespace aqm
{
struct PluginInfo
{
    const char* typeId;
    const char* name;
    const char* description;
    juce::AudioProcessor* (*make)();
};

bool registerPlugin (const PluginInfo&);

// the skew of each knob (JUCE's NormalisableRange), for the app's knob mapping; empty: none known
const std::vector<float>* pluginSkews (const juce::String& typeId);
bool isPluginType (const juce::String& typeId);

class PluginModule final : public aquanode::SynthModule
{
public:
    static constexpr int kBlock = 32;

    explicit PluginModule (const PluginInfo& i);
    ~PluginModule() override;

    void prepare (double sr) override;
    void reset() override;
    void processSample (const aquanode::StereoFrame* inputs, aquanode::StereoFrame* outputs) override;
    int latencySamples() const override;
    juce::String saveCustomState() const override;
    void loadCustomState (const juce::String& state) override;

private:
    struct Head final : public juce::AudioPlayHead
    {
        double bpm { 120.0 }, sr { 48000.0 };
        juce::int64 samples { 0 };
        juce::Optional<PositionInfo> getPosition() const override;
    };

    void bindParams();
    void runBlock();

    PluginInfo info;
    std::unique_ptr<juce::AudioProcessor> proc;
    std::vector<juce::RangedAudioParameter*> bound;   // in descriptor order
    std::vector<float> lastSent;
    juce::AudioBuffer<float> buf;
    juce::MidiBuffer midi;
    float inL[kBlock] {}, inR[kBlock] {}, outL[kBlock] {}, outR[kBlock] {};
    int pos { 0 }, syncCounter { 0 };
    bool prepared { false };
    Head head;
};
}

// one line per plugin (its sources included in a namespace before it, as Aquanode Modular does)
#define AQM_REGISTER_PLUGIN(var, typeIdStr, nameStr, descStr, ns) \
    static juce::AudioProcessor* var##_make() { return ns::createPluginFilter(); } \
    extern "C" __attribute__ ((used)) bool var##_aqmRegistered = \
        aqm::registerPlugin ({ typeIdStr, nameStr, descStr, &var##_make });
