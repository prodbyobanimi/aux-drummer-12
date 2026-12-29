[Setup]
AppName=Aux Drummer 12
AppVersion=0.2.0
AppPublisher=ON Productions
DefaultDirName={autopf}\Aux Drummer 12
SetupIconFile=..\assets\icon.ico
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
OutputDir=..
OutputBaseFilename=AuxDrummer12-Windows-Setup
[Files]
Source: "..\build\AuxDrummer12_artefacts\Release\VST3\Aux Drummer 12.vst3\*"; DestDir: "{commoncf}\VST3\Aux Drummer 12.vst3"; Flags: recursesubdirs
Source: "..\build\AuxDrummer12_artefacts\Release\Standalone\Aux Drummer 12.exe"; DestDir: "{app}"
[Icons]
Name: "{autoprograms}\Aux Drummer 12"; Filename: "{app}\Aux Drummer 12.exe"
