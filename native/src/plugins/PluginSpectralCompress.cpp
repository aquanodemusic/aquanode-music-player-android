#include "AqmPluginPrelude.h"
#define JucePlugin_Name "SpectralCompress"
#define JucePlugin_IsSynth 0
#define JucePlugin_WantsMidiInput 0
#define JucePlugin_ProducesMidiOutput 0
#define JucePlugin_IsMidiEffect 0
namespace aqp_spectralcompress
{
    #include "Plugins/SpectralCompress/Code/PluginProcessor.cpp"
}
#include "../PluginModule.h"
AQM_REGISTER_PLUGIN (aqm_spectralcompress, "plugin.spectralcompress", "SpectralCompress", "Draw curves to shape the song.", aqp_spectralcompress)
