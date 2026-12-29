#include "Processor.h"

juce::AudioProcessorValueTreeState::ParameterLayout AuxProcessor::layout()
{
    juce::AudioProcessorValueTreeState::ParameterLayout out;
    const float vol[]  = { 1,.9f,.95f,.85f,.78f,.72f,.8f,.75f,.9f,.95f,.7f,.68f };
    const float pan[]  = { 0,-.15f,0,.1f,-.25f,-.25f,.3f,.25f,-.35f,-.2f,.35f,.15f };
    const float rel[]  = { .05f,.03f,.06f,.08f,.025f,.09f,.06f,.08f,.05f,.06f,.04f,.25f };

    auto addF = [&](const juce::String& id, const juce::String& name, float lo, float hi, float def) {
        out.add(std::make_unique<juce::AudioParameterFloat>(juce::ParameterID { id, 1 }, name, juce::NormalisableRange<float>(lo, hi), def)); };
    auto addC = [&](const juce::String& id, const juce::String& name, juce::StringArray items, int def) {
        out.add(std::make_unique<juce::AudioParameterChoice>(juce::ParameterID { id, 1 }, name, items, def)); };

    addF("master", "Master", 0.0f, 1.25f, 0.9f);
    for (int i = 0; i < kPads; ++i)
    {
        const juce::String n = juce::String(kNames[i]) + " ";
        addF(pid("vol", i), n + "Volume", 0.0f, 1.5f, vol[i]);
        addF(pid("pan", i), n + "Pan", -1.0f, 1.0f, pan[i]);
        addF(pid("att", i), n + "Attack", 0.001f, 0.25f, i == 11 ? 0.008f : 0.002f);
        addF(pid("rel", i), n + "Release", 0.005f, 0.8f, rel[i]);
        addF(pid("vel", i), n + "Velocity", 0.0f, 1.0f, 0.85f);
        addC(pid("mode", i), n + "Mode", { "1-Shot", "Gate", "Loop", "Latch" }, i == 7 ? 3 : 0);
        addC(pid("choke", i), n + "Choke", { "None", "A", "B", "C" }, (i == 4 || i == 5) ? 1 : (i == 8 || i == 9) ? 2 : 0);
    }
    return out;
}

AuxProcessor::AuxProcessor()
    : AudioProcessor(BusesProperties().withOutput("Output", juce::AudioChannelSet::stereo(), true)),
      apvts(*this, nullptr, "STATE", layout())
{
    for (int i = 0; i < kPads; ++i)
    {
        auto get = [&](const char* n) { return apvts.getRawParameterValue(pid(n, i)); };
        params[(size_t) i] = { get("vol"), get("pan"), get("att"), get("rel"), get("vel"), get("mode"), get("choke") };
        paths.add({});
        samples[(size_t) i] = synth(i);
    }
}

// Compact built-in kit: pitched sweep + filtered noise per pad
AuxProcessor::Sample AuxProcessor::synth(int pad)
{
    struct S { float dur, f0, f1, tone, noise, cutoff, q, decay; };   // q == 0 means high-pass
    static const S s[kPads] = {
        { .55f,155,38, 1,0, 0,0, .5f },      { .12f,920,380, .8f,0, 0,0, .09f },
        { .30f,210,125, .6f,.7f, 1600,0, .22f }, { .32f,0,0, 0,1, 1350,1.1f, .28f },
        { .09f,0,0, 0,.65f, 7200,0, .075f }, { .65f,0,0, 0,.55f, 6400,0, .58f },
        { .26f,0,0, 0,1, 8800,1.6f, .22f },  { .60f,0,0, 0,.9f, 5600,1.2f, .25f },
        { .30f,340,245, .9f,0, 0,0, .26f },  { .40f,215,145, .95f,0, 0,0, .36f },
        { .28f,560,560, .3f,0, 0,0, .22f },  { 1.8f,0,0, 0,.55f, 4200,0, 1.7f } };
    const auto& d = s[pad];
    Sample out;
    const int len = (int) (d.dur * out.rate);
    out.audio.setSize(1, len);
    juce::Random rng(pad + 1);
    juce::IIRFilter filter;
    if (d.noise > 0)
        filter.setCoefficients(d.q > 0 ? juce::IIRCoefficients::makeBandPass(out.rate, d.cutoff, d.q)
                                       : juce::IIRCoefficients::makeHighPass(out.rate, d.cutoff));
    double phase = 0, phase2 = 0;
    for (int i = 0; i < len; ++i)
    {
        float t = (float) (i / out.rate);
        if (pad == 3) t = t < .033f ? std::fmod(t, .011f) * 4.0f : t - .033f;   // clap bursts
        if (pad == 7) t = std::fmod(t, .3f);                                    // two shakes
        const float env = std::exp(-6.9f * t / d.decay);
        const double f = d.f0 > 0 ? d.f0 * std::pow(d.f1 / d.f0, juce::jmin(1.0f, t / .09f)) : 0.0;
        phase  += f / out.rate;
        phase2 += 845.0 / out.rate;
        float tone = (float) std::sin(juce::MathConstants<double>::twoPi * phase);
        if (pad == 10) tone = (std::fmod(phase, 1.0) < .5 ? 1.0f : -1.0f) + (std::fmod(phase2, 1.0) < .5 ? 1.0f : -1.0f);
        float v = tone * d.tone;
        if (d.noise > 0) v += filter.processSingleSampleRaw(rng.nextFloat() * 2 - 1) * d.noise;
        const float fadeIn = pad == 7 ? juce::jmin(1.0f, t / .035f) : 1.0f;
        out.audio.setSample(0, i, v * env * fadeIn);
    }
    return out;
}

void AuxProcessor::setSample(int pad, Sample&& s)
{
    const juce::SpinLock::ScopedLockType l(lock);
    for (auto& v : voices) if (v.pad == pad) v.on = false;
    std::swap(samples[(size_t) pad], s);          // old audio is freed by the caller, not under audio processing
}

bool AuxProcessor::loadSample(int pad, const juce::File& file)
{
    juce::AudioFormatManager formats;
    formats.registerBasicFormats();
    std::unique_ptr<juce::AudioFormatReader> r(formats.createReaderFor(file));
    if (r == nullptr || r->lengthInSamples < 2) return false;
    Sample s;
    s.rate = r->sampleRate;
    const int len = (int) juce::jmin((juce::int64) r->lengthInSamples, (juce::int64) (s.rate * 60.0));   // 60 s cap
    s.audio.setSize(juce::jmin(2, (int) r->numChannels), len);
    r->read(&s.audio, 0, len, 0, true, true);
    setSample(pad, std::move(s));
    paths.set(pad, file.getFullPathName());
    return true;
}

void AuxProcessor::resetPad(int pad) { setSample(pad, synth(pad)); paths.set(pad, {}); }

juce::String AuxProcessor::padName(int pad) const
{
    if (paths[pad].isEmpty()) return kNames[pad];
    const juce::File f(paths[pad]);
    return (f.existsAsFile() ? "" : "MISSING: ") + f.getFileNameWithoutExtension();
}

void AuxProcessor::release(Voice& v, float seconds)
{
    const float step = juce::jmax(v.env, 0.001f) / (float) juce::jmax(1.0, seconds * hostRate);
    v.relStep = v.releasing ? juce::jmax(v.relStep, step) : step;
    v.releasing = true;
}

void AuxProcessor::handle(const juce::MidiMessage& m)
{
    if (m.isAllNotesOff() || m.isAllSoundOff()) { for (auto& v : voices) if (v.on) release(v, .02f); return; }
    const int note = m.getNoteNumber();
    if (! m.isNoteOnOrOff() || note < 48 || note > 71) return;
    const int pad = (note - 48) % kPads;          // C3-B3 and C4-B4 share pads, no pitch change
    const auto& p = params[(size_t) pad];
    const int mode = (int) p.mode->load();

    if (m.isNoteOff())
    {
        if (mode == 1 || mode == 2)
            for (auto& v : voices) if (v.on && v.pad == pad && v.note == note) release(v, p.rel->load());
        return;
    }
    if (mode == 3)                                // latch: second hit stops
    {
        bool stopped = false;
        for (auto& v : voices)
            if (v.on && v.pad == pad && ! v.releasing) { release(v, p.rel->load()); stopped = true; }
        if (stopped) return;
    }
    const int group = (int) p.choke->load();
    if (group > 0)
        for (auto& v : voices)
            if (v.on && v.pad != pad && (int) params[(size_t) v.pad].choke->load() == group) release(v, .025f);

    Voice* slot = &voices[0];
    for (auto& v : voices) if (! v.on) { slot = &v; break; }
    const float amt = p.vel->load();
    *slot = { true, false, pad, note, 0.0, p.vol->load() * (1 - amt + amt * m.getFloatVelocity()),
              0.0f, 1.0f / (float) (p.att->load() * hostRate), 0.0f };
}

void AuxProcessor::render(juce::AudioBuffer<float>& out, int start, int end)
{
    for (auto& v : voices)
    {
        if (! v.on) continue;
        const auto& s = samples[(size_t) v.pad];
        const auto& p = params[(size_t) v.pad];
        const int len = s.audio.getNumSamples();
        const bool loop = p.mode->load() >= 2.0f;
        const float pan = p.pan->load();
        const float gain[2] = { juce::jmin(1.0f, 1 - pan), juce::jmin(1.0f, 1 + pan) };
        const double step = s.rate / hostRate;    // sample-rate correction only
        for (int n = start; n < end; ++n)
        {
            if (v.releasing)  v.env -= v.relStep;
            else              v.env = juce::jmin(1.0f, v.env + v.attStep);
            if (v.pos >= len) { if (loop) v.pos = std::fmod(v.pos, (double) len); else v.on = false; }
            if (v.env <= 0 && v.releasing) v.on = false;
            if (! v.on) break;
            const int i = (int) v.pos, j = loop ? (i + 1) % len : juce::jmin(i + 1, len - 1);
            const float frac = (float) (v.pos - i);
            for (int c = 0; c < 2; ++c)
            {
                const float* d = s.audio.getReadPointer(juce::jmin(c, s.audio.getNumChannels() - 1));
                out.addSample(c, n, (d[i] + frac * (d[j] - d[i])) * v.env * v.gain * gain[c]);
            }
            v.pos += step;
        }
    }
}

void AuxProcessor::processBlock(juce::AudioBuffer<float>& buffer, juce::MidiBuffer& midi)
{
    juce::ScopedNoDenormals noDenormals;
    const int total = buffer.getNumSamples();
    buffer.clear();
    keyboard.processNextMidiBuffer(midi, 0, total, true);
    const juce::SpinLock::ScopedLockType l(lock);
    if (panic.exchange(false)) for (auto& v : voices) if (v.on) release(v, .02f);

    int done = 0;
    for (const auto event : midi)
    {
        const int at = juce::jlimit(done, total, event.samplePosition);
        render(buffer, done, at);
        handle(event.getMessage());
        done = at;
    }
    render(buffer, done, total);
    buffer.applyGain(apvts.getRawParameterValue("master")->load());

    int mask = 0;
    for (auto& v : voices) if (v.on) mask |= 1 << v.pad;
    activeMask = mask;
}

void AuxProcessor::getStateInformation(juce::MemoryBlock& dest)
{
    auto state = apvts.copyState();
    for (int i = 0; i < kPads; ++i) state.setProperty(juce::Identifier(pid("sample", i)), paths[i], nullptr);
    if (auto xml = state.createXml()) copyXmlToBinary(*xml, dest);
}

void AuxProcessor::setStateInformation(const void* data, int size)
{
    auto xml = getXmlFromBinary(data, size);
    if (xml == nullptr) return;
    auto state = juce::ValueTree::fromXml(*xml);
    apvts.replaceState(state);
    for (int i = 0; i < kPads; ++i)
    {
        const auto path = state.getProperty(juce::Identifier(pid("sample", i))).toString();
        resetPad(i);
        if (path.isNotEmpty() && ! (juce::File(path).existsAsFile() && loadSample(i, juce::File(path))))
            paths.set(i, path);                   // remember it even if the file is missing
    }
}

juce::AudioProcessor* JUCE_CALLTYPE createPluginFilter() { return new AuxProcessor(); }
