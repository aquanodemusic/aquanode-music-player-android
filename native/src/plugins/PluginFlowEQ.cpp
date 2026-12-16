#include "AqmPluginPrelude.h"
#define JucePlugin_Name "FlowEQ"
#define JucePlugin_IsSynth 0
#define JucePlugin_WantsMidiInput 0
#define JucePlugin_ProducesMidiOutput 0
#define JucePlugin_IsMidiEffect 0
namespace aqp_floweq
{
    #include "Plugins/FlowEQ/Code/PluginProcessor.cpp"
}
#include "../PluginModule.h"
AQM_REGISTER_PLUGIN (aqm_floweq, "plugin.floweq", "FlowEQ", "Draw curves to shape the song.", aqp_floweq)
