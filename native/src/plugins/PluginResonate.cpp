// Aquanode Music - the Resonate plugin of Aquanode Modular, its sources unchanged
#include "AqmPluginPrelude.h"

#define JucePlugin_Name "Resonate"
#define JucePlugin_IsSynth 0
#define JucePlugin_WantsMidiInput 1
#define JucePlugin_ProducesMidiOutput 0
#define JucePlugin_IsMidiEffect 0

namespace aqp_resonate
{
    #include "Plugins/Resonate/Code/PluginProcessor.cpp"
    #include "Plugins/Resonate/Code/PluginEditor.cpp"
}

#include "../PluginModule.h"

AQM_REGISTER_PLUGIN (aqm_resonate, "plugin.resonate", "Resonate", "A seven-voice tuned resonator with four engines (Modelled, Native, Crisp, Dark) that keeps its tuning between them.", aqp_resonate)
