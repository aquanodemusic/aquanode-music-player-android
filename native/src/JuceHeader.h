// Aquanode Music - the JUCE header the Aquanode Modular sources include.
// Only the JUCE modules the effect modules need: no audio devices, no plugin client.
#pragma once

#include <juce_core/juce_core.h>
#include <juce_events/juce_events.h>
#include <juce_data_structures/juce_data_structures.h>
#include <juce_graphics/juce_graphics.h>
#include <juce_gui_basics/juce_gui_basics.h>
#include <juce_gui_extra/juce_gui_extra.h>
#include <juce_audio_basics/juce_audio_basics.h>
#include <juce_audio_formats/juce_audio_formats.h>
#include <juce_audio_processors_headless/juce_audio_processors_headless.h>
#include <juce_audio_processors/juce_audio_processors.h>
#include <juce_dsp/juce_dsp.h>

#if ! DONT_SET_USING_JUCE_NAMESPACE
using namespace juce;
#endif

namespace ProjectInfo
{
    const char* const  projectName    = "Aquanode Music";
    const char* const  companyName    = "Aquanode";
    const char* const  versionString  = "1.0.0";
    const int          versionNumber  = 0x10000;
}
