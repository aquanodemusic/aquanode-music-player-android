// Aquanode Music - what the app needs of the Automation Lanes module beyond its knobs
#pragma once
#include "Modules/Core/ModuleCore.h"

namespace aqm::lanesaccess
{
    void followShape (aquanode::SynthModule*);            // after a lane's Shape menu changed
    void roll (aquanode::SynthModule*, int lane);          // a new pattern for one lane
    float phase (aquanode::SynthModule*);                  // where the lanes are, 0..1 through Length
    int pattern (aquanode::SynthModule*, int lane, float* out, int n);   // a lane's values over Length
    int steps (aquanode::SynthModule*, int lane);
}
