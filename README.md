# Aquanode Music

Aquanode Music is a local music player for Android with global resampling / varispeed, Loop Interval, Scratch and Granulator settings as well as five effect slots running in series with tons of effects from my [Aquanode Modular](third_party/README.md) synthesizer.

Aquanode Music never connects to any online service, it is strictly local. It also does never change any of your files, the effects are always applied live in the audio output only. It can record sound up to three minutes, including all the effect changes you make live while the recorder is on. The recorder is available as an effect you can insert in slot 5 only of the effect slots, as it naturally has to come after all the effects are applied. Some effects may be heavy on your phone's CPU.

Tapping the logo switches between dark and *ink* mode. The little colour knob beside it turns the whole look round the colour circle (blues, violets, purples, pinks, reds, browns, yellows, greens, cyans), tap it twice for the app's default blue.

<div style="display: flex; gap: 10px;">
  <img src="img/Effects.jpg" alt="The Effects Page" width="300">
  <img src="img/Chooser.jpg" alt="Choosable Effects" width="300">
</div>

## The basic controls

Aquanode Music scans your Android device for every .mp3, .flac and .wav in the public folders, from Android's local media index. Hidden folders and `Android/` are skipped. A folder dropdown chooses which folders are shown. When sorted by name, sliding a finger along the alphabet on the right jumps through the list, and the round arrow below it sweeps back to the top (it fades away near the top). The playing song shows four bars: what you hear, in four bands from the lows to the highs. Tap them to hide them (and the app stops measuring); tap the empty spot to bring them back. You can sort your songs by name (the default), by date (the file's own date, newest first), or by most played (every start counts, as does every time a repeating song begins again).

A play pill in the bottom of the app shows a song's cover, name and play mode (repeat this song / next / random) and shows the usual previous, play/pause and next buttons. Drag the playhead anywhere and the song goes there when you let go.

**Auto Turn Off** (top right, on by default): Android may pause the music when something else wants to play (a video, another app, a call). Switched off, Aquanode Music doesn't take audio focus at all, so nothing can turn it off but you: it plays on alongside the other sound. Switching it back on while the music plays pauses Aquanode Music, and whatever else is playing goes on. Hold a finger on it for 2 seconds for a reminder of what it does. Unplugging headphones (a headphone jack or USB-C) pauses it in either mode.

The app keeps playing with the screen off. The lock screen and on Samsung Phones the Now Bar get their controls through a Media3 media session.

## The effects

The effects tab of Aquanode Music shows, from top to bottom, in the order the sound passes, the following settings:

- **Resample**: the song is read faster or slower, resampling always changes pitch and tempo together, i.e. the sample rate changes. It can change either *Freely* (0.5x–2x) or by *Semitones* (±12).
- **Loop Interval**: Set where any song starts and ends to play as percentage of any song. Inside the interval, the song goes round gaplessly. Outside it, it plays on as usual until it hits a loop point again, and then follows this cycle in the next (play of your) song. The seek bar shows the outside parts in green.
- **Scratch**: A FFT / phase vocoder stretching algorithm. With it on, touching the playhead makes the song glide after the finger, a moment behind it and faster the further it has to go. The song is heard at its own pitch (with the Resample's changes on top) at any speed, backwards too, through a phase vocoder. Where it has caught up, it holds still as a spectral freeze. Let go and the scrub ends at once. It has two modes, *Coarse*, where the dragging range is the whole song, with an Inertia knob (off by default) that gives the glide a top speed, from 32x down to 0.05x, for slow, smooth movements, and *Fine*, where the bar is 0.1 to 10 seconds (the Bar Span knob) from where the finger lands. In both, Smooth (0 to 2 s) blends a stretch of the song that long around the playhead into what is heard, so a held freeze is the sound of that stretch instead of one 85 ms snapshot. It and the Granulator are never on together, since both move the playhead in completely different manners.
- **Granulator**: More short grains of the song form around the playhead. Your options are Grain Size, Density, Spray, Scan (0 % freezes the song), Pitch, Pitch Spread, Stereo, Reverse and Mix.
- **Five slots** of various effects, all are from the modules of my [Aquanode Modular synthesizer repository](https://github.com/aquanodemusic/aquanode-modular). Each slot can be bypassed (the power symbol), unloaded (the x beside it), moved around, can be switched to a parallel mode instead of in series, and can of course be unloaded again. Knob pages are built from each module's own descriptor, and there is a Tempo setting for synced effects. Spectral modules get a drawable curve, the graphic EQs their draggable dots, Trance Gate its steps (as many as its Rate fits in a bar, dotted ones over three bars; in Connect mode, steps slid across become one long gate), Pitch Lock Filter its keys, Beat Stretcher its Time and Volume curves and Spline Folder its fold, the Spectral Pitch Quantizer and the Sine Filterbank Retuner get their 12 x 12 note (pitch class) matrices. The slots can also hold:
  - Twelve effects from my Aquanode Modular plugin from another repository, including Bandpass Modulator, Phorest, TapElectric, Vocode, AutoMorphEQ, 83ChorusVerb, AlphaBetaFX, Granulate FX, Resonate, FlowEQ, Spectral Stereoize and SpectralCompress.
  - The Vocoder, vocoding the song with itself.
  - Reroute Send / Return: a feedback loop across slots. Be careful, this can get very loud.
  - Automation Lanes (slot 1 only): each lane drives a knob of slots 2–5. "Fill slots 2 to 5 with random effects" uses Aquanode Modular's own pool.
  - Record (slot 5 only): records whatever sound arrives for up to 3 minutes. Each take becomes a new file (Music/AquanodeMusic/output1.flac, output2.flac, ...), written pending and published through the apps internal "media store", so nothing is ever overwritten.
  - Viewers: Waveform, Periodogram, plain or reassigned (sharp spikes), drawn as lines or smooth and Spectrogram, reassigned or plain, with Low / High frequency, a resolution from Fast to Finest, and Speed.
  - Both the Periodogram and the Spectrogram have a *Piano* view: the 88 keys along the bottom and only the tones heard above them, each where its pitch lies (between two keys when it is between them), as a line as tall as it is loud (Periodogram) or a rising trace as bright as it is loud (Spectrogram); the keys that sound light up. Every spectral peak whose neighbouring bins agree on its reassigned frequency is one tone; noise is left out. The lowest octaves are measured with the longest windows (A0 and A#0 lie 1.6 Hz apart), each octave up with a shorter one. A range slider sets the keys shown, from anywhere to anywhere, and Smoothing (also in the plain Periodogram) gives the spikes some inertia instead of following every frame. The piano Spectrogram's *Notes ahead* reads the whole song once more in the background and draws it the other way round: what is still to come falls down onto the keys and reaches them as it sounds (Ahead: how many seconds are shown above them). Meanwhile the effects, Loop Interval, Scratch and Granulator are paused and the Resample is held, so what is drawn is exactly what is heard; turned off, everything is as it was. The Spectrograms move by the clock (Speed x 60 rows a second), not by the screen's frame rate.
- Aquanode Modular's SafetyLimiter sits at the very end and does nothing below 0.95, and is set smoothly so you won't notice it under normal conditions. The recorder has its own limiter build in.

**Should something go wrong in the app**: After a crash, the next start shows what happened. Android's own crash log, the app's last steps, and problems it caught and survived can be copied from there. A recording cut short can be saved from that same report.

# Effects

Next to the Resample, Loop Interval, Scratch and Granulator, there are these effects to choose from (some, like the Center Comb, can get very loud so they need careful tweaking):

| Effect | Group | What it does |
| :--- | :--- | :--- |
| Pitch Shifter | Pitch | Grain-based pitch shift, ±2 octaves |
| Live Pitch & Formant | Pitch | Pitch and formants moved separately |
| SR Reduce | Lo-fi & Drive | Sample-rate reduction, aliasing shimmer |
| Bitcrush | Lo-fi & Drive | Bit-depth reduction, 12-bit to 1-bit |
| Nyquist Folder | Lo-fi & Drive | Folds the highs back below a lower Nyquist |
| Tape Wobble | Lo-fi & Drive | Wow and flutter of a worn tape |
| Drive | Lo-fi & Drive | Tube, tape, fuzz or crush distortion |
| Waveshaper | Lo-fi & Drive | Tanh, sine fold, hard clip or rectify |
| Clip Drive | Lo-fi & Drive | Hard clipper that keeps the detail |
| Clip Preserve | Lo-fi & Drive | Folds or wraps peaks back instead of clipping |
| Noise Exciter | Lo-fi & Drive | Band-passed noise following the sound |
| Spline Folder | Lo-fi & Drive | Wavefolder whose fold you draw |
| Lowpass | Filters & EQ | Clean 12/24 dB lowpass |
| Highpass | Filters & EQ | Clean 12/24 dB highpass |
| Bandpass | Filters & EQ | One band through, narrow to wide |
| Notch | Filters & EQ | Cuts out a narrow band |
| Bell | Filters & EQ | One peaking EQ band |
| Graphic 7 EQ | Filters & EQ | Graphic EQ with 7 filters to drag |
| 3-Bell EQ | Filters & EQ | Graphic EQ with 3 bells to drag |
| Ladder Filter | Filters & EQ | 4-pole ladder with drive and resonance |
| Warm Ladder | Filters & EQ | Saturating 24 dB polysynth-style lowpass |
| Multimode Drive Filter | Filters & EQ | AquaFilter's driven ladder and SVF |
| SVF Filter | Filters & EQ | Glides from lowpass via bandpass to highpass |
| Dual Filter | Filters & EQ | Screaming resonant highpass into lowpass |
| Formant Filter | Filters & EQ | Vowel filter morphing A E I O U |
| Comb Filter | Filters & EQ | Delay-line comb that rings at a pitch |
| Center Comb | Filters & EQ | Peaks spread around a centre frequency |
| Pan Filter | Filters & EQ | Pans a filtered part away from the rest |
| Shelf EQ | Filters & EQ | Three-band tone shaper |
| Tube Program EQ | Filters & EQ | Passive tube EQ with its low-end trick |
| Tilt EQ | Filters & EQ | Tilts the spectrum brighter or darker |
| Ripple EQ | Filters & EQ | Wave-shaped EQ ripples |
| FM Filter | Filters & EQ | An FM spectrum as the filter curve |
| Equal Loudness | Filters & EQ | Fletcher-Munson loudness compensation |
| Resonance Suppressor | Filters & EQ | Finds and cuts ringing resonances |
| Filter Table EQ | Filters & EQ | Position glides through eight EQ curves |
| Pitch Lock Filter | Filters & EQ | Dampens every note outside the chosen keys |
| FlowEQ | Filters & EQ | Animate three EQ bells with nine drawable loops |
| Comb Filter Stereo | Filters & EQ | Up to 16 tuned stereo combs with chords and freeze |
| Chorus | Modulation | Classic stereo chorus |
| AquaChorus | Modulation | Liquid chorus / flanger |
| Ensemble | Modulation | Vintage polysynth chorus and ensemble |
| Flanger | Modulation | Jet-plane sweep |
| Phaser | Modulation | 2–12 stage phaser |
| Stereo Phaser | Modulation | Phaser with left and right drifting apart |
| Circulator | Modulation | Phase dispersion, metallic chirps |
| Rotary | Modulation | Rotating speaker cabinet |
| Wah | Modulation | Wah pedal, manual or auto |
| Free Delay | Delays | Any delay time, from one sample to 10 s |
| Delay | Delays | Tempo-synced stereo delay with 256 timings per channel |
| Echo | Delays | Tape-style echo, stereo or ping-pong |
| Stereo Delay | Delays | Free or synced stereo times, cross feedback |
| Dub Echo | Delays | Two-head dub tape echo |
| Tape Echo | Delays | Three-head tape echo with spring reverb |
| Multiband Delay | Delays | Lows, mids and highs echo separately |
| ADSR Delay | Delays | Delay with a shaped envelope per repeat |
| Reverb | Reverbs | Classic reverb with pre-delay |
| AquaReverb | Reverbs | Lush FDN reverb with freeze |
| Smooth Hall | Reverbs | Smooth hall without metallic ringing |
| Bloom Reverb | Reverbs | Reverb that swells open |
| Shimmer Reverb | Reverbs | Reverb whose tail climbs in pitch |
| Spring Reverb | Reverbs | Modelled spring tank |
| Spring Tank | Reverbs | Four-spring tank |
| Compressor | Dynamics & Stereo | Clean stereo compressor |
| Limiter | Dynamics & Stereo | Fast peak limiter |
| FET Compressor | Dynamics & Stereo | Fast, punchy FET compression |
| Opto Compressor | Dynamics & Stereo | Smooth optical levelling |
| 3-Band Compressor | Dynamics & Stereo | Upward and downward in three bands |
| Stereo Width | Dynamics & Stereo | Mid/side width, Haas, bass mono |
| PrecisionUtility | Dynamics & Stereo | Control channel levels, pan and polarity |
| Quadrature Stereo | Dynamics & Stereo | Wide stereo that sums to mono cleanly |
| Spectral Filter | Spectral | Draw the spectrum's gain freehand |
| Spectral Gate | Spectral | Gates each frequency against a drawn line |
| Spectral Enhance | Spectral | Lifts or caps each frequency to a curve |
| Spectral Delay | Spectral | Each frequency delayed on its own |
| Spectral Freeze | Spectral | Freezes or stretches the spectrum |
| Spectral Pitch Quantizer | Spectral | Moves every partial to notes of a 12 × 12 matrix |
| Sine Filterbank Retuner | Spectral | Resynthesises the sound retuned to a scale |
| Spectral Stereoize | Spectral | Draw stereo width by frequency from mono to twice the width |
| SpectralCompress | Spectral | Draw the target level for each frequency |
| Granulation | Texture & Glitch | Live grain cloud |
| Modal Body | Texture & Glitch | Plays the sound into a resonating object |
| Reverser | Texture & Glitch | Plays windows backwards |
| Stutter | Texture & Glitch | Repeats a caught slice |
| Tape Stop | Texture & Glitch | Tape slowing to a halt |
| Beat Repeat | Texture & Glitch | Random stutters on the beat |
| Beat Stretcher | Texture & Glitch | Half speed, tape stop, stutter over a bar |
| Trance Gate | Texture & Glitch | Step gate in tempo, up to 32 steps |
| Vocoder | Texture & Glitch | The song vocoding itself |
| Bandpass Modulator | Plugins | A band stepping in time, with drive and echo |
| Phorest | Plugins | Deep phaser, up to 48 stages |
| TapElectric | Plugins | Tape deck hum, noise, drift and saturation |
| Vocode | Plugins | Filter-bank vocoder, up to 256 bands |
| AutoMorphEQ | Plugins | Seven morphing bell filters |
| 83ChorusVerb | Plugins | Chorus, delay, phaser and reverb rack |
| AlphaBetaFX | Plugins | AlphaBeta's drive, filter and chorus |
| Granulate FX | Plugins | Live grains scattered back |
| Resonate | Plugins | Seven-voice tuned resonator |
| Reroute Send | Routing | Sends the sound back to a Return |
| Reroute Return | Routing | Feedback loop across slots |
| Automation Lanes | Utilities | Four lanes moving knobs in slots 2–5 (slot 1 only) |
| Record | Utilities | Records up to 3 min to FLAC (slot 5 only) |
| Waveform Viewer | Viewers | Oscilloscope |
| Periodogram | Viewers | Spectrum, plain or reassigned |
| Spectrogram | Viewers | Rolling spectrum over time |

## Layout of this repository

| Folder | What |
| :--- | :--- |
| `native/src/` | The C++ engine. `Engine.*` has the decoder thread, the optional QuickMp3 reader, FIFO, windowed-sinc varispeed, Scratch, the chain and the viewers. `Scrub.*` is the phase vocoder behind Scratch, `Granular.*` the Granulator, `Catalog.cpp` the module catalogue (which modules, which controls are hidden), `AppModules.*` Reroute and Record, `plugins/` the nine plugins, and `android/` the AAudio output and JNI. |
| `native/aquanode/` | The part of [Aquanode Modular](native/aquanode/README.md)'s sources used by the player. |
| `android/` | The Kotlin / Jetpack Compose app and its Media3 session service. |
| `scripts/` | Fetching JUCE and building the native library. |
| `third_party/` | JUCE (not in this repository). |

## Building

You need CMake ≥ 3.22, Ninja, the Android SDK (platform 36) with NDK r28 (28.2.13676358), and JDK 17+.

```sh
# 1. JUCE 9.0.6 into third_party/
scripts/fetch-deps.sh

# 2. the engine for Android (ANDROID_NDK, or ANDROID_HOME with the NDK in it)
scripts/build-native-android.sh

# 3. the app
cd android
cp keystore.properties.example keystore.properties # optional: fill in to sign releases
./gradlew :app:assembleRelease                     # or :app:assembleDebug
```

Without `keystore.properties`, debug builds use Android's debug key and release builds come out unsigned. 
`android/local.properties` (`sdk.dir=...`) is written by Android Studio, or by hand.

## Licence

GNU AGPL v3 (see `LICENSE`), as Aquanode Modular, whose modules, Rubber Band and JUCE are too.
