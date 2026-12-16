# Aquanode Modular (the part this app uses)

These are files from Aquanode Modular's `Source/` folder, at their original paths, so
its own includes work as they are. They are exactly what the engine compiles:

- `Modules/`: the effect modules the Effects tab offers, with what they share (`Core/`, `Shared/`).
- `Plugins/`: the twelve plugins (Bandpass Modulator, Phorest, TapElectric, Vocode, AutoMorphEQ,
  83ChorusVerb, AlphaBetaFX, Granulate FX, Resonate, FlowEQ, SpectralCompress and SpectralStereoize), plus Rubber Band from `AudioStretcher/`, which some
  modules use.
- `Engine/Tuning.*` and `Platform/AndroidDocuments.*`, which some of them need.

The Music version of PrecisionUtility omits the delay line. SpectralCompress aligns its dry signal and its reported latency to the output of the FFT. The Spectral Stereoize adapter in `native/src/plugins/` reports the same timing convention.

Aquanode Modular is licensed under the GNU AGPL v3 (`LICENSE`). Rubber Band keeps its own licence
and notes (`Plugins/AudioStretcher/Code/Rubberband/COPYING`, `README.md`, and `../LICENSE.txt`,
`../CREDITS.txt`).

`native/src/AppStubs.cpp` stands in for the synthesizer's built-in wavetables, which Filter Table EQ's Load menu would read; the app offers its seven own tables.

One file differs from Aquanode Modular, for now: `Modules/Effects/Dynamics/TranceGateModule.cpp` has connected steps (`tie0`..`tie31`, hidden): a step connected to the next, both on, keeps the gate open through to it. (Graphic 7 EQ's smooth dragging is done by the app's engine, `native/src/Engine.cpp`; its file is unchanged.)

When Aquanode Modular changes, copy the changed files over again from its `Source/`.
