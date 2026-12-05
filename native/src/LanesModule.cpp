// Aquanode Music: Aquanode Modular's Automation Lanes module (Source/Modules/Utilities/Control/
// AutomationLanesModule.cpp), its sound and pattern code unchanged; the card (LanesView) and the
// patch auto-connect are left out, and a few accessors let the app draw and roll the lanes.
//==============================================================================
// Automation Lanes (6.7.11) - four lanes of automation, four outputs.
//
// Every lane runs over Length (1/2 bar .. 8 bars, in time with the bars) in
// steps of its own (Step: 1/32 bar .. 2 bars), and each step's shape says
// what it does with its height: Ramp (rises to it), Slanted (glides from one
// height to the next), Stairs (holds it), Sine (a smooth swell up to it and
// back), Random (holds a random one), On/Off (a gate), Spline (a smooth
// curve through the heights), Draw (a free line drawn on the card). Since
// 6.7.12 every step has a shape of its own (tap a step in the strip under the
// lane); the lane's Shape sets them all at once and shows Mixed when they
// differ. Roll (on each lane) throws a new pattern; Throw All rolls every
// lane - shapes, steps and patterns. Draw on a lane to change it: drag across
// the steps to set their heights, or paint the line in Draw steps.
//
// The outputs drive knobs absolutely, as Curve CV does: 0..1 is the knob's
// whole range, a cable's depth blends the knob's own setting (0 %) with the
// lane (100 %, the default). Smooth rounds every change off a little (no
// clicks on gates). Restart In starts the lanes again from their beginning.
//
// From the sidebar it can come with four effects (Stutter, Reverser, Tape
// Stop, SR Reduce, Bitcrush, Gater, Delay or Pitch Shift, chosen at random),
// each lane already on its effect's amount - and with a patch of only one
// sound source and an Audio Out, the four wired in parallel to it.
// Global. Input: Restart In. Outputs: Lane 1 - 4.
//==============================================================================
#include "Modules/Core/ModuleCore.h"
#include "Modules/Shared/MidiTake.h"
#include "Modules/Shared/LookPalette.h"
// (Aquanode Music: the engine header is not needed without the card and the auto-connect)

using namespace aquanode;

namespace lanes
{
    constexpr int kLanes = 4;
    constexpr int kMaxSteps = 256;
    constexpr int kDrawRes = 512;
    enum Shape { sRamp = 0, sSlanted, sStairs, sSine, sRandom, sOnOff, sSpline, sDraw, kNumShapes, kMixed = kNumShapes };
    const juce::StringArray kShapeNames { "Ramp", "Slanted", "Stairs", "Sine", "Random", "On/Off", "Spline", "Draw" };
    const juce::StringArray kComboNames { "Ramp", "Slanted", "Stairs", "Sine", "Random", "On/Off", "Spline", "Draw", "Mixed" };
    const juce::StringArray kLengthNames { "1/2 bar", "1 bar", "2 bars", "4 bars", "8 bars" };
    constexpr double kLengthBars[5] = { 0.5, 1.0, 2.0, 4.0, 8.0 };
    const juce::StringArray kStepNames { "1/32 bar", "1/16 bar", "1/8 bar", "1/4 bar", "1/2 bar", "1 bar", "2 bars" };
    constexpr double kStepBars[7] = { 1.0 / 32.0, 1.0 / 16.0, 1.0 / 8.0, 0.25, 0.5, 1.0, 2.0 };
    const juce::Colour kColours[kLanes] = { juce::Colour (0xff4fd8c8), juce::Colour (0xffffb04f), juce::Colour (0xffff7fb8), juce::Colour (0xffa8e05a) };

    struct Lane
    {
        std::array<float, kMaxSteps> heights {};
        std::array<float, kDrawRes> drawn {};
        std::array<std::uint8_t, kMaxSteps> shapes {};   // (6.7.12) each step's own shape
    };

    // a lane's value at x (0..1 through Length) for its number of steps, each
    // step with its own shape
    inline float valueAt (const Lane& l, int steps, double x)
    {
        x = x - std::floor (x);
        steps = juce::jlimit (1, kMaxSteps, steps);
        const double sp = x * steps;
        const int i = juce::jlimit (0, steps - 1, (int) sp);
        const float frac = (float) (sp - i);
        const int shape = juce::jmin ((int) l.shapes[(size_t) i], kNumShapes - 1);
        if (shape == sDraw)
        {
            const double p = x * (kDrawRes - 1);
            const int k = juce::jlimit (0, kDrawRes - 2, (int) p);
            const float t = (float) (p - k);
            return l.drawn[(size_t) k] * (1.0f - t) + l.drawn[(size_t) k + 1] * t;
        }
        const float h = l.heights[(size_t) i];
        const float hn = l.heights[(size_t) ((i + 1) % steps)];
        switch (shape)
        {
            case sRamp:    return h * frac;
            case sSlanted: return h + (hn - h) * frac;
            case sSine:    return h * (0.5f - 0.5f * std::cos (juce::MathConstants<float>::twoPi * frac));
            case sOnOff:   return h >= 0.5f ? 1.0f : 0.0f;
            case sSpline:
            {
                const float p0 = l.heights[(size_t) ((i - 1 + steps) % steps)], p3 = l.heights[(size_t) ((i + 2) % steps)];
                const float t = frac, t2 = t * t, t3 = t2 * t;
                const float v = 0.5f * (2.0f * h + (-p0 + hn) * t + (2.0f * p0 - 5.0f * h + 4.0f * hn - p3) * t2 + (-p0 + 3.0f * h - 3.0f * hn + p3) * t3);
                return juce::jlimit (0.0f, 1.0f, v);
            }
            case sStairs: case sRandom: default: return h;
        }
    }

    // a new pattern of a shape (message thread); Mixed: a few shapes taking turns
    inline void roll (Lane& l, int shape, int steps, juce::Random& rng)
    {
        steps = juce::jlimit (1, kMaxSteps, steps);
        if (shape >= kNumShapes)
        {
            // two or three shapes in a little repeating figure, heights to suit each
            static const int pool[] = { sRamp, sSlanted, sStairs, sSine, sRandom, sOnOff, sSpline };
            int palette[3] { pool[rng.nextInt (7)], pool[rng.nextInt (7)], pool[rng.nextInt (7)] };
            const int used = rng.nextBool() ? 2 : 3;
            const int period = juce::jmin (steps, rng.nextBool() ? 4 : 8);
            std::vector<int> figure ((size_t) period);
            for (int i = 0; i < period; ++i) figure[(size_t) i] = palette[i == 0 ? 0 : rng.nextInt (used)];
            for (int i = 0; i < kMaxSteps; ++i)
            {
                int s = figure[(size_t) (i % period)];
                if (i >= period && rng.nextFloat() < 0.08f) s = palette[rng.nextInt (used)];
                l.shapes[(size_t) i] = (std::uint8_t) s;
                l.heights[(size_t) i] = s == sOnOff ? (rng.nextFloat() < 0.6f ? 1.0f : 0.0f) : 0.3f + 0.7f * rng.nextFloat();
            }
            return;
        }
        std::fill (l.shapes.begin(), l.shapes.end(), (std::uint8_t) shape);
        auto tile = [&] (int period, std::function<float (int)> make)
        {
            std::vector<float> base ((size_t) period);
            for (int i = 0; i < period; ++i) base[(size_t) i] = make (i);
            for (int i = 0; i < kMaxSteps; ++i)
            {
                float v = base[(size_t) (i % period)];
                if (i >= period && rng.nextFloat() < 0.12f) v = make (i % period);   // (a little variation on the repeats)
                l.heights[(size_t) i] = juce::jlimit (0.0f, 1.0f, v);
            }
        };
        const int period = juce::jmin (steps, rng.nextBool() ? 4 : 8);
        switch (shape)
        {
            case sRamp:    tile (period, [&] (int) { return rng.nextFloat() < 0.15f ? 0.0f : 0.45f + 0.55f * rng.nextFloat(); }); break;
            case sSlanted: { float v = rng.nextFloat(); tile (juce::jmin (steps, 8), [&] (int) { v = juce::jlimit (0.0f, 1.0f, v + (rng.nextFloat() - 0.5f) * 0.7f); return v; }); break; }
            case sStairs:
            {
                const int run = 3 + rng.nextInt (6);
                const bool up = rng.nextBool();
                for (int i = 0; i < kMaxSteps; ++i) { const float s = (float) (i % run) / (float) juce::jmax (1, run - 1); l.heights[(size_t) i] = up ? s : 1.0f - s; }
                break;
            }
            case sSine:    tile (period, [&] (int) { return 0.4f + 0.6f * rng.nextFloat(); }); break;
            case sOnOff:
            {
                const float density = 0.25f + 0.45f * rng.nextFloat();
                tile (juce::jmin (steps, rng.nextBool() ? 8 : 16), [&] (int i) { return (i == 0 || rng.nextFloat() < density) ? 1.0f : 0.0f; });
                break;
            }
            case sSpline:  { float v = 0.5f; for (int i = 0; i < kMaxSteps; ++i) { v = juce::jlimit (0.05f, 0.95f, v * 0.5f + rng.nextFloat() * 0.5f); l.heights[(size_t) i] = v; } break; }
            case sDraw:
            {
                const float a = 0.25f + 0.2f * rng.nextFloat(), f1 = (float) (1 + rng.nextInt (3)), f2 = (float) (2 + rng.nextInt (6));
                const float ph1 = rng.nextFloat() * 6.28f, ph2 = rng.nextFloat() * 6.28f;
                for (int i = 0; i < kDrawRes; ++i)
                {
                    const float x = (float) i / (float) (kDrawRes - 1) * juce::MathConstants<float>::twoPi;
                    l.drawn[(size_t) i] = juce::jlimit (0.0f, 1.0f, 0.5f + a * std::sin (f1 * x + ph1) + 0.18f * std::sin (f2 * x + ph2));
                }
                break;
            }
            case sRandom: default: for (int i = 0; i < kMaxSteps; ++i) l.heights[(size_t) i] = rng.nextFloat(); break;
        }
    }
}

class AutomationLanesModule final : public SynthModule
{
public:
    enum P { pLength = 0, pSmooth, pThrow, pShape1, pStep1 };   // then shape / step for lanes 2 - 4
    static int shapeParam (int lane) { return pShape1 + lane * 2; }
    static int stepParam (int lane)  { return pStep1 + lane * 2; }

    AutomationLanesModule()
    {
        juce::Random rng (12345);
        static const int shapes[lanes::kLanes] = { lanes::sRamp, lanes::sOnOff, lanes::sStairs, lanes::sSine };
        for (int k = 0; k < lanes::kLanes; ++k) { lanes::roll (data[(size_t) k], shapes[k], 8, rng); lastCombo[k] = shapes[k]; }
    }

    bool drivesKnobsAbsolutely() const override { return true; }

    void prepare (double sr) override { SynthModule::prepare (sr); reset(); }
    void reset() override { for (auto& v : out) v = 0.0f; origin = 0.0; lastGate = 0.0f; }

    void blockStart() override
    {
        clock.blockStart (tempoBpm, sampleRate, tempoFromLane() ? nullptr : hostPlayHead);
        lengthBeats = lanes::kLengthBars[juce::jlimit (0, 4, (int) std::lround (param (pLength)))] * 4.0;
        for (int k = 0; k < lanes::kLanes; ++k)
        {
            // (a patch from before 6.7.12: every step takes the lane's one shape)
            if (shapesFromParam[k].exchange (false))
            {
                const int s = juce::jlimit (0, lanes::kNumShapes - 1, (int) std::lround (param (shapeParam (k))));
                std::fill (data[(size_t) k].shapes.begin(), data[(size_t) k].shapes.end(), (std::uint8_t) s);
            }
            steps[k] = stepsFor (k);
        }
        const float ms = juce::jmax (0.2f, param (pSmooth));
        slew = 1.0f - std::exp (-1.0f / (ms * 0.001f * (float) sampleRate));
    }

    void processSample (const StereoFrame* inputs, StereoFrame* outputs) override
    {
        clock.tick();
        // Restart In: the lanes start again here
        const float g = isInputConnected (0) ? inputs[0][0] : 0.0f;
        if (g > 0.5f && lastGate <= 0.5f) origin = clock.beat;
        lastGate = g;
        double x = (clock.beat - origin) / juce::jmax (0.125, lengthBeats);
        x -= std::floor (x);
        shownX.store ((float) x, std::memory_order_relaxed);
        for (int k = 0; k < lanes::kLanes; ++k)
        {
            const float v = lanes::valueAt (data[(size_t) k], steps[k], x);
            out[k] += (v - out[k]) * slew;
            outputs[k] = { out[k], out[k] };
        }
    }

    void uiButtonClicked (const juce::String& id) override { if (id == "throw") throwAll(); }

    //=== the card (message thread) =============================================
    int stepsFor (int k) const
    {
        const double len = lanes::kLengthBars[juce::jlimit (0, 4, (int) std::lround (getParameterBase (pLength)))];
        const double step = lanes::kStepBars[juce::jlimit (0, 6, (int) std::lround (getParameterBase (stepParam (k))))];
        return juce::jlimit (1, lanes::kMaxSteps, (int) std::lround (len / step));
    }
    // the lane's Shape (Mixed when its steps differ)
    int shapeOf (int k) const { return juce::jlimit (0, (int) lanes::kMixed, (int) std::lround (getParameterBase (shapeParam (k)))); }
    int stepShape (int k, int i) const { return juce::jmin ((int) data[(size_t) k].shapes[(size_t) juce::jlimit (0, lanes::kMaxSteps - 1, i)], lanes::kNumShapes - 1); }
    // one step's shape (and its repeats past the steps in Length), then the lane's Shape: one, or Mixed
    void setStepShape (int k, int i, int s)
    {
        auto& l = lane (k);
        const int n = stepsFor (k);
        for (int j = juce::jlimit (0, n - 1, i); j < lanes::kMaxSteps; j += n)
        {
            l.shapes[(size_t) j] = (std::uint8_t) s;
            if (s == lanes::sOnOff) l.heights[(size_t) j] = l.heights[(size_t) j] >= 0.5f ? 1.0f : 0.0f;
        }
        bool same = true;
        for (int j = 1; j < n && same; ++j) same = l.shapes[(size_t) j] == l.shapes[0];
        const int combo = same ? (int) l.shapes[0] : (int) lanes::kMixed;
        lastCombo[k] = combo;
        setParameter ("shape" + juce::String (k + 1), (float) combo);
        ++edits;
    }
    // the lane's Shape picked on the card: every step takes it (message thread, the card's timer)
    void followShapeChoice()
    {
        for (int k = 0; k < lanes::kLanes; ++k)
        {
            const int c = shapeOf (k);
            if (c == lastCombo[k]) continue;
            lastCombo[k] = c;
            if (c < lanes::kNumShapes)
            {
                auto& l = lane (k);
                std::fill (l.shapes.begin(), l.shapes.end(), (std::uint8_t) c);
                if (c == lanes::sOnOff) for (auto& h : l.heights) h = h >= 0.5f ? 1.0f : 0.0f;
                ++edits;
            }
        }
    }
    lanes::Lane& lane (int k) { return data[(size_t) juce::jlimit (0, lanes::kLanes - 1, k)]; }
    void rollLane (int k)
    {
        juce::Random rng (juce::Random::getSystemRandom().nextInt64());
        lanes::roll (lane (k), shapeOf (k), stepsFor (k), rng);
        ++edits;
    }
    void throwAll()
    {
        auto& r = juce::Random::getSystemRandom();
        static const int shapeWeights[lanes::kNumShapes] = { 3, 2, 2, 2, 2, 3, 2, 1 };
        for (int k = 0; k < lanes::kLanes; ++k)
        {
            int total = 0; for (int w : shapeWeights) total += w;
            int pick = r.nextInt (total), s = 0;
            while (pick >= shapeWeights[s]) { pick -= shapeWeights[s]; ++s; }
            if (r.nextFloat() < 0.3f) s = lanes::kMixed;   // (6.7.12: now and then a lane of mixed steps)
            setParameter ("shape" + juce::String (k + 1), (float) s);
            lastCombo[k] = s;
            setParameter ("step" + juce::String (k + 1), (float) (1 + r.nextInt (4)));   // (1/16 .. 1/2 bar)
            rollLane (k);
        }
    }
    // a lane set up from outside (the auto-connect): shape, step, a fresh roll
    void setUpLane (int k, int shapeIdx, int stepIdx)
    {
        setParameter ("shape" + juce::String (k + 1), (float) shapeIdx);
        lastCombo[k] = shapeIdx;
        setParameter ("step" + juce::String (k + 1), (float) stepIdx);
        rollLane (k);
    }

    std::atomic<float> shownX { 0.0f };
    int edits { 0 };   // (the card redraws when this moves)

    juce::String saveCustomState() const override
    {
        juce::String s;
        for (int k = 0; k < lanes::kLanes; ++k)
        {
            juce::StringArray h, d;
            for (float v : data[(size_t) k].heights) h.add (juce::String (juce::roundToInt (v * 1000.0f)));
            for (float v : data[(size_t) k].drawn) d.add (juce::String (juce::roundToInt (v * 1000.0f)));
            juce::String shapes;   // (6.7.12) a digit a step
            for (auto c : data[(size_t) k].shapes) shapes << juce::String::charToString ((juce::juce_wchar) ('0' + juce::jmin ((int) c, 9)));
            s << h.joinIntoString (",") << "|" << d.joinIntoString (",") << "|" << shapes << ";";
        }
        return s;
    }
    void loadCustomState (const juce::String& state) override
    {
        auto lanesText = juce::StringArray::fromTokens (state, ";", "");
        for (int k = 0; k < juce::jmin (lanes::kLanes, lanesText.size()); ++k)
        {
            const auto parts = juce::StringArray::fromTokens (lanesText[k], "|", "");
            if (parts.size() < 2) continue;
            const auto h = juce::StringArray::fromTokens (parts[0], ",", ""), d = juce::StringArray::fromTokens (parts[1], ",", "");
            for (int i = 0; i < juce::jmin (lanes::kMaxSteps, h.size()); ++i) data[(size_t) k].heights[(size_t) i] = juce::jlimit (0.0f, 1.0f, h[i].getIntValue() * 0.001f);
            for (int i = 0; i < juce::jmin (lanes::kDrawRes, d.size()); ++i) data[(size_t) k].drawn[(size_t) i] = juce::jlimit (0.0f, 1.0f, d[i].getIntValue() * 0.001f);
            if (parts.size() >= 3 && parts[2].length() >= lanes::kMaxSteps)
            {
                for (int i = 0; i < lanes::kMaxSteps; ++i)
                    data[(size_t) k].shapes[(size_t) i] = (std::uint8_t) juce::jlimit (0, lanes::kNumShapes - 1, (int) (parts[2][i] - '0'));
                lastCombo[k] = -1;    // (the card's timer takes the lane's Shape as it was saved)
            }
            else
                shapesFromParam[k].store (true);   // (older: the lane's one shape, once the knobs are in)
        }
        ++edits;
    }

    static ModuleDescriptor descriptor()
    {
        ModuleDescriptor d;
        d.typeId = "util.autolanes";
        d.displayName = "Automation Lanes";
        d.searchKeywords = "automation lanes modulation steps sequencer ramp gate random draw macro";
        d.description =
            "Four lanes of automation with four outputs, in time with the bars over Length (up to 8 bars). Each lane has "
            "its own Step (1/32 bar .. 2 bars) and Shape: Ramp, Slanted, Stairs, Sine, Random, On/Off, Spline or Draw. Roll "
            "throws a lane a new pattern, Throw All rolls everything; drag on a lane to draw it. The outputs drive knobs "
            "absolutely (0..1 is the knob's whole range; depth blends with the knob's own setting). Smooth rounds the "
            "steps off. From the sidebar it can come with four random effects already wired to its lanes.";
        d.section = ModuleSection::Utility;
        d.sockets = { modIn ("restartIn", "Restart In"),
                      unipolarOut ("lane1", "Lane 1"), unipolarOut ("lane2", "Lane 2"), unipolarOut ("lane3", "Lane 3"), unipolarOut ("lane4", "Lane 4"), tempoIn() };
        d.params = {
            makeSteppedList ("length", "Length", lanes::kLengthNames, 1, 0),
            makeRotary ("smooth", "Smooth", 0.0f, 50.0f, 4.0f, 0, "ms", false, 0.1f),
            makeButton ("throw", "Throw All", 0, 2) };
        static const int defShapes[lanes::kLanes] = { lanes::sRamp, lanes::sOnOff, lanes::sStairs, lanes::sSine };
        for (int k = 0; k < lanes::kLanes; ++k)
        {
            d.params.push_back (makeCombo ("shape" + juce::String (k + 1), "Lane " + juce::String (k + 1), lanes::kComboNames, defShapes[k], 1 + k / 2, 2).noMod());
            d.params.push_back (makeSteppedList ("step" + juce::String (k + 1), "Step", lanes::kStepNames, 2, 1 + k / 2).noMod());
        }
        return d;
    }

    std::unique_ptr<juce::Component> createExtraContentComponent() override;
    int extraContentHeight() const override { return 214; }
    int preferredModuleWidth() const override { return 400; }

private:
    std::array<lanes::Lane, lanes::kLanes> data;
    float out[lanes::kLanes] {};
    int steps[lanes::kLanes] { 8, 8, 8, 8 };
    int lastCombo[lanes::kLanes] { -1, -1, -1, -1 };              // message thread: the Shape last followed
    std::atomic<bool> shapesFromParam[lanes::kLanes] {};      // a pre-6.7.12 patch: fill from the Shape
    double lengthBeats { 4.0 }, origin { 0.0 };
    float slew { 0.01f }, lastGate { 0.0f };
    BeatClock clock;
};

// the card is the app's own
std::unique_ptr<juce::Component> AutomationLanesModule::createExtraContentComponent() { return nullptr; }

AQUANODE_REGISTER_MODULE (AutomationLanesModule, AutomationLanesModule::descriptor)

#include "LanesAccess.h"

namespace aqm::lanesaccess
{
    static AutomationLanesModule* as (aquanode::SynthModule* m) { return dynamic_cast<AutomationLanesModule*> (m); }

    void followShape (aquanode::SynthModule* m) { if (auto* l = as (m)) l->followShapeChoice(); }
    void roll (aquanode::SynthModule* m, int lane) { if (auto* l = as (m)) l->rollLane (lane); }
    float phase (aquanode::SynthModule* m) { auto* l = as (m); return l != nullptr ? l->shownX.load (std::memory_order_relaxed) : 0.0f; }
    int pattern (aquanode::SynthModule* m, int lane, float* out, int n)
    {
        auto* l = as (m);
        if (l == nullptr || n <= 0) return 0;
        lane = juce::jlimit (0, lanes::kLanes - 1, lane);
        const int steps = l->stepsFor (lane);
        for (int i = 0; i < n; ++i)
            out[i] = lanes::valueAt (l->lane (lane), steps, juce::jmin (0.99999, (double) i / (double) n));
        return n;
    }
    int steps (aquanode::SynthModule* m, int lane) { auto* l = as (m); return l != nullptr ? l->stepsFor (juce::jlimit (0, 3, lane)) : 0; }
}
