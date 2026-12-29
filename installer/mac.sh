set -e
A=build/AuxDrummer12_artefacts/Release
R=pkgroot
mkdir -p "$R/Library/Audio/Plug-Ins/VST3" "$R/Library/Audio/Plug-Ins/Components" "$R/Applications"
cp -R "$A/VST3/Aux Drummer 12.vst3" "$R/Library/Audio/Plug-Ins/VST3/"
cp -R "$A/AU/Aux Drummer 12.component" "$R/Library/Audio/Plug-Ins/Components/"
cp -R "$A/Standalone/Aux Drummer 12.app" "$R/Applications/"
find "$R" \( -name '*.vst3' -o -name '*.component' -o -name '*.app' \) -exec codesign --force --deep -s - {} \;
pkgbuild --analyze --root "$R" parts.plist
for i in 0 1 2; do plutil -replace $i.BundleIsRelocatable -bool NO parts.plist; done
pkgbuild --root "$R" --component-plist parts.plist --identifier com.onproductions.auxdrummer12 --version 0.2.0 AuxDrummer12-macOS.pkg
