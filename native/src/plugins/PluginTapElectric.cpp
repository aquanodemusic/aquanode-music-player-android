// Aquanode Music - the TapElectric plugin of Aquanode Modular, its sources unchanged
#include "AqmPluginPrelude.h"

#define JucePlugin_Name "TapElectric"
#define JucePlugin_IsSynth 0
#define JucePlugin_WantsMidiInput 0
#define JucePlugin_ProducesMidiOutput 0
#define JucePlugin_IsMidiEffect 0

namespace aqp_tapelectric
{
    #include "Plugins/TapElectric/Code/PluginProcessor.cpp"
    #include "Plugins/TapElectric/Code/PluginEditor.cpp"
}

#include "../PluginModule.h"

AQM_REGISTER_PLUGIN (aqm_tapelectric, "plugin.tapelectric", "TapElectric", "Tape deck character: electric hum with six harmonics, shaped tape noise, drift, wobble and saturation.", aqp_tapelectric)
