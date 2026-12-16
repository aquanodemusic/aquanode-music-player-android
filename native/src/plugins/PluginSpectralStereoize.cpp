// Aquanode Music - SpectralStereoize from Aquanode Modular 7.5.99.
// mid / side width per FFT bin. In Aquanode Modular its width curve is drawn on its own panel; here the app's curve
// editor draws it: 64 hidden knobs c0 .. c63 along a log frequency axis from 20 Hz to Nyquist (as the plugin's panel),
// 0.5 = unchanged (width 1), 1 = twice as wide, 0 = mono. Each bin's width is the curve there (setWidthCurveRange,
// the plugin's own call for a drawn stroke). The curve is the state; the plugin's FFT stays at its 2048.
#include "AqmPluginPrelude.h"

#define JucePlugin_Name "SpectralStereoize"
#define JucePlugin_IsSynth 0
#define JucePlugin_WantsMidiInput 0
#define JucePlugin_ProducesMidiOutput 0
#define JucePlugin_IsMidiEffect 0

namespace aqp_spectralstereoize
{
    #include "Plugins/SpectralStereoize/Code/PluginProcessor.cpp"
    #include "Plugins/SpectralStereoize/Code/PluginEditor.cpp"

    class CurveStereoize final : public SpectralStereoizeAudioProcessor
    {
    public:
        static constexpr int kPoints = 64;

        CurveStereoize()
        {
            for (int i = 0; i < kPoints; ++i)
            {
                auto* p = new juce::AudioParameterFloat (juce::ParameterID { "c" + juce::String (i), 1 }, "C" + juce::String (i),
                                                         juce::NormalisableRange<float> (0.0f, 1.0f), 0.5f);
                addParameter (p);
                points[(size_t) i] = p;
            }
            applied.fill (-1.0f);
        }

        void prepareToPlay (double sr, int block) override
        {
            SpectralStereoizeAudioProcessor::prepareToPlay (sr, block);
            // The first output is read on the sample that completes the FFT frame.
            setLatencySamples (fftSize - 1);
            applied.fill (-1.0f);
        }

        void processBlock (juce::AudioBuffer<float>& buffer, juce::MidiBuffer& midi) override
        {
            applyCurve();
            SpectralStereoizeAudioProcessor::processBlock (buffer, midi);
        }

        juce::AudioProcessorEditor* createEditor() override { return nullptr; }
        bool hasEditor() const override { return false; }

        void getStateInformation (juce::MemoryBlock& out) override
        {
            juce::ValueTree t ("AquanodeMusicStereoize");
            for (int i = 0; i < kPoints; ++i)
                t.setProperty ("c" + juce::String (i), points[(size_t) i]->get(), nullptr);
            juce::MemoryOutputStream s (out, false);
            t.writeToStream (s);
        }
        void setStateInformation (const void* data, int size) override
        {
            const auto t = juce::ValueTree::readFromData (data, (size_t) size);
            if (t.hasType ("AquanodeMusicStereoize"))
                for (int i = 0; i < kPoints; ++i)
                    *points[(size_t) i] = (float) t.getProperty ("c" + juce::String (i), 0.5f);
        }

    private:
        // the curve into the plugin's bins, where it moved
        void applyCurve()
        {
            bool moved = false;
            for (int i = 0; i < kPoints; ++i)
                moved = moved || points[(size_t) i]->get() != applied[(size_t) i];
            if (! moved)
                return;
            for (int i = 0; i < kPoints; ++i)
                applied[(size_t) i] = points[(size_t) i]->get();
            const double nyquist = currentSampleRate * 0.5;
            for (int b = 0; b < numBins; ++b)
            {
                const double freq = juce::jmax (20.0, (double) b * currentSampleRate / (double) fftSize);
                const float x = (float) juce::jlimit (0.0, 1.0, std::log (freq / 20.0) / std::log (nyquist / 20.0)) * (float) (kPoints - 1);
                const int i0 = juce::jlimit (0, kPoints - 1, (int) x);
                const int i1 = juce::jmin (kPoints - 1, i0 + 1);
                const float frac = x - (float) i0;
                const float c = applied[(size_t) i0] * (1.0f - frac) + applied[(size_t) i1] * frac;
                const float width = 2.0f * c;
                setWidthCurveRange (b, b, width, width);
            }
        }

        std::array<juce::AudioParameterFloat*, kPoints> points {};
        std::array<float, kPoints> applied {};
    };

    juce::AudioProcessor* createCurvePluginFilter() { return new CurveStereoize(); }
}

#include "../PluginModule.h"

namespace aqp_spectralstereoize_curve { inline juce::AudioProcessor* createPluginFilter() { return aqp_spectralstereoize::createCurvePluginFilter(); } }

AQM_REGISTER_PLUGIN (aqm_spectralstereoize, "plugin.spectralstereoize", "Spectral Stereoize",
                     "Mid / side width per frequency: draw how wide each frequency should be, from mono (bottom) to twice "
                     "as wide (top); the middle line leaves the sound as it is.", aqp_spectralstereoize_curve)
