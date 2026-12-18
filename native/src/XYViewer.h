// Aquanode Music - the XY Filter: the stereo picture of the sound, and only the part of it drawn heard.
//
// On the Spectral Filter's machinery (SpectralCore: a Hann STFT, 75 % overlap, its FFT size on the card,
// its latency reported, so parallel mode lines up). Every frequency (every bin of the FFT) is a point in
// one of two pictures:
//
//  L x R              left across, right up, as an XY scope (a goniometer) shows the samples - but for each
//                     frequency on its own: where its own figure points (the tip of its Lissajous line,
//                     signed by the phase between the channels, so what is out of phase lies across the
//                     other diagonal), how far out by its level (-60 dB in the middle, 0 dB at the edge).
//                     The figure has two tips, one each side of the middle. Mirror on: a frequency is heard
//                     when either lies in the region (each shape works mirrored through the middle as
//                     well). Mirror off: each frequency is the one tip on the side of the mono diagonal's
//                     upper half (left plus right positive), heard only where that one lies.
//  Spread x Frequency where it is between left and right across (from the two levels), its frequency up
//                     (20 Hz at the bottom to the top of the spectrum, in octaves).
//
// The region: shapes drawn with a finger (lassos, as many as wanted, kept with the module's state; each
// picture has its own). With none drawn everything is heard. Every frame decides afresh, frequency by
// frequency, where it lies now (no smoothing over time: that would blur a frequency's wandering place into
// a mere frequency filter). Invert hears what lies outside them, Depth is how far the rest is taken down.
// Soften (the param "feather", as before): the shapes act wholly and their effect fades out beyond their
// edge instead of stopping at it - in the picture (a rim around them, up to 15 % of it wide), and across
// the frequencies: within twice that rim, a frequency next to one in the shapes (up to 6 bins away) is
// taken along, fading out, so a tone at the edge keeps its whole peak in the FFT and the cut is gentle -
// fewer of the FFT's watery artefacts, and the region only ever grows outwards, never jumps. Inverted, the
// same: what the shapes cut, fading out beyond them.
#pragma once

#include "Modules/Effects/Spectral/SpectralCore.h"
#include <mutex>
#include <vector>

namespace aqm
{

class XYViewerModule final : public aquanode::SpectralModuleBase
{
public:
    enum ParamIndex { pMode = 0, pInvert, pSoft, pDepth, pMirror };
    static constexpr int kGrid = 128;          // the region, sampled (each picture)
    static constexpr int kMaxShapes = 16, kMaxPoints = 160;

    XYViewerModule();
    static aquanode::ModuleDescriptor descriptor();

    void prepare (double sr) override;
    void reset() override;
    void blockStart() override;
    juce::String saveCustomState() const override;
    void loadCustomState (const juce::String& state) override;
    std::unique_ptr<juce::Component> createExtraContentComponent() override { return nullptr; }
    int extraContentHeight() const override { return 0; }

    // (the screen) the picture now: [mode, bins, 0, bins x (u, v, dB, heard)]; u, v in 0..1 (v up), heard
    // 0..1 (lying in the region now). Returns the number of values written.
    int displayData (float* out, int maxN);

    // the region of a picture: the shapes as "u,v u,v ...;u,v ..." (picture 0 | picture 1)
    using Shape = std::vector<std::pair<float, float>>;

protected:
    bool wantsStereoFrame() const override { return true; }
    void processStereoSpectrum (std::complex<float>* left, std::complex<float>* right) override;
    void processSpectrum (int, std::complex<float>*, const std::complex<float>*) override {}
    int curveParamOffset() const override { return -1; }

private:
    void rebuildRegions();                                  // (message thread)
    float distanceAt (const std::vector<float>& g, float u, float v) const;
    static void project (int mode, std::complex<float> l, std::complex<float> r, int bin, double sr, int size,
                         float& u, float& v, float& db);

    std::vector<Shape> shapes[2];                           // (message thread)
    std::vector<float> heard, spread, dist;                 // (audio thread) each bin's: in the shapes, after Soften; its distance to them
    // the regions, as each cell's distance to the shapes' edge (in cells; inside negative): built on the
    // message thread, handed to the audio thread at a block's start
    std::mutex regionLock;
    std::vector<float> regionNext[2], regionLive[2];
    bool hasNext[2] { false, false }, hasLive[2] { false, false };
    std::atomic<bool> regionsWaiting { false };

    // what the screen is shown: the last frame's points
    std::mutex shownLock;
    std::vector<float> shown;                               // bins x (u, v, dB, heard)
    int shownBins { 0 }, shownMode { 0 };
};

} // namespace aqm
