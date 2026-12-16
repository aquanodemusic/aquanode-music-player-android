// Adapted from Modular's PrecisionUtility, with no delay line or block latency.
#include "../../Core/ModuleCore.h"
namespace {
using namespace aquanode;
class MusicPrecisionUtility final : public SynthModule
{
public:
    void processSample (const StereoFrame* in, StereoFrame* out) override
    {
        const float polarity = 1.0f - param (0) * 0.02f;
        const float left = in[0][0] * param (1) * polarity;
        const float right = in[0][1] * param (2) * polarity;
        const float a = (param (3) + 100.0f) / 200.0f;
        const float b = (param (4) + 100.0f) / 200.0f;
        out[0] = { left * (1.0f - a) + right * (1.0f - b), left * a + right * b };
    }
};
ModuleDescriptor musicPrecisionDescriptor()
{
    ModuleDescriptor d;
    d.typeId = "fx.precisionutility";
    d.displayName = "PrecisionUtility";
    d.description = "Adjust gain and pan for each input channel and blend in inverted polarity.";
    d.section = ModuleSection::Effect;
    d.sockets = { audioIn ("audioIn", "Audio In"), audioOut ("audioOut", "Audio Out") };
    d.params = {
        makeRotary ("phase", "Phase Invert", 0, 100, 0, 0, "%"),
        makeRotary ("volLeft", "Volume Left", 0, 2, 1, 0, "x"),
        makeRotary ("volRight", "Volume Right", 0, 2, 1, 0, "x"),
        makeRotary ("panLeft", "Pan Left", -100, 100, -100, 1, "%"),
        makeRotary ("panRight", "Pan Right", -100, 100, 100, 1, "%")
    };
    return d;
}
}
AQUANODE_REGISTER_MODULE (MusicPrecisionUtility, musicPrecisionDescriptor)
