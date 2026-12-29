cmake_minimum_required(VERSION 3.22)
set(CMAKE_OSX_ARCHITECTURES "arm64;x86_64" CACHE STRING "")
set(CMAKE_OSX_DEPLOYMENT_TARGET "10.13" CACHE STRING "")
set(CMAKE_MSVC_RUNTIME_LIBRARY "MultiThreaded$<$<CONFIG:Debug>:Debug>")
project(AuxDrummer12 VERSION 0.2.0)
set(CMAKE_CXX_STANDARD 17)

include(FetchContent)
FetchContent_Declare(JUCE GIT_REPOSITORY https://github.com/juce-framework/JUCE.git
                     GIT_TAG 8.0.8 GIT_SHALLOW TRUE)
FetchContent_MakeAvailable(JUCE)

juce_add_plugin(AuxDrummer12
  PRODUCT_NAME "Aux Drummer 12"
  COMPANY_NAME "AuxDrummer"
  PLUGIN_MANUFACTURER_CODE Auxd
  PLUGIN_CODE Ax12
  ICON_BIG "${CMAKE_CURRENT_SOURCE_DIR}/assets/icon.png"
  IS_SYNTH TRUE
  NEEDS_MIDI_INPUT TRUE
  VST3_CATEGORIES Instrument Sampler
  FORMATS VST3 AU Standalone)

target_sources(AuxDrummer12 PRIVATE Source/Processor.cpp Source/Editor.cpp)
target_compile_definitions(AuxDrummer12 PUBLIC JUCE_USE_MP3AUDIOFORMAT=1
  JUCE_WEB_BROWSER=0 JUCE_USE_CURL=0 JUCE_VST3_CAN_REPLACE_VST2=0)
juce_add_binary_data(Assets SOURCES assets/logo.png assets/drummer.svg assets/Oswald.ttf)
target_link_libraries(AuxDrummer12 PRIVATE Assets juce::juce_audio_utils
  PUBLIC juce::juce_recommended_config_flags juce::juce_recommended_lto_flags)
