// Aquanode Music - the Granulate FX plugin of Aquanode Modular, its sources unchanged
#include "AqmPluginPrelude.h"

#define JucePlugin_Name "Granulate FX"
#define JucePlugin_IsSynth 0
#define JucePlugin_WantsMidiInput 0
#define JucePlugin_ProducesMidiOutput 0
#define JucePlugin_IsMidiEffect 0

namespace aqp_granulatefx
{
    #include "Plugins/GranulateFX/Code/PluginProcessor.cpp"
    #include "Plugins/GranulateFX/Code/PluginEditor.cpp"
}

#include "../PluginModule.h"

AQM_REGISTER_PLUGIN (aqm_granulatefx, "plugin.granulatefx", "Granulate FX", "Grains taken live from the song, kept in a ring and scattered back: size, density, pitch, spray and feedback.", aqp_granulatefx)
