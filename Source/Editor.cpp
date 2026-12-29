#include "Processor.h"
#include <BinaryData.h>

namespace {
const juce::Colour gold { 0xffe8c268 }, cream { 0xfff7ecd0 };

juce::Typeface::Ptr face() { return juce::Typeface::createSystemTypefaceFor(BinaryData::Oswald_ttf, BinaryData::Oswald_ttfSize); }

juce::Path squircle(juce::Rectangle<float> r)
{
    juce::Path p;
    for (int i = 0; i <= 96; ++i)
    {
        const float a = juce::MathConstants<float>::twoPi * (float) i / 96.0f, c = std::cos(a), s = std::sin(a);
        const float x = r.getCentreX() + std::copysign(std::pow(std::abs(c), 0.45f), c) * r.getWidth() * 0.5f;
        const float y = r.getCentreY() + std::copysign(std::pow(std::abs(s), 0.45f), s) * r.getHeight() * 0.5f;
        if (i == 0) p.startNewSubPath(x, y); else p.lineTo(x, y);
    }
    p.closeSubPath();
    return p;
}

// Liquid-glass look: soft body gradient, top sheen, bright rim
void glass(juce::Graphics& g, const juce::Path& p, bool lit = false, bool edge = false)
{
    const auto r = p.getBounds();
    juce::DropShadow(juce::Colours::black.withAlpha(0.5f), 12, { 0, 6 }).drawForPath(g, p);
    g.setGradientFill({ lit ? juce::Colour(0xf2fff0be) : juce::Colour(0x2affffff), r.getTopLeft(),
                        lit ? juce::Colour(0xdda07020) : juce::Colour(0x1ce8c268), r.getBottomRight(), false });
    g.fillPath(p);
    {
        juce::Graphics::ScopedSaveState save(g);
        if (r.getHeight() < 150)   // no sheen on the large panels
        {
        g.reduceClipRegion(p);
        g.setGradientFill({ juce::Colours::white.withAlpha(0.2f), r.getCentreX(), r.getY(),
                            juce::Colours::transparentWhite, r.getCentreX(), r.getY() + r.getHeight() * 0.4f, false });
        g.fillEllipse(r.withHeight(r.getHeight() * 0.4f).reduced(r.getWidth() * 0.08f, 0));
        }
    }
    if (edge) { g.setColour(gold); g.strokePath(p, juce::PathStrokeType(2.0f)); return; }
    g.setGradientFill({ juce::Colours::white.withAlpha(0.45f), r.getTopLeft(), gold.withAlpha(0.35f), r.getBottomRight(), false });
    g.strokePath(p, juce::PathStrokeType(1.2f));
}

juce::Path pill(juce::Rectangle<float> r, float radius) { juce::Path p; p.addRoundedRectangle(r, radius); return p; }

struct GlassLook : juce::LookAndFeel_V4
{
    juce::Typeface::Ptr type = face();
    juce::Font font(float h) const { return juce::Font(juce::FontOptions(type).withHeight(h)); }

    GlassLook()
    {
        setDefaultSansSerifTypeface(type);
        setColour(juce::Label::textColourId, cream);
        setColour(juce::ComboBox::textColourId, cream);
        setColour(juce::ComboBox::arrowColourId, gold);
        setColour(juce::TextButton::textColourOffId, cream);
        setColour(juce::PopupMenu::backgroundColourId, juce::Colour(0xff14110a));
        setColour(juce::PopupMenu::textColourId, cream);
        setColour(juce::PopupMenu::highlightedBackgroundColourId, gold);
        setColour(juce::PopupMenu::highlightedTextColourId, juce::Colours::black);
        setColour(juce::TextEditor::backgroundColourId, juce::Colour(0x22ffffff));
        setColour(juce::TextEditor::textColourId, cream);
        setColour(juce::TextEditor::outlineColourId, gold.withAlpha(0.35f));
    }
    juce::Font getLabelFont(juce::Label&) override { return font(18); }
    juce::Font getComboBoxFont(juce::ComboBox&) override { return font(17); }
    juce::Font getPopupMenuFont() override { return font(17); }
    juce::Font getTextButtonFont(juce::TextButton&, int) override { return font(18); }
    void drawButtonBackground(juce::Graphics& g, juce::Button& b, const juce::Colour&, bool, bool down) override
    {
        glass(g, pill(b.getLocalBounds().toFloat().reduced(2), 17), down);
    }
    void drawComboBox(juce::Graphics& g, int w, int h, bool, int, int, int, int, juce::ComboBox&) override
    {
        glass(g, pill(juce::Rectangle<int>(w, h).toFloat().reduced(2), 16));
        juce::Path a; a.addTriangle(w - 22.0f, h * 0.42f, w - 12.0f, h * 0.42f, w - 17.0f, h * 0.62f);
        g.setColour(gold); g.fillPath(a);
    }
    void drawLinearSlider(juce::Graphics& g, int x, int y, int w, int h, float pos, float, float,
                          juce::Slider::SliderStyle, juce::Slider&) override
    {
        const float cy = y + h * 0.5f;
        juce::Rectangle<float> track((float) x, cy - 5, (float) w, 10);
        g.setColour(juce::Colour(0x22ffffff)); g.fillRoundedRectangle(track, 5);
        g.setGradientFill({ juce::Colour(0xff9c7426), (float) x, cy, juce::Colour(0xfff6dc96), pos, cy, false });
        g.fillRoundedRectangle(track.withRight(pos), 5);
        glass(g, pill({ pos - 18, cy - 12, 36, 24 }, 12));
    }
    int getSliderThumbRadius(juce::Slider&) override { return 18; }
};

struct Canvas : juce::Component
{
    std::unique_ptr<juce::Drawable> art = juce::Drawable::createFromImageData(BinaryData::drummer_svg, BinaryData::drummer_svgSize);
    juce::Image logo = juce::ImageCache::getFromMemory(BinaryData::logo_png, BinaryData::logo_pngSize);
    juce::Font titleFont;

    void paint(juce::Graphics& g) override
    {
        g.fillAll(juce::Colour(0xff050505));
        auto glow = [&](float x, float y, float radius, float alpha) {
            g.setGradientFill({ gold.withAlpha(alpha), x, y, gold.withAlpha(0.0f), x + radius, y, true });
            g.fillAll(); };
        glow(110, 70, 420, 0.36f); glow(790, 560, 440, 0.25f); glow(310, 860, 340, 0.16f);
        g.drawImage(logo, { 24, 20, 120, 120 }, juce::RectanglePlacement::centred);
        if (art != nullptr) art->drawWithin(g, { 330, 14, 240, 160 }, juce::RectanglePlacement::centred, 1.0f);
        g.setColour(gold); g.setFont(titleFont);
        g.drawText("AUX DRUMMER 12", 0, 176, 900, 36, juce::Justification::centred);
        glass(g, pill({ 20, 665, 580, 215 }, 24));
        glass(g, pill({ 616, 222, 264, 658 }, 28));
        g.setColour(gold); g.drawRect(getLocalBounds(), 2);
    }
};
}

class AuxEditor : public juce::AudioProcessorEditor, private juce::Timer
{
    struct Pad : juce::Component, juce::FileDragAndDropTarget
    {
        AuxEditor* ed = nullptr; int index = 0; bool lit = false;
        void paint(juce::Graphics& g) override
        {
            glass(g, squircle(getLocalBounds().toFloat().reduced(5)), lit, ed->selected == index);
            const char* notes[] = { "C","C#","D","D#","E","F","F#","G","G#","A","A#","B" };
            g.setColour(lit ? juce::Colour(0xff140e02) : cream);
            g.setFont(ed->look.font(18));
            g.drawFittedText(ed->proc.padName(index).toUpperCase() + "\n" + notes[index] + "3 / " + notes[index] + "4",
                             getLocalBounds().reduced(14), juce::Justification::centred, 3);
        }
        void mouseDown(const juce::MouseEvent&) override { ed->select(index); ed->proc.keyboard.noteOn(1, 60 + index, 0.88f); }
        void mouseUp(const juce::MouseEvent&) override   { ed->proc.keyboard.noteOff(1, 60 + index, 0.0f); }
        bool isInterestedInFileDrag(const juce::StringArray&) override { return true; }
        void filesDropped(const juce::StringArray& f, int, int) override { ed->load(index, juce::File(f[0])); }
    };

public:
    explicit AuxEditor(AuxProcessor& p) : AudioProcessorEditor(p), proc(p)
    {
        setLookAndFeel(&look);
        canvas.titleFont = look.font(34).withExtraKerningFactor(0.25f);
        addAndMakeVisible(canvas);
        for (int i = 0; i < kPads; ++i)
        {
            auto& pad = pads[(size_t) i];
            pad.ed = this; pad.index = i;
            place(pad, 20 + (i % 4) * 147, 222 + (i / 4) * 147, 139, 139);
        }
        const char* names[] = { "VOLUME", "PAN", "ATTACK", "RELEASE", "VELOCITY", "MASTER" };
        for (int i = 0; i < 6; ++i)
        {
            auto& s = sliders[(size_t) i];
            s.setSliderStyle(juce::Slider::LinearHorizontal);
            s.setTextBoxStyle(juce::Slider::NoTextBox, false, 0, 0);
            s.setPopupDisplayEnabled(true, false, &canvas);
            labels[(size_t) i].setText(names[i], juce::dontSendNotification);
            const int x = 32 + (i % 2) * 284, y = 690 + (i / 2) * 60;
            place(labels[(size_t) i], x, y, 90, 40);
            place(s, x + 90, y, 180, 40);
        }
        place(title, 628, 236, 240, 32);
        place(loadButton, 628, 278, 240, 40);
        place(resetButton, 628, 324, 240, 40);
        place(mode, 628, 376, 240, 38);
        place(choke, 628, 422, 240, 38);
        place(presetName, 628, 500, 240, 36);
        place(saveButton, 628, 544, 240, 40);
        place(presetList, 628, 592, 240, 38);
        place(deleteButton, 628, 638, 240, 40);
        place(stopButton, 628, 812, 240, 48);
        presetName.setTextToShowWhenEmpty("Preset name", cream.withAlpha(0.5f));
        presetName.setFont(look.font(18));
        presetList.setTextWhenNothingSelected("Load a preset");

        mode.addItemList({ "1-Shot", "Gate", "Loop", "Latch" }, 1);
        choke.addItemList({ "No choke", "Choke A", "Choke B", "Choke C" }, 1);
        master = std::make_unique<SA>(proc.apvts, "master", sliders[5]);
        stopButton.onClick  = [this] { proc.panic = true; };
        resetButton.onClick = [this] { proc.resetPad(selected); select(selected); };
        loadButton.onClick  = [this] {
            const int pad = selected;
            chooser = std::make_unique<juce::FileChooser>("Load sample", juce::File(), "*.wav;*.aif;*.aiff;*.flac;*.ogg;*.mp3");
            chooser->launchAsync(juce::FileBrowserComponent::openMode | juce::FileBrowserComponent::canSelectFiles,
                [this, pad](const juce::FileChooser& fc) { if (fc.getResult().existsAsFile()) load(pad, fc.getResult()); });
        };
        saveButton.onClick = [this] {
            const auto name = juce::File::createLegalFileName(presetName.getText().trim());
            if (name.isEmpty()) return;
            juce::MemoryBlock data;
            proc.getStateInformation(data);
            folder().createDirectory();
            const bool ok = folder().getChildFile(name + ".auxpreset").replaceWithData(data.getData(), data.getSize());
            refreshPresets(name);
            title.setText(ok ? "PRESET SAVED" : "SAVE FAILED", juce::dontSendNotification);
        };
        presetList.onChange = [this] {
            juce::MemoryBlock data;
            const auto name = presetList.getText();
            if (presetList.getSelectedId() == 0 || ! folder().getChildFile(name + ".auxpreset").loadFileAsData(data)) return;
            proc.panic = true;
            proc.setStateInformation(data.getData(), (int) data.getSize());
            presetName.setText(name);
            select(selected);
        };
        deleteButton.onClick = [this] {
            if (presetList.getSelectedId() == 0) return;
            folder().getChildFile(presetList.getText() + ".auxpreset").deleteFile();
            refreshPresets({});
        };
        refreshPresets({});
        select(0);
        setResizable(true, true);
        setResizeLimits(540, 540, 1200, 1200);
        getConstrainer()->setFixedAspectRatio(1.0);
        setSize(720, 720);
        startTimerHz(30);
    }
    ~AuxEditor() override { setLookAndFeel(nullptr); }

    void resized() override
    {
        canvas.setBounds(0, 0, 900, 900);
        canvas.setTransform(juce::AffineTransform::scale((float) getWidth() / 900.0f));
    }

private:
    void place(juce::Component& c, int x, int y, int w, int h) { canvas.addAndMakeVisible(c); c.setBounds(x, y, w, h); }

    static juce::File folder()
    {
        return juce::File::getSpecialLocation(juce::File::userApplicationDataDirectory).getChildFile("AuxDrummer12Presets");
    }
    void refreshPresets(const juce::String& current)
    {
        presetList.clear(juce::dontSendNotification);
        int id = 1;
        for (const auto& f : folder().findChildFiles(juce::File::findFiles, false, "*.auxpreset"))
        {
            presetList.addItem(f.getFileNameWithoutExtension(), id);
            if (f.getFileNameWithoutExtension() == current) presetList.setSelectedId(id, juce::dontSendNotification);
            ++id;
        }
    }
    void select(int pad)
    {
        selected = pad;
        for (auto& a : attachments) a.reset();
        modeAtt.reset(); chokeAtt.reset();
        const char* ids[] = { "vol", "pan", "att", "rel", "vel" };
        for (size_t i = 0; i < attachments.size(); ++i)
            attachments[i] = std::make_unique<SA>(proc.apvts, pid(ids[i], pad), sliders[i]);
        modeAtt  = std::make_unique<CA>(proc.apvts, pid("mode", pad), mode);
        chokeAtt = std::make_unique<CA>(proc.apvts, pid("choke", pad), choke);
        title.setText(("Pad " + juce::String(pad + 1) + ": " + proc.padName(pad)).toUpperCase(), juce::dontSendNotification);
        canvas.repaint();
    }
    void load(int pad, const juce::File& f)
    {
        const bool ok = proc.loadSample(pad, f);
        select(pad);
        if (! ok) title.setText("CAN'T READ FILE", juce::dontSendNotification);
    }
    void timerCallback() override
    {
        const int mask = proc.activeMask.load();
        for (auto& p : pads)
        {
            const bool lit = (mask >> p.index) & 1;
            if (lit != p.lit) { p.lit = lit; p.repaint(); }
        }
    }

    using SA = juce::AudioProcessorValueTreeState::SliderAttachment;
    using CA = juce::AudioProcessorValueTreeState::ComboBoxAttachment;
    AuxProcessor& proc;
    GlassLook look;
    Canvas canvas;
    int selected = 0;
    std::array<Pad, kPads> pads;
    juce::Label title;
    juce::TextButton loadButton { "LOAD SAMPLE" }, resetButton { "RESET TO SYNTH" }, saveButton { "SAVE PRESET" },
                     deleteButton { "DELETE PRESET" }, stopButton { "STOP ALL" };
    juce::TextEditor presetName;
    juce::ComboBox mode, choke, presetList;
    std::array<juce::Slider, 6> sliders;
    std::array<juce::Label, 6> labels;
    std::array<std::unique_ptr<SA>, 5> attachments;
    std::unique_ptr<SA> master;
    std::unique_ptr<CA> modeAtt, chokeAtt;
    std::unique_ptr<juce::FileChooser> chooser;
};

juce::AudioProcessorEditor* AuxProcessor::createEditor() { return new AuxEditor(*this); }
