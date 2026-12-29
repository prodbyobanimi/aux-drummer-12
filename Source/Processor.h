#pragma once
#include <juce_audio_utils/juce_audio_utils.h>

constexpr int kPads = 12;
inline const char* const kNames[kPads] = { "Kick","Rim / Stick","Snare","Clap","Closed Hat","Open Hat",
    "Tambourine","Shaker Pulse","Conga High","Conga Low","Cowbell","Crash / Swell" };
inline juce::String pid(const char* name, int pad) { return name + juce::String(pad); }

class AuxProcessor : public juce::AudioProcessor
{
public:
    AuxProcessor();

    void prepareToPlay(double rate, int) override { const juce::SpinLock::ScopedLockType l(lock); hostRate = rate; stopAllNow(); }
    void releaseResources() override {}
    bool isBusesLayoutSupported(const BusesLayout& b) const override { return b.getMainOutputChannelSet() == juce::AudioChannelSet::stereo(); }
    void processBlock(juce::AudioBuffer<float>&, juce::MidiBuffer&) override;
    juce::AudioProcessorEditor* createEditor() override;
    bool hasEditor() const override { return true; }
    const juce::String getName() const override { return "Aux Drummer 12"; }
    bool acceptsMidi() const override { return true; }
    bool producesMidi() const override { return false; }
    double getTailLengthSeconds() const override { return 2.0; }
    int getNumPrograms() override { return 1; }
    int getCurrentProgram() override { return 0; }
    void setCurrentProgram(int) override {}
    const juce::String getProgramName(int) override { return {}; }
    void changeProgramName(int, const juce::String&) override {}
    void getStateInformation(juce::MemoryBlock&) override;
    void setStateInformation(const void*, int) override;

    bool loadSample(int pad, const juce::File&);
    void resetPad(int pad);
    juce::String padName(int pad) const;

    juce::AudioProcessorValueTreeState apvts;
    juce::MidiKeyboardState keyboard;          // on-screen pad hits go through here
    std::atomic<bool> panic { false };
    std::atomic<int> activeMask { 0 };

private:
    struct Sample { juce::AudioBuffer<float> audio; double rate = 48000.0; };
    struct Voice  { bool on = false, releasing = false; int pad = 0, note = 0;
                    double pos = 0; float gain = 0, env = 0, attStep = 1, relStep = 0; };
    struct Params { std::atomic<float> *vol, *pan, *att, *rel, *vel, *mode, *choke; };

    static juce::AudioProcessorValueTreeState::ParameterLayout layout();
    static Sample synth(int pad);
    void setSample(int pad, Sample&&);
    void release(Voice&, float seconds);
    void handle(const juce::MidiMessage&);
    void render(juce::AudioBuffer<float>&, int start, int end);
    void stopAllNow() { for (auto& v : voices) v.on = false; }

    std::array<Sample, kPads> samples;
    std::array<Params, kPads> params;
    std::array<Voice, 64> voices;
    juce::StringArray paths;
    juce::SpinLock lock;
    double hostRate = 48000.0;
};
