// Aquanode Music - the AutoMorphEQ plugin of Aquanode Modular, its sources unchanged
#include "AqmPluginPrelude.h"

#define JucePlugin_Name "AutoMorphEQ"
#define JucePlugin_IsSynth 0
#define JucePlugin_WantsMidiInput 0
#define JucePlugin_ProducesMidiOutput 0
#define JucePlugin_IsMidiEffect 0

namespace aqp_automorpheq
{
    #include "Plugins/AutoMorphEQ/Code/PluginProcessor.cpp"
    #include "Plugins/AutoMorphEQ/Code/PluginEditor.cpp"
}

#include "../PluginModule.h"

AQM_REGISTER_PLUGIN (aqm_automorpheq, "plugin.automorpheq", "AutoMorphEQ", "Seven bell filters, each morphing on its own between a start and an end frequency and level in one of seven shapes.", aqp_automorpheq)
