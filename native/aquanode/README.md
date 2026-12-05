# Aquanode Modular (the part this app uses)

These are files from Aquanode Modular's `Source/` folder, unchanged and at their original paths, so
its own includes work as they are. They are exactly what the engine compiles:

- `Modules/`: the effect modules the Effects tab offers, with what they share (`Core/`, `Shared/`).
- `Plugins/`: the nine plugins (Bandpass Modulator, Phorest, TapElectric, Vocode, AutoMorphEQ,
  83ChorusVerb, AlphaBetaFX, Granulate FX, Resonate), plus Rubber Band from `AudioStretcher/`, which some
  modules use.
- `Engine/Tuning.*` and `Platform/AndroidDocuments.*`, which some of them need.

Aquanode Modular is licensed under the GNU AGPL v3 (`LICENSE`). Rubber Band keeps its own licence
and notes (`Plugins/AudioStretcher/Code/Rubberband/COPYING`, `README.md`, and `../LICENSE.txt`,
`../CREDITS.txt`).

When Aquanode Modular changes, copy the changed files over again from its `Source/`.
