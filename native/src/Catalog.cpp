#include "Catalog.h"

namespace aqm
{
const std::vector<CatalogEntry>& catalog()
{
    static const std::vector<CatalogEntry> list = {
        // ---- Pitch --------------------------------------------------------------
        { "fx.pitchshift",       "Pitch",              "", "" },
        { "fx.livepitch",        "Pitch",              "", "" },

        // ---- Lo-fi & Drive ------------------------------------------------------
        { "fx.srreduce",         "Lo-fi & Drive",      "", "" },
        { "fx.bitcrush",         "Lo-fi & Drive",      "", "" },
        { "fx.nyquistfolder",    "Lo-fi & Drive",      "", "" },
        { "fx.tapewobble",       "Lo-fi & Drive",      "", "" },
        { "fx.drive",            "Lo-fi & Drive",      "", "" },
        { "fx.waveshaper",       "Lo-fi & Drive",      "", "" },
        { "fx.clippreserve",     "Lo-fi & Drive",      "", "" },
        { "fx.clipfold",         "Lo-fi & Drive",      "", "" },
        { "fx.noiseexciter",     "Lo-fi & Drive",      "", "" },

        // ---- Filters & EQ -------------------------------------------------------
        { "filter.lowpass",      "Filters & EQ",       "modDepth", "" },
        { "filter.highpass",     "Filters & EQ",       "modDepth", "" },
        { "filter.bandpass",     "Filters & EQ",       "modDepth", "" },
        { "filter.notch",        "Filters & EQ",       "modDepth", "" },
        { "filter.bell",         "Filters & EQ",       "modDepth", "" },
        { "filter.ladder",       "Filters & EQ",       "modDepth", "" },
        { "filter.warmladder",   "Filters & EQ",       "egInt kbdTrack", "" },
        { "filter.aquafilter",   "Filters & EQ",       "modDepth", "" },
        { "filter.svf",          "Filters & EQ",       "modDepth", "" },
        { "filter.dualfilter",   "Filters & EQ",       "hpfExt lpfExt", "" },
        { "filter.formant",      "Filters & EQ",       "", "" },
        { "filter.combfilter",   "Filters & EQ",       "pitchDepth", "" },
        { "fx.centercomb",       "Filters & EQ",       "", "" },
        { "filter.panfilter",    "Filters & EQ",       "", "" },
        { "filter.shelfeq",      "Filters & EQ",       "", "" },
        { "filter.programeq",    "Filters & EQ",       "", "" },
        { "filter.tilteq",       "Filters & EQ",       "", "" },
        { "filter.rippleeq",     "Filters & EQ",       "", "" },
        { "filter.fmfilter",     "Filters & EQ",       "", "" },
        { "filter.equalloudness","Filters & EQ",       "saveIR", "" },

        // ---- Modulation ---------------------------------------------------------
        { "fx.chorus",           "Modulation",         "", "" },
        { "fx.liquidchor",       "Modulation",         "", "" },
        { "fx.ensemble",         "Modulation",         "", "" },
        { "fx.flanger",          "Modulation",         "", "" },
        { "fx.phaser",           "Modulation",         "", "" },
        { "fx.stereophaser",     "Modulation",         "", "" },
        { "fx.circulator",       "Modulation",         "", "" },
        { "fx.rotary",           "Modulation",         "", "" },
        { "fx.wah",              "Modulation",         "modDepth", "" },

        // ---- Delays ---------------------------------------------------------------
        { "fx.freedelay",        "Delays",             "", "" },
        { "fx.delay",            "Delays",             "", "" },
        { "fx.echo",             "Delays",             "", "" },
        { "fx.crossdelay",       "Delays",             "", "" },
        { "fx.dubecho",          "Delays",             "", "" },
        { "fx.tapeecho",         "Delays",             "", "" },
        { "fx.multibanddelay",   "Delays",             "", "" },
        { "fx.adelaysr",         "Delays",             "", "" },

        // ---- Reverbs --------------------------------------------------------------
        { "fx.reverb",           "Reverbs",            "", "" },
        { "fx.aquaton",          "Reverbs",            "", "" },
        { "fx.smoothhall",       "Reverbs",            "", "" },
        { "fx.bloomverb",        "Reverbs",            "", "" },
        { "fx.shimmerverb",      "Reverbs",            "", "" },
        { "fx.springer",         "Reverbs",            "", "" },
        { "fx.springtank",       "Reverbs",            "", "" },

        // ---- Dynamics & Stereo ----------------------------------------------------
        { "fx.compress",         "Dynamics & Stereo",  "", "" },
        { "fx.limiter",          "Dynamics & Stereo",  "", "" },
        { "fx.fet",              "Dynamics & Stereo",  "", "" },
        { "fx.opto",             "Dynamics & Stereo",  "", "" },
        { "fx.threebandcomp",    "Dynamics & Stereo",  "", "" },
        { "fx.stereowidth",      "Dynamics & Stereo",  "", "" },
        { "fx.quadrature",       "Dynamics & Stereo",  "saveIR", "" },

        // ---- Spectral -------------------------------------------------------------
        { "fx.specfilter",       "Spectral",           "", "" },
        { "fx.specgate",         "Spectral",           "", "" },
        { "fx.specenhance",      "Spectral",           "", "" },
        { "fx.specdelay",        "Spectral",           "", "" },
        { "fx.specfreeze",       "Spectral",           "", "" },
        { "fx.specquantize",     "Spectral",           "loadCycle noteSource", "noteSource=0" },
        { "fx.sineretuner",      "Spectral",           "", "" },

        // ---- Texture & Glitch -------------------------------------------------------
        { "fx.granulation",      "Texture & Glitch",   "", "" },
        { "fx.modalbody",        "Texture & Glitch",   "track", "track=0" },
        { "fx.reverser",         "Texture & Glitch",   "", "" },
        { "fx.stutter",          "Texture & Glitch",   "", "" },
        { "fx.tapestop",         "Texture & Glitch",   "", "" },
        { "fx.beatrepeat",       "Texture & Glitch",   "", "" },

        { "fx.vocode",           "Texture & Glitch",   "", "" },

        // ---- Plugins (whole, with their own engines) ------------------------------
        { "plugin.bandpassmod",  "Plugins",            "midiLock", "midiLock=0" },
        { "plugin.phorest",      "Plugins",            "", "" },
        { "plugin.tapelectric",  "Plugins",            "", "" },
        { "plugin.vocode",       "Plugins",            "", "" },
        { "plugin.automorpheq",  "Plugins",            "", "" },
        { "plugin.83chorusverb", "Plugins",            "", "" },
        { "plugin.alphabetafx",  "Plugins",            "env_midi", "env_midi=0" },
        { "plugin.granulatefx",  "Plugins",            "", "" },
        { "plugin.resonate",     "Plugins",            "midi_enabled", "midi_enabled=0" },

        // ---- Routing and utilities -------------------------------------------------
        { "loop.return",         "Routing",            "", "" },
        { "loop.send",           "Routing",            "", "" },
        { "util.autolanes",      "Utilities",          "", "", 0 },
        { "rec.flac",            "Utilities",          "", "", 4 },

        // ---- Viewers (the app's own) ----------------------------------------------
        { "view.waveform",       "Viewers",            "", "" },
        { "view.periodogram",    "Viewers",            "", "" },
        { "view.spectrogram",    "Viewers",            "", "" },
    };
    return list;
}

const CatalogEntry* findCatalogEntry (const juce::String& typeId)
{
    for (auto& e : catalog())
        if (typeId == e.typeId)
            return &e;
    return nullptr;
}
}
