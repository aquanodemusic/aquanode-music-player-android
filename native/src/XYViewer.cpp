#include "XYViewer.h"

namespace aqm
{
using namespace aquanode;

ModuleDescriptor XYViewerModule::descriptor()
{
    ModuleDescriptor d;
    d.typeId = "fx.xyviewer";
    d.displayName = "XY Filter";
    d.description =
        "The stereo picture of the sound, each frequency a point: left against right as an XY scope, or "
        "where it sits between left and right against its frequency. Draw shapes on it with a finger: only "
        "what lies in them is heard.";
    d.section = ModuleSection::Effect;
    d.sidebarOrder = 19;
    d.sockets = {
        audioIn  ("audioIn",  "Audio In"),
        audioOut ("audioOut", "Audio Out")
    };
    d.params = {
        makeCombo ("mode", "Picture", { "L x R", "Spread x Frequency" }, 0).noMod(),
        makeCombo ("invert", "Invert", { "Off", "On" }, 0).noMod(),
        // (its id from when it was Feather: saved chains keep their setting)
        makeRotary ("feather", "Soften", 0.0f, 100.0f, 25.0f, 0, "%"),
        makeRotary ("depth", "Depth", 0.0f, 100.0f, 100.0f, 0, "%"),
        makeCombo ("mirror", "Mirror", { "Off", "On" }, 1).noMod().whenMissing (1.0f),
    };
    // the FFT size, as on the other spectral modules (2048 here: close frequencies apart)
    d.params.push_back (makeCombo ("fftSize", "FFT", fftSizeChoices(), 2, 8, 2).routing().whenMissing (2.0f));
    return d;
}

XYViewerModule::XYViewerModule() : SpectralModuleBase (1, 0.5f)
{
    for (int m = 0; m < 2; ++m)
    {
        regionNext[m].assign ((size_t) (kGrid * kGrid), 0.0f);
        regionLive[m].assign ((size_t) (kGrid * kGrid), 0.0f);
    }
    shown.assign ((size_t) kNumBins * 4, 0.0f);
    heard.assign ((size_t) kNumBins, 1.0f);
    spread.assign ((size_t) kNumBins, 1.0f);
    dist.assign ((size_t) kNumBins, 0.0f);
}

void XYViewerModule::prepare (double sr)
{
    SpectralModuleBase::prepare (sr);
}

void XYViewerModule::reset()
{
    SpectralModuleBase::reset();
}

void XYViewerModule::blockStart()
{
    SpectralModuleBase::blockStart();
    // new regions from the screen (if it is not handing them over right now)
    if (regionsWaiting.load (std::memory_order_acquire))
    {
        std::unique_lock<std::mutex> lk (regionLock, std::try_to_lock);
        if (lk.owns_lock())
        {
            for (int m = 0; m < 2; ++m)
            {
                std::copy (regionNext[m].begin(), regionNext[m].end(), regionLive[m].begin());
                hasLive[m] = hasNext[m];
            }
            regionsWaiting.store (false, std::memory_order_release);
        }
    }
}

// where a frequency (bin) lies in a picture: u across, v up, both 0..1; db its level
void XYViewerModule::project (int mode, std::complex<float> l, std::complex<float> r, int bin, double sr, int size,
                              float& u, float& v, float& db)
{
    const float toAmp = 4.0f / (float) size;   // a sine's amplitude from its bin (Hann)
    if (mode == 0)
    {
        // the tip of the frequency's own Lissajous figure: its long axis, where both channels' phases
        // together turn it furthest out (signed: out of phase lies across the other diagonal)
        const float th = 0.5f * std::arg (l * l + r * r);
        const std::complex<float> rot = std::polar (1.0f, -th);
        float x = (l * rot).real() * toAmp, y = (r * rot).real() * toAmp;
        // (of the figure's two tips: the one on the upper side of the out-of-phase diagonal)
        if (x + y < 0.0f || (x + y == 0.0f && x < 0.0f)) { x = -x; y = -y; }
        const float amp = std::sqrt (x * x + y * y);
        db = 20.0f * std::log10 (juce::jmax (amp, 1.0e-7f));
        const float rho = juce::jlimit (0.0f, 1.0f, (db + 60.0f) / 60.0f);
        const float ang = std::atan2 (y, x);
        u = 0.5f + 0.5f * rho * std::cos (ang);
        v = 0.5f + 0.5f * rho * std::sin (ang);
    }
    else
    {
        // between left (0) and right (1), from the two levels; the frequency in octaves from 20 Hz
        const float ml = std::abs (l), mr = std::abs (r);
        u = (ml + mr) > 1.0e-12f ? std::atan2 (mr, ml) / juce::MathConstants<float>::halfPi : 0.5f;
        const double f = juce::jmax (20.0, (double) bin * sr / (double) size);
        v = (float) juce::jlimit (0.0, 1.0, std::log (f / 20.0) / std::log (juce::jmax (40.0, sr * 0.5) / 20.0));
        db = 20.0f * std::log10 (juce::jmax (std::sqrt (ml * ml + mr * mr) * toAmp, 1.0e-7f));
    }
}

float XYViewerModule::distanceAt (const std::vector<float>& g, float u, float v) const
{
    const float x = juce::jlimit (0.0f, (float) (kGrid - 1), u * (float) (kGrid - 1));
    const float y = juce::jlimit (0.0f, (float) (kGrid - 1), v * (float) (kGrid - 1));
    const int x0 = juce::jmin (kGrid - 2, (int) x), y0 = juce::jmin (kGrid - 2, (int) y);
    const float fx = x - (float) x0, fy = y - (float) y0;
    const float* row0 = g.data() + (size_t) (y0 * kGrid);
    const float* row1 = row0 + kGrid;
    const float a = row0[x0] + fx * (row0[x0 + 1] - row0[x0]);
    const float b = row1[x0] + fx * (row1[x0 + 1] - row1[x0]);
    return a + fy * (b - a);
}

void XYViewerModule::processStereoSpectrum (std::complex<float>* left, std::complex<float>* right)
{
    const int mode = juce::jlimit (0, 1, (int) std::lround (param (pMode)));
    const bool invert = param (pInvert) > 0.5f;
    const bool mirror = mode == 0 && param (pMirror) > 0.5f;
    const float depth = juce::jlimit (0.0f, 1.0f, param (pDepth) * 0.01f);
    const float soft = juce::jlimit (0.0f, 100.0f, param (pSoft)) * 0.01f;
    const auto& region = regionLive[mode];
    const bool any = hasLive[mode];
    // Soften's rim around the shapes (cells of the grid, up to 15 % of the picture), falling as a raised
    // cosine; at 0 the edge is sharp
    const float rim = soft * 0.15f * (float) kGrid;
    auto cover = [] (float d, float width)
    {
        if (d <= 0.0f) return 1.0f;
        if (width < 0.5f || d >= width) return 0.0f;
        return 0.5f + 0.5f * std::cos (juce::MathConstants<float>::pi * d / width);
    };

    std::unique_lock<std::mutex> show (shownLock, std::try_to_lock);
    float* s = shown.data();
    for (int k = 0; k < numBins; ++k)
    {
        float u, v, db;
        project (mode, left[k], right[k], juce::jmax (1, k), sampleRate, fftSize, u, v, db);
        float d = -1.0f, in = 1.0f;
        if (any)
        {
            // this frame, how far the frequency lies from the shapes now (either tip, mirrored)
            d = distanceAt (region, u, v);
            if (mirror) d = juce::jmin (d, distanceAt (region, 1.0f - u, 1.0f - v));
            in = cover (d, rim);
        }
        dist[(size_t) k] = d;
        heard[(size_t) k] = in;
        if (show.owns_lock())
        {
            s[(size_t) k * 4] = u; s[(size_t) k * 4 + 1] = v; s[(size_t) k * 4 + 2] = db;
        }
    }
    // Soften across the frequencies: a frequency next to one in the shapes (up to 6 bins away) is taken
    // along, fading out - but only within twice the rim, so the region grows outwards with the knob
    const float radius = any ? soft * 6.0f : 0.0f;
    const int reach = (int) std::ceil (radius);
    if (reach >= 1)
    {
        float fall[8];
        for (int j = 0; j <= reach && j < 8; ++j)
            fall[j] = (float) j > radius ? 0.0f : 0.5f + 0.5f * std::cos (juce::MathConstants<float>::pi * (float) j / (radius + 1.0f));
        for (int k = 0; k < numBins; ++k)
        {
            float g = heard[(size_t) k];
            const float near = cover (dist[(size_t) k], 2.0f * rim);
            if (near > g)
            {
                float lift = 0.0f;
                for (int j = 1; j <= reach && j < 8; ++j)
                {
                    if (k - j >= 0) lift = juce::jmax (lift, heard[(size_t) (k - j)] * fall[j]);
                    if (k + j < numBins) lift = juce::jmax (lift, heard[(size_t) (k + j)] * fall[j]);
                }
                g = juce::jmax (g, juce::jmin (near, lift));
            }
            spread[(size_t) k] = g;
        }
    }
    else
        std::copy (heard.begin(), heard.begin() + numBins, spread.begin());
    for (int k = 0; k < numBins; ++k)
    {
        // heard: what is in the shapes (inverted, what is not); with none drawn, everything
        const float in = any && invert ? 1.0f - spread[(size_t) k] : spread[(size_t) k];
        const float g = 1.0f - depth + depth * in;
        left[k] *= g;
        right[k] *= g;
        if (show.owns_lock()) s[(size_t) k * 4 + 3] = in;
    }
    if (show.owns_lock())
    {
        shownBins = numBins;
        shownMode = mode;
    }
}

int XYViewerModule::displayData (float* out, int maxN)
{
    if (maxN < 3) return 0;
    const int mode = juce::jlimit (0, 1, (int) std::lround (getParameter ("mode")));
    std::lock_guard<std::mutex> lk (shownLock);
    const int bins = shownMode == mode ? juce::jmin (shownBins, (maxN - 3) / 4) : 0;
    out[0] = (float) mode;
    out[1] = (float) bins;
    out[2] = 0.0f;
    std::copy (shown.begin(), shown.begin() + bins * 4, out + 3);
    return 3 + bins * 4;
}

//==============================================================================
// the drawn shapes: kept as text, sampled onto a grid with a soft edge
//==============================================================================
juce::String XYViewerModule::saveCustomState() const
{
    juce::String s ("XY1");
    for (int m = 0; m < 2; ++m)
    {
        s << "|";
        for (size_t k = 0; k < shapes[m].size(); ++k)
        {
            if (k > 0) s << ";";
            for (size_t i = 0; i < shapes[m][k].size(); ++i)
            {
                if (i > 0) s << " ";
                s << juce::String (shapes[m][k][i].first, 4) << "," << juce::String (shapes[m][k][i].second, 4);
            }
        }
    }
    return s;
}

void XYViewerModule::loadCustomState (const juce::String& state)
{
    if (! state.startsWith ("XY1")) return;
    const auto parts = juce::StringArray::fromTokens (state, "|", "");
    for (int m = 0; m < 2; ++m)
    {
        shapes[m].clear();
        if (m + 1 >= parts.size()) continue;
        for (auto& sh : juce::StringArray::fromTokens (parts[m + 1], ";", ""))
        {
            Shape shape;
            for (auto& pt : juce::StringArray::fromTokens (sh, " ", ""))
            {
                if (! pt.containsChar (',')) continue;
                const float u = pt.upToFirstOccurrenceOf (",", false, false).getFloatValue();
                const float v = pt.fromFirstOccurrenceOf (",", false, false).getFloatValue();
                if (std::isfinite (u) && std::isfinite (v) && (int) shape.size() < kMaxPoints)
                    shape.emplace_back (juce::jlimit (0.0f, 1.0f, u), juce::jlimit (0.0f, 1.0f, v));
            }
            if (shape.size() >= 3 && (int) shapes[m].size() < kMaxShapes)
                shapes[m].push_back (std::move (shape));
        }
    }
    rebuildRegions();
}

// each picture's shapes onto the grid: inside (any shape, by winding), then each cell's distance to their
// edge (chamfer-measured, in cells; inside negative) - Soften reads its rim from it
void XYViewerModule::rebuildRegions()
{
    const int N = kGrid;
    std::vector<char> inside ((size_t) (N * N));
    std::vector<float> dIn ((size_t) (N * N)), dOut ((size_t) (N * N));
    float built[2][kGrid * kGrid];
    bool any[2] { false, false };
    for (int m = 0; m < 2; ++m)
    {
        any[m] = ! shapes[m].empty();
        for (int y = 0; y < N; ++y)
            for (int x = 0; x < N; ++x)
            {
                const float px = (float) x / (float) (N - 1), py = (float) y / (float) (N - 1);
                bool in = false;
                for (auto& sh : shapes[m])
                {
                    int wind = 0;
                    const size_t n = sh.size();
                    for (size_t i = 0; i < n; ++i)
                    {
                        const auto& a = sh[i];
                        const auto& b = sh[(i + 1) % n];
                        if (a.second <= py)
                        {
                            if (b.second > py && (b.first - a.first) * (py - a.second) - (px - a.first) * (b.second - a.second) > 0.0f) ++wind;
                        }
                        else if (b.second <= py && (b.first - a.first) * (py - a.second) - (px - a.first) * (b.second - a.second) < 0.0f) --wind;
                    }
                    if (wind != 0) { in = true; break; }
                }
                inside[(size_t) (y * N + x)] = in ? 1 : 0;
            }
        // the distance (in cells) of every cell to the nearest of the other kind, both ways
        for (int pass = 0; pass < 2; ++pass)
        {
            auto& d = pass == 0 ? dIn : dOut;
            const char want = pass == 0 ? 1 : 0;   // dIn: inside cells' distance to the outside
            constexpr float big = 1.0e9f, a1 = 1.0f, a2 = 1.41421356f;
            for (int i = 0; i < N * N; ++i) d[(size_t) i] = inside[(size_t) i] == want ? big : 0.0f;
            for (int y = 0; y < N; ++y)
                for (int x = 0; x < N; ++x)
                {
                    float& c = d[(size_t) (y * N + x)];
                    if (c == 0.0f) continue;
                    if (x > 0) c = juce::jmin (c, d[(size_t) (y * N + x - 1)] + a1);
                    if (y > 0)
                    {
                        c = juce::jmin (c, d[(size_t) ((y - 1) * N + x)] + a1);
                        if (x > 0) c = juce::jmin (c, d[(size_t) ((y - 1) * N + x - 1)] + a2);
                        if (x < N - 1) c = juce::jmin (c, d[(size_t) ((y - 1) * N + x + 1)] + a2);
                    }
                }
            for (int y = N - 1; y >= 0; --y)
                for (int x = N - 1; x >= 0; --x)
                {
                    float& c = d[(size_t) (y * N + x)];
                    if (c == 0.0f) continue;
                    if (x < N - 1) c = juce::jmin (c, d[(size_t) (y * N + x + 1)] + a1);
                    if (y < N - 1)
                    {
                        c = juce::jmin (c, d[(size_t) ((y + 1) * N + x)] + a1);
                        if (x < N - 1) c = juce::jmin (c, d[(size_t) ((y + 1) * N + x + 1)] + a2);
                        if (x > 0) c = juce::jmin (c, d[(size_t) ((y + 1) * N + x - 1)] + a2);
                    }
                }
        }
        for (int i = 0; i < N * N; ++i)
            // (the edge half way between an inside cell and an outside one)
            built[m][i] = inside[(size_t) i] ? 0.5f - dIn[(size_t) i] : dOut[(size_t) i] - 0.5f;
    }
    std::lock_guard<std::mutex> lk (regionLock);
    for (int m = 0; m < 2; ++m)
    {
        std::copy (built[m], built[m] + N * N, regionNext[m].begin());
        hasNext[m] = any[m];
    }
    regionsWaiting.store (true, std::memory_order_release);
}

AQUANODE_REGISTER_MODULE (XYViewerModule, XYViewerModule::descriptor)

} // namespace aqm
