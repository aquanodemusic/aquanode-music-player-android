// Aquanode Music - the 83ChorusVerb plugin of Aquanode Modular, its sources unchanged
#include "AqmPluginPrelude.h"

#define JucePlugin_Name "83ChorusVerb"
#define JucePlugin_IsSynth 0
#define JucePlugin_WantsMidiInput 0
#define JucePlugin_ProducesMidiOutput 0
#define JucePlugin_IsMidiEffect 0

namespace aqp_chorusverb
{
    #include "Plugins/ChorusVerb/Code/PluginProcessor.cpp"
    #include "Plugins/ChorusVerb/Code/PluginEditor.cpp"
}

#include "../PluginModule.h"

AQM_REGISTER_PLUGIN (aqm_chorusverb, "plugin.83chorusverb", "83ChorusVerb", "VirtualDX7's effects as a rack: Chorus, Delay, Phaser and Reverb (with Freeze), each with its own switch.", aqp_chorusverb)
