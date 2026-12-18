cmake_minimum_required (VERSION 3.22)
project (AquanodeMusicNative LANGUAGES C CXX)

set (CMAKE_CXX_STANDARD 20)
set (CMAKE_CXX_STANDARD_REQUIRED ON)
set (CMAKE_POSITION_INDEPENDENT_CODE ON)
if (NOT CMAKE_BUILD_TYPE)
    set (CMAKE_BUILD_TYPE Release)
endif()

# JUCE 9.0.6 and the Aquanode Modular sources
set (JUCE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../third_party/JUCE" CACHE PATH "JUCE root")
set (AQ_SRC   "${CMAKE_CURRENT_SOURCE_DIR}/aquanode/Source" CACHE PATH "Aquanode Modular's sources (the part this app uses)")
set (JM "${JUCE_DIR}/modules")

set (JUCE_DEFS
    JUCE_GLOBAL_MODULE_SETTINGS_INCLUDED=1
    JUCE_STANDALONE_APPLICATION=0
    JUCE_DISPLAY_SPLASH_SCREEN=0
    JUCE_USE_DARK_SPLASH_SCREEN=1
    JUCE_STRICT_REFCOUNTEDPOINTER=1
    JUCE_USE_MP3AUDIOFORMAT=1
    JUCE_USE_FLAC=1
    JUCE_USE_OGGVORBIS=0
    JUCE_USE_OPUS=0
    AQUANODE_USE_MTS_ESP=0
    JUCE_USE_WINDOWS_MEDIA_FORMAT=0
    JUCE_USE_CURL=0
    JUCE_WEB_BROWSER=0
    JUCE_MODAL_LOOPS_PERMITTED=0
    JUCE_PLUGINHOST_VST3=0
    JUCE_MODULE_AVAILABLE_juce_core=1
    JUCE_MODULE_AVAILABLE_juce_events=1
    JUCE_MODULE_AVAILABLE_juce_data_structures=1
    JUCE_MODULE_AVAILABLE_juce_graphics=1
    JUCE_MODULE_AVAILABLE_juce_gui_basics=1
    JUCE_MODULE_AVAILABLE_juce_audio_basics=1
    JUCE_MODULE_AVAILABLE_juce_audio_formats=1
    JUCE_MODULE_AVAILABLE_juce_dsp=1
    JUCE_MODULE_AVAILABLE_juce_gui_extra=1
    JUCE_MODULE_AVAILABLE_juce_audio_processors=1
    JUCE_MODULE_AVAILABLE_juce_audio_processors_headless=1
    JUCE_PLUGINHOST_AU=0
    JUCE_PLUGINHOST_LADSPA=0
    JUCE_PLUGINHOST_LV2=0
    JUCE_PLUGINHOST_ARA=0
    JUCE_PLUGINHOST_VST=0
    NDEBUG=1
)

set (JUCE_SOURCES
    ${JM}/juce_core/juce_core.cpp
    ${JM}/juce_core/juce_core_CompilationTime.cpp
    ${JM}/juce_core/juce_core_zlib.c
    ${JM}/juce_events/juce_events.cpp
    ${JM}/juce_data_structures/juce_data_structures.cpp
    ${JM}/juce_graphics/juce_graphics.cpp
    ${JM}/juce_graphics/juce_graphics_Harfbuzz.cpp
    ${JM}/juce_graphics/juce_graphics_Sheenbidi.c
    ${JM}/juce_graphics/juce_graphics_libjpg_1.c
    ${JM}/juce_graphics/juce_graphics_libjpg_2.c
    ${JM}/juce_graphics/juce_graphics_libjpg_3.c
    ${JM}/juce_graphics/juce_graphics_libpng.c
    ${JM}/juce_graphics/juce_graphics_libwebp_dec.c
    ${JM}/juce_graphics/juce_graphics_libwebp_dsp_dec.c
    ${JM}/juce_graphics/juce_graphics_libwebp_dsp_enc.c
    ${JM}/juce_graphics/juce_graphics_libwebp_enc.c
    ${JM}/juce_graphics/juce_graphics_libwebp_sharpyuv.c
    ${JM}/juce_graphics/juce_graphics_libwebp_utils.c
    ${JM}/juce_graphics/juce_graphics_lunasvg.c
    ${JM}/juce_gui_basics/juce_gui_basics.cpp
    ${JM}/juce_gui_basics/juce_gui_basics_2.cpp
    ${JM}/juce_gui_basics/juce_gui_basics_3.cpp
    ${JM}/juce_gui_basics/juce_gui_basics_4.cpp
    ${JM}/juce_gui_basics/juce_gui_basics_5.cpp
    ${JM}/juce_audio_basics/juce_audio_basics.cpp
    ${JM}/juce_audio_formats/juce_audio_formats.cpp
    ${JM}/juce_audio_formats/juce_audio_formats_flac_1.c
    ${JM}/juce_audio_formats/juce_audio_formats_flac_2.c
    ${JM}/juce_dsp/juce_dsp.cpp
    ${JM}/juce_gui_extra/juce_gui_extra.cpp
    ${JM}/juce_audio_processors_headless/juce_audio_processors_headless.cpp
    ${JM}/juce_audio_processors/juce_audio_processors.cpp
)
if (CMAKE_SYSTEM_PROCESSOR MATCHES "x86_64|AMD64")
    list (APPEND JUCE_SOURCES
        ${JM}/juce_graphics/juce_graphics_libwebp_dsp_dec_avx2.c
        ${JM}/juce_graphics/juce_graphics_libwebp_dsp_dec_sse41.c
        ${JM}/juce_graphics/juce_graphics_libwebp_dsp_enc_avx2.c
        ${JM}/juce_graphics/juce_graphics_libwebp_dsp_enc_sse41.c)
endif()

set (M "${AQ_SRC}/Modules")
set (AQ_SOURCES
    ${M}/Core/ModuleCore.cpp
    ${AQ_SRC}/Engine/Tuning.cpp
    ${AQ_SRC}/Platform/AndroidDocuments.cpp
    # delays
    ${M}/Effects/Delays/ADelaySRModule.cpp
    ${M}/Effects/Delays/BeatRepeatModule.cpp
    ${M}/Effects/Delays/CrossDelayModule.cpp
    ${M}/Effects/Delays/DelayModule.cpp
    ${M}/Effects/Delays/DubEchoModule.cpp
    ${M}/Effects/Delays/EchoModule.cpp
    ${M}/Effects/Delays/FreeDelayModule.cpp
    ${M}/Effects/Delays/MultibandDelayModule.cpp
    ${M}/Effects/Delays/TapeEchoModule.cpp
    ${M}/Effects/Delays/DuskTapeEcho/TapeEchoDSP.cpp
    # distortion
    ${M}/Effects/Distortion/BitcrushModule.cpp
    ${M}/Effects/Distortion/ClipPreserveModule.cpp
    ${M}/Effects/Distortion/SplineFolderModule.cpp
    ${M}/Effects/Distortion/DriveModule.cpp
    ${M}/Effects/Distortion/NyquistFolderModule.cpp
    ${M}/Effects/Distortion/SRReduceModule.cpp
    ${M}/Effects/Distortion/WaveshaperModule.cpp
    # dynamics
    ${M}/Effects/Dynamics/ClipFoldModule.cpp
    ${M}/Effects/Dynamics/CompressorModule.cpp
    ${M}/Effects/Dynamics/FetCompModule.cpp
    ${M}/Effects/Dynamics/LimiterModule.cpp
    ${M}/Effects/Dynamics/OptoCompModule.cpp
    ${M}/Effects/Dynamics/ThreeBandCompModule.cpp
    ${M}/Effects/Dynamics/TranceGateModule.cpp
    ${M}/Effects/Exciters/NoiseExciterModule.cpp
    # glitch / grains
    ${M}/Effects/Glitch/BeatStretcherModule.cpp
    ${M}/Effects/Glitch/ReverserModule.cpp
    ${M}/Effects/Glitch/StutterModule.cpp
    ${M}/Effects/Glitch/TapeStopModule.cpp
    ${M}/Effects/Grains/GranulationModule.cpp
    # modulation
    ${M}/Effects/Modulation/ChorusModule.cpp
    ${M}/Effects/Modulation/CirculatorModule.cpp
    ${M}/Effects/Modulation/EnsembleModule.cpp
    ${M}/Effects/Modulation/FlangerModule.cpp
    ${M}/Effects/Modulation/LiquidChorModule.cpp
    ${M}/Effects/Modulation/PhaserModule.cpp
    ${M}/Effects/Modulation/RotaryModule.cpp
    ${M}/Effects/Modulation/StereoPhaserModule.cpp
    ${M}/Effects/Modulation/TapeWobbleModule.cpp
    ${M}/Effects/Modulation/WahModule.cpp
    # pitch
    ${M}/Effects/Pitch/LivePitchFormantModule.cpp
    ${M}/Effects/Pitch/PitchShifterModule.cpp
    ${AQ_SRC}/Plugins/AudioStretcher/Code/Rubberband/single/RubberBandSingle.cpp
    # resonators / reverbs
    ${M}/Effects/Resonators/ModalBodyModule.cpp
    ${M}/Effects/Resonators/VocoderModule.cpp
    ${M}/Effects/Reverbs/AquatonReverbModule.cpp
    ${M}/Effects/Reverbs/BloomReverbModule.cpp
    ${M}/Effects/Reverbs/ReverbModule.cpp
    ${M}/Effects/Reverbs/ShimmerReverbModule.cpp
    ${M}/Effects/Reverbs/SmoothHallModule.cpp
    ${M}/Effects/Reverbs/SpringTankModule.cpp
    ${M}/Effects/Reverbs/SpringerModule.cpp
    # spectral
    ${M}/Effects/Spectral/SpectralCore.cpp
    ${M}/Effects/Spectral/SineRetunerModule.cpp
    ${M}/Effects/Spectral/SpecDelayModule.cpp
    ${M}/Effects/Spectral/SpecEnhanceModule.cpp
    ${M}/Effects/Spectral/SpecFilterModule.cpp
    ${M}/Effects/Spectral/SpecFreezeModule.cpp
    ${M}/Effects/Spectral/SpecGateModule.cpp
    ${M}/Effects/Spectral/SpectralPitchQuantizerModule.cpp
    # stereo
    ${M}/Effects/StereoAndBands/QuadratureModule.cpp
    ${M}/Effects/StereoAndBands/StereoWidthModule.cpp
    ${M}/Effects/StereoAndBands/PrecisionUtilityModule.cpp
    # filters
    ${M}/Filters/CombsAndPitch/CenterCombModule.cpp
    ${M}/Filters/CombsAndPitch/CombFilterModule.cpp
    ${M}/Filters/CombsAndPitch/CombFilterStereoModule.cpp
    ${M}/Filters/CombsAndPitch/PitchEQModule.cpp
    ${M}/Filters/EQ/BellEQModule.cpp
    ${M}/Filters/EQ/EqualLoudnessModule.cpp
    ${M}/Filters/EQ/FilterTableModule.cpp
    ${M}/Filters/EQ/Graphic7EQModule.cpp
    ${M}/Filters/EQ/ProgramEQModule.cpp
    ${M}/Filters/EQ/ResonanceSuppressorModule.cpp
    ${M}/Filters/EQ/ShapeEQModules.cpp
    ${M}/Filters/EQ/ShelfEQModule.cpp
    ${M}/Filters/Filters/AquaFilterModule.cpp
    ${M}/Filters/Filters/BandpassModule.cpp
    ${M}/Filters/Filters/DualFilterModule.cpp
    ${M}/Filters/Filters/FormantFilterModule.cpp
    ${M}/Filters/Filters/LadderFilterModule.cpp
    ${M}/Filters/Filters/PanFilterModule.cpp
    ${M}/Filters/Filters/SVFFilterModule.cpp
    ${M}/Filters/Filters/SimpleFiltersModule.cpp
    ${M}/Filters/Filters/WarmLadderModule.cpp
)

file (GLOB PLUGIN_SOURCES ${CMAKE_CURRENT_SOURCE_DIR}/src/plugins/*.cpp)
set (ENGINE_SOURCES
    ${CMAKE_CURRENT_SOURCE_DIR}/src/Engine.cpp
    ${CMAKE_CURRENT_SOURCE_DIR}/src/Catalog.cpp
    ${CMAKE_CURRENT_SOURCE_DIR}/src/AppModules.cpp
    ${CMAKE_CURRENT_SOURCE_DIR}/src/LanesModule.cpp
    ${CMAKE_CURRENT_SOURCE_DIR}/src/PluginModule.cpp
    ${CMAKE_CURRENT_SOURCE_DIR}/src/Granular.cpp
    ${CMAKE_CURRENT_SOURCE_DIR}/src/QuickMp3.cpp
    ${CMAKE_CURRENT_SOURCE_DIR}/src/Scrub.cpp
    ${CMAKE_CURRENT_SOURCE_DIR}/src/XYViewer.cpp
    ${CMAKE_CURRENT_SOURCE_DIR}/src/AppStubs.cpp
    ${CMAKE_CURRENT_SOURCE_DIR}/src/Ahead.cpp
    ${PLUGIN_SOURCES}
)

# one object library: the modules register themselves in static initialisers,
# which a static archive would let the linker drop
add_library (aqcore OBJECT ${JUCE_SOURCES} ${AQ_SOURCES} ${ENGINE_SOURCES})
target_compile_definitions (aqcore PUBLIC ${JUCE_DEFS})
target_include_directories (aqcore PUBLIC
    ${CMAKE_CURRENT_SOURCE_DIR}/src
    ${JM}
    ${AQ_SRC}
    ${AQ_SRC}/Plugins/AudioStretcher/Code/Rubberband)
target_compile_options (aqcore PRIVATE -O2 -w -fno-strict-aliasing)

if (ANDROID)
    set (CPUF "${ANDROID_NDK}/sources/android/cpufeatures")
    target_sources (aqcore PRIVATE ${CPUF}/cpu-features.c)
    target_include_directories (aqcore PUBLIC ${CPUF})
    target_compile_definitions (aqcore PUBLIC JUCE_ANDROID=1)
    add_library (aquanodemusic SHARED
        ${CMAKE_CURRENT_SOURCE_DIR}/src/android/AAudioOut.cpp
        ${CMAKE_CURRENT_SOURCE_DIR}/src/android/Jni.cpp)
    target_compile_definitions (aquanodemusic PRIVATE ${JUCE_DEFS} JUCE_ANDROID=1)
    target_include_directories (aquanodemusic PRIVATE
        ${CMAKE_CURRENT_SOURCE_DIR}/src ${JM} ${AQ_SRC})
    target_compile_options (aquanodemusic PRIVATE -O2 -w)
    target_link_libraries (aquanodemusic PRIVATE aqcore aaudio android log)
    target_link_options (aquanodemusic PRIVATE "-Wl,--gc-sections" "-Wl,-z,max-page-size=16384")
elseif (AQM_HARNESS)
    # (development) a desktop test program built against the engine: -DAQM_HARNESS=<its main.cpp>
    find_package (PkgConfig REQUIRED)
    pkg_check_modules (FT REQUIRED freetype2 fontconfig)
    target_include_directories (aqcore PUBLIC ${FT_INCLUDE_DIRS})
    target_compile_definitions (aqcore PUBLIC JUCE_USE_XRANDR=0 JUCE_USE_XINERAMA=0 JUCE_USE_XSHM=0
        JUCE_USE_XRENDER=0 JUCE_USE_XCURSOR=0)
    add_executable (harness ${AQM_HARNESS})
    target_link_libraries (harness PRIVATE aqcore ${FT_LIBRARIES} pthread dl rt)
endif()
