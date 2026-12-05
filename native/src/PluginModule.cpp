#include "PluginModule.h"

namespace aqm
{
using namespace aquanode;

namespace
{
    std::map<juce::String, std::vector<float>>& skewTable()
    {
        static std::map<juce::String, std::vector<float>> t;
        return t;
    }
    std::vector<juce::String>& pluginTypes()
    {
        static std::vector<juce::String> t;
        return t;
    }
}

const std::vector<float>* pluginSkews (const juce::String& typeId)
{
    auto it = skewTable().find (typeId);
    return it == skewTable().end() ? nullptr : &it->second;
}

bool isPluginType (const juce::String& typeId)
{
    for (auto& t : pluginTypes()) if (t == typeId) return true;
    return false;
}

bool registerPlugin (const PluginInfo& info)
{
    ModuleDescriptor d;
    d.typeId = info.typeId;
    d.displayName = info.name;
    d.description = info.description;
    d.section = ModuleSection::Effect;
    d.sockets = { audioIn ("audioIn", "Audio In"), audioOut ("audioOut", "Audio Out") };
    pluginTypes().push_back (info.typeId);

    const PluginInfo copy = info;
    return ModuleFactory::instance().registerModule (
        std::move (d),
        [copy] { return std::make_unique<PluginModule> (copy); },
        // the knobs: read from a live instance, once, right before the first module is made
        [copy] (ModuleDescriptor& desc)
        {
            std::unique_ptr<juce::AudioProcessor> p (copy.make());
            std::vector<float> skews;
            int row = 0, k = 0;
            for (auto* raw : p->getParameters())
            {
                auto* r = dynamic_cast<juce::RangedAudioParameter*> (raw);
                if (r == nullptr) continue;
                const auto& range = r->getNormalisableRange();
                const auto id = r->getParameterID();
                const auto label = raw->getName (28);
                ParamSpec s;
                if (auto* c = dynamic_cast<juce::AudioParameterChoice*> (raw))
                    s = makeCombo (id, label, c->choices, juce::jlimit (0, c->choices.size() - 1,
                                   (int) std::lround (r->convertFrom0to1 (raw->getDefaultValue()))), row, 2);
                else if (dynamic_cast<juce::AudioParameterBool*> (raw) != nullptr)
                    s = makeCombo (id, label, { "Off", "On" }, raw->getDefaultValue() > 0.5f ? 1 : 0, row, 1);
                else
                    s = makeRotary (id, label, range.start, range.end, r->convertFrom0to1 (raw->getDefaultValue()), row,
                                    raw->getLabel(), false, range.interval);
                desc.params.push_back (s);
                skews.push_back (range.skew);
                if (++k % 4 == 0) ++row;
            }
            skewTable()[desc.typeId] = skews;
        });
}

//==============================================================================
PluginModule::PluginModule (const PluginInfo& i) : info (i), proc (i.make()) {}

PluginModule::~PluginModule()
{
    if (prepared) proc->releaseResources();
}

void PluginModule::bindParams()
{
    if (! bound.empty()) return;
    const auto& d = getDescriptor();
    std::map<juce::String, juce::RangedAudioParameter*> byId;
    for (auto* raw : proc->getParameters())
        if (auto* r = dynamic_cast<juce::RangedAudioParameter*> (raw))
            byId[r->getParameterID()] = r;
    for (auto& p : d.params)
    {
        auto it = byId.find (p.id);
        bound.push_back (it == byId.end() ? nullptr : it->second);
    }
    lastSent.assign (bound.size(), std::numeric_limits<float>::quiet_NaN());
}

void PluginModule::prepare (double sr)
{
    SynthModule::prepare (sr);
    bindParams();
    if (prepared) proc->releaseResources();
    proc->setPlayHead (&head);
    proc->setRateAndBufferSizeDetails (sr, kBlock);
    proc->prepareToPlay (sr, kBlock);
    prepared = true;
    buf.setSize (juce::jmax (2, proc->getTotalNumInputChannels(), proc->getTotalNumOutputChannels()), kBlock);
    head.sr = sr;
    head.samples = 0;
    pos = 0;
    std::fill (std::begin (inL), std::end (inL), 0.0f);
    std::fill (std::begin (inR), std::end (inR), 0.0f);
    std::fill (std::begin (outL), std::end (outL), 0.0f);
    std::fill (std::begin (outR), std::end (outR), 0.0f);
    std::fill (lastSent.begin(), lastSent.end(), std::numeric_limits<float>::quiet_NaN());
}

void PluginModule::reset()
{
    if (prepared) proc->reset();
    std::fill (std::begin (outL), std::end (outL), 0.0f);
    std::fill (std::begin (outR), std::end (outR), 0.0f);
}

int PluginModule::latencySamples() const
{
    return kBlock + (proc != nullptr ? proc->getLatencySamples() : 0);
}

juce::Optional<juce::AudioPlayHead::PositionInfo> PluginModule::Head::getPosition() const
{
    PositionInfo p;
    const double secs = (double) samples / juce::jmax (1.0, sr);
    const double ppq = secs * bpm / 60.0;
    p.setBpm (bpm);
    p.setTimeSignature (TimeSignature { 4, 4 });
    p.setIsPlaying (true);
    p.setTimeInSamples (samples);
    p.setTimeInSeconds (secs);
    p.setPpqPosition (ppq);
    p.setPpqPositionOfLastBarStart (std::floor (ppq / 4.0) * 4.0);
    return p;
}

void PluginModule::processSample (const StereoFrame* inputs, StereoFrame* outputs)
{
    outputs[0] = { outL[pos], outR[pos] };
    inL[pos] = inputs[0][0];
    inR[pos] = inputs[0][1];
    if (++pos == kBlock)
    {
        runBlock();
        pos = 0;
    }
}

void PluginModule::runBlock()
{
    // the knobs (with what the lanes add) into the plugin's parameters, where they moved
    for (size_t i = 0; i < bound.size(); ++i)
    {
        auto* r = bound[i];
        if (r == nullptr) continue;
        const float v = param ((int) i);
        if (v != lastSent[i])
        {
            r->setValueNotifyingHost (r->convertTo0to1 (v));   // (the plugin's own listeners - its parameter tree - must hear it)
            lastSent[i] = v;
        }
    }
    head.bpm = currentTempo() > 0 ? currentTempo() : 120.0;

    buf.clear();
    buf.copyFrom (0, 0, inL, kBlock);
    if (buf.getNumChannels() > 1) buf.copyFrom (1, 0, inR, kBlock);
    midi.clear();
    proc->processBlock (buf, midi);
    head.samples += kBlock;

    // a plugin that moves its own knobs (Resonate carrying its tuning to another engine): the
    // knobs follow, now and then, where nothing modulates them
    if (++syncCounter >= 8)
    {
        syncCounter = 0;
        for (size_t i = 0; i < bound.size(); ++i)
            if (auto* r = bound[i])
            {
                if (param ((int) i) != getParameterBase ((int) i)) continue;
                const float pv = r->convertFrom0to1 (static_cast<juce::AudioProcessorParameter*> (r)->getValue());
                if (std::abs (pv - lastSent[i]) > 1.0e-4f * (1.0f + std::abs (pv)))
                {
                    setParameterByIndex ((int) i, pv);
                    lastSent[i] = pv;
                }
            }
    }

    const int outs = proc->getTotalNumOutputChannels();
    std::copy (buf.getReadPointer (0), buf.getReadPointer (0) + kBlock, outL);
    std::copy (buf.getReadPointer (outs > 1 ? 1 : 0), buf.getReadPointer (outs > 1 ? 1 : 0) + kBlock, outR);
}

juce::String PluginModule::saveCustomState() const
{
    juce::MemoryBlock mb;
    proc->getStateInformation (mb);
    return "b64:" + mb.toBase64Encoding();
}

void PluginModule::loadCustomState (const juce::String& state)
{
    if (! state.startsWith ("b64:")) return;
    juce::MemoryBlock mb;
    if (! mb.fromBase64Encoding (state.substring (4))) return;
    proc->setStateInformation (mb.getData(), (int) mb.getSize());
    // the knobs show what the state holds
    bindParams();
    for (size_t i = 0; i < bound.size(); ++i)
        if (auto* r = bound[i])
        {
            const float v = r->convertFrom0to1 (static_cast<juce::AudioProcessorParameter*> (r)->getValue());
            setParameterByIndex ((int) i, v);
            lastSent[i] = v;
        }
}
}
