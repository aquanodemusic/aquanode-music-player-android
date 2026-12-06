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
        { "fx.splinefold",       "Lo-fi & Drive",      "biasDepth", "" },
        { "fx.noiseexciter",     "Lo-fi & Drive",      "", "" },

        // ---- Filters & EQ -------------------------------------------------------
        { "filter.lowpass",      "Filters & EQ",       "modDepth", "" },
        { "filter.highpass",     "Filters & EQ",       "modDepth", "" },
        { "filter.bandpass",     "Filters & EQ",       "modDepth", "" },
        { "filter.notch",        "Filters & EQ",       "modDepth", "" },
        { "filter.bell",         "Filters & EQ",       "modDepth", "" },
        { "filter.graphic7",     "Filters & EQ",       "selected spectrum", "" },
        { "filter.belleq",       "Filters & EQ",       "", "" },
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
        { "filter.filtertable",  "Filters & EQ",       "view", "" },
        { "fx.pitcheq",          "Filters & EQ",       "", "" },
        { "filter.resonance",    "Filters & EQ",       "reactance", "" },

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
        { "fx.beatstretcher",    "Texture & Glitch",   "", "" },
        { "fx.trancegate",       "Texture & Glitch",   "steps", "" },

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

// the short explainers the effect picker shows (as in README.md's table)
const char* catalogBlurb (const juce::String& typeId)
{
    static const std::pair<const char*, const char*> blurbs[] = {
        { "fx.pitchshift", "Grain-based pitch shift, ±2 octaves" },
        { "fx.livepitch", "Pitch and formants moved separately" },
        { "fx.srreduce", "Sample-rate reduction, aliasing shimmer" },
        { "fx.bitcrush", "Bit-depth reduction, 12-bit to 1-bit" },
        { "fx.nyquistfolder", "Folds the highs back below a lower Nyquist" },
        { "fx.tapewobble", "Wow and flutter of a worn tape" },
        { "fx.drive", "Tube, tape, fuzz or crush distortion" },
        { "fx.waveshaper", "Tanh, sine fold, hard clip or rectify" },
        { "fx.clippreserve", "Hard clipper that keeps the detail" },
        { "fx.clipfold", "Folds or wraps peaks back instead of clipping" },
        { "fx.noiseexciter", "Band-passed noise following the sound" },
        { "filter.lowpass", "Clean 12/24 dB lowpass" },
        { "filter.highpass", "Clean 12/24 dB highpass" },
        { "filter.bandpass", "One band through, narrow to wide" },
        { "filter.notch", "Cuts out a narrow band" },
        { "filter.bell", "One peaking EQ band" },
        { "filter.ladder", "4-pole ladder with drive and resonance" },
        { "filter.warmladder", "Saturating 24 dB polysynth-style lowpass" },
        { "filter.aquafilter", "AquaFilter's driven ladder and SVF" },
        { "filter.svf", "Glides from lowpass via bandpass to highpass" },
        { "filter.dualfilter", "Screaming resonant highpass into lowpass" },
        { "filter.formant", "Vowel filter morphing A E I O U" },
        { "filter.combfilter", "Delay-line comb that rings at a pitch" },
        { "fx.centercomb", "Peaks spread around a centre frequency" },
        { "filter.panfilter", "Pans a filtered part away from the rest" },
        { "filter.shelfeq", "Three-band tone shaper" },
        { "filter.programeq", "Passive tube EQ with its low-end trick" },
        { "filter.tilteq", "Tilts the spectrum brighter or darker" },
        { "filter.rippleeq", "Wave-shaped EQ ripples" },
        { "filter.fmfilter", "An FM spectrum as the filter curve" },
        { "filter.equalloudness", "Fletcher-Munson loudness compensation" },
        { "fx.chorus", "Classic stereo chorus" },
        { "fx.liquidchor", "Liquid chorus / flanger" },
        { "fx.ensemble", "Vintage polysynth chorus and ensemble" },
        { "fx.flanger", "Jet-plane sweep" },
        { "fx.phaser", "2–12 stage phaser" },
        { "fx.stereophaser", "Phaser with left and right drifting apart" },
        { "fx.circulator", "Phase dispersion, metallic chirps" },
        { "fx.rotary", "Rotating speaker cabinet" },
        { "fx.wah", "Wah pedal, manual or auto" },
        { "fx.freedelay", "Any delay time, from one sample to 10 s" },
        { "fx.delay", "Tempo-synced stereo delay" },
        { "fx.echo", "Tape-style echo, stereo or ping-pong" },
        { "fx.crossdelay", "Separate left/right times, cross feedback" },
        { "fx.dubecho", "Two-head dub tape echo" },
        { "fx.tapeecho", "Three-head tape echo with spring reverb" },
        { "fx.multibanddelay", "Lows, mids and highs echo separately" },
        { "fx.adelaysr", "Delay with a shaped envelope per repeat" },
        { "fx.reverb", "Classic reverb with pre-delay" },
        { "fx.aquaton", "Lush FDN reverb with freeze" },
        { "fx.smoothhall", "Smooth hall without metallic ringing" },
        { "fx.bloomverb", "Reverb that swells open" },
        { "fx.shimmerverb", "Reverb whose tail climbs in pitch" },
        { "fx.springer", "Modelled spring tank" },
        { "fx.springtank", "Four-spring tank" },
        { "fx.compress", "Clean stereo compressor" },
        { "fx.limiter", "Fast peak limiter" },
        { "fx.fet", "Fast, punchy FET compression" },
        { "fx.opto", "Smooth optical levelling" },
        { "fx.threebandcomp", "Upward and downward in three bands" },
        { "fx.stereowidth", "Mid/side width, Haas, bass mono" },
        { "fx.quadrature", "Wide stereo that sums to mono cleanly" },
        { "fx.specfilter", "Draw the spectrum's gain freehand" },
        { "fx.specgate", "Gates each frequency against a drawn line" },
        { "fx.specenhance", "Lifts or caps each frequency to a curve" },
        { "fx.specdelay", "Each frequency delayed on its own" },
        { "fx.specfreeze", "Freezes or stretches the spectrum" },
        { "fx.specquantize", "Moves every partial to notes of a 12 × 12 matrix" },
        { "fx.sineretuner", "Resynthesises the sound retuned to a scale" },
        { "fx.granulation", "Live grain cloud" },
        { "fx.modalbody", "Plays the sound into a resonating object" },
        { "fx.reverser", "Plays windows backwards" },
        { "fx.stutter", "Repeats a caught slice" },
        { "fx.tapestop", "Tape slowing to a halt" },
        { "fx.beatrepeat", "Random stutters on the beat" },
        { "fx.vocode", "The song vocoding itself" },
        { "plugin.bandpassmod", "A band stepping in time, with drive and echo" },
        { "plugin.phorest", "Deep phaser, up to 48 stages" },
        { "plugin.tapelectric", "Tape deck hum, noise, drift and saturation" },
        { "plugin.vocode", "Filter-bank vocoder, up to 256 bands" },
        { "plugin.automorpheq", "Seven morphing bell filters" },
        { "plugin.83chorusverb", "Chorus, delay, phaser and reverb rack" },
        { "plugin.alphabetafx", "AlphaBeta's drive, filter and chorus" },
        { "plugin.granulatefx", "Live grains scattered back" },
        { "plugin.resonate", "Seven-voice tuned resonator" },
        { "loop.return", "Feedback loop across the effects between" },
        { "loop.send", "Sends the sound back to a Return" },
        { "util.autolanes", "Four lanes moving knobs in places 2–5 (place 1 only)" },
        { "rec.flac", "Records up to 3 min to FLAC (place 5 only)" },
        { "view.waveform", "Oscilloscope" },
        { "view.periodogram", "Spectrum, plain or reassigned" },
        { "view.spectrogram", "Rolling spectrum over time" },
        { "filter.belleq", "Graphic EQ with 3 bells to drag" },
        { "filter.graphic7", "Graphic EQ with 7 filters to drag" },
        { "filter.resonance", "Finds and cuts ringing resonances" },
        { "filter.filtertable", "Position glides through eight EQ curves" },
        { "fx.pitcheq", "Dampens every note outside the chosen keys" },
        { "fx.splinefold", "Wavefolder whose fold you draw" },
        { "fx.beatstretcher", "Half speed, tape stop, stutter over a bar" },
        { "fx.trancegate", "Step gate in tempo, up to 32 steps" },
    };
    for (auto& [t, b] : blurbs)
        if (typeId == t)
            return b;
    return nullptr;
}
}
