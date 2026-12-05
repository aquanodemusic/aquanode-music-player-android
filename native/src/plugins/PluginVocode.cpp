// Aquanode Music - the Vocode plugin of Aquanode Modular, its sources unchanged
#include "AqmPluginPrelude.h"

#define JucePlugin_Name "Vocode"
#define JucePlugin_IsSynth 0
#define JucePlugin_WantsMidiInput 0
#define JucePlugin_ProducesMidiOutput 0
#define JucePlugin_IsMidiEffect 0

namespace aqp_vocode
{
    #include "Plugins/Vocode/Code/PluginProcessor.cpp"
    #include "Plugins/Vocode/Code/PluginEditor.cpp"
}

#include "../PluginModule.h"

AQM_REGISTER_PLUGIN (aqm_vocode, "plugin.vocode", "Vocode", "A filter-bank vocoder with up to 256 bands; Width goes from narrow ringing bands to wide washy ones.", aqp_vocode)
