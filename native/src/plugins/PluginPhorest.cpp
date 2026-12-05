// Aquanode Music - the Phorest plugin of Aquanode Modular, its sources unchanged
#include "AqmPluginPrelude.h"

#define JucePlugin_Name "Phorest"
#define JucePlugin_IsSynth 0
#define JucePlugin_WantsMidiInput 0
#define JucePlugin_ProducesMidiOutput 0
#define JucePlugin_IsMidiEffect 0

namespace aqp_phorest
{
    #include "Plugins/Phorest/Code/PluginProcessor.cpp"
    #include "Plugins/Phorest/Code/PluginEditor.cpp"
}

#include "../PluginModule.h"

AQM_REGISTER_PLUGIN (aqm_phorest, "plugin.phorest", "Phorest", "The deep phaser: up to 48 allpass stages swept by seven LFO shapes, with feedback, stereo offset, detune and Dry Cancel.", aqp_phorest)
