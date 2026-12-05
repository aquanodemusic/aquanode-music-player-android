// Aquanode Music - the AlphaBetaFX plugin of Aquanode Modular, its sources unchanged
#include "AqmPluginPrelude.h"

#define JucePlugin_Name "AlphaBetaFX"
#define JucePlugin_IsSynth 0
#define JucePlugin_WantsMidiInput 1
#define JucePlugin_ProducesMidiOutput 0
#define JucePlugin_IsMidiEffect 0

namespace aqp_alphabetafx
{
    #include "Plugins/AlphaBetaFX/Code/PluginProcessor.cpp"
    #include "Plugins/AlphaBetaFX/Code/PluginEditor.cpp"
}

#include "../PluginModule.h"

AQM_REGISTER_PLUGIN (aqm_alphabetafx, "plugin.alphabetafx", "AlphaBetaFX", "AlphaBeta's drive, liquid filter and chorus as an effect, in both models (Native and Classic).", aqp_alphabetafx)
