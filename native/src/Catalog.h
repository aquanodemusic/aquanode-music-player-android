// Aquanode Music - which Aquanode Modular modules the Effects tab offers, in
// which group, and which of their controls are left off (they only do
// something with a patch cable, or open a file picker).
#pragma once

#include <JuceHeader.h>
#include <vector>

namespace aqm
{
struct CatalogEntry
{
    const char* typeId;
    const char* group;
    const char* hidden;       // space-separated param ids not shown (and kept at their defaults)
    const char* forced;       // "id=value id=value": set once when the module is loaded
    int slotOnly = -1;        // the one slot it may go in (-1: any)
};

const std::vector<CatalogEntry>& catalog();
const CatalogEntry* findCatalogEntry (const juce::String& typeId);
const char* catalogBlurb (const juce::String& typeId);   // the picker's one-line explainer (nullptr: none)

// the viewer modules (not Aquanode Modular modules: the app's own taps)
inline bool isViewerType (const juce::String& t) { return t.startsWith ("view."); }
}
