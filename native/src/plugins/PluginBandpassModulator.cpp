// Aquanode Music - the Bandpass Modulator plugin of Aquanode Modular, its sources unchanged
#include "AqmPluginPrelude.h"

#define JucePlugin_Name "Bandpass Modulator"
#define JucePlugin_IsSynth 0
#define JucePlugin_WantsMidiInput 1
#define JucePlugin_ProducesMidiOutput 0
#define JucePlugin_IsMidiEffect 0

namespace aqp_bandpassmod
{
    #include "Plugins/BandpassModulator/Code/PluginProcessor.cpp"
    #include "Plugins/BandpassModulator/Code/PluginEditor.cpp"
}

#include "../PluginModule.h"

AQM_REGISTER_PLUGIN (aqm_bandpassmod, "plugin.bandpassmod", "Bandpass Modulator", "A moving band-pass: the band steps through its range in time with the Tempo (eight kinds of movement), with distortion, an echo, autopan and skew. Note Lock keeps every step on the notes you light up.", aqp_bandpassmod)
