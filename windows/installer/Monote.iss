#define MyAppName "Monote"
#define MyAppVersion "1.1.1"
#define MyAppPublisher "ZMata"
#define MyAppExeName "Monote.exe"

[Setup]
AppId={{E6CBF1B8-1287-4F5E-B318-74D5D23B1BD8}
AppName={#MyAppName}
AppVersion={#MyAppVersion}
AppPublisher={#MyAppPublisher}
DefaultDirName={localappdata}\Programs\Monote
DefaultGroupName={#MyAppName}
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
OutputDir=..\dist\installer
OutputBaseFilename=Monote-Windows-Setup
SetupIconFile=..\..\desktop\monote.ico
UninstallDisplayIcon={app}\{#MyAppExeName}
ArchitecturesAllowed=x64
ArchitecturesInstallIn64BitMode=x64
Compression=lzma2
SolidCompression=yes
WizardStyle=modern

[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"

[Tasks]
Name: "desktopicon"; Description: "Create a desktop shortcut"; GroupDescription: "Additional shortcuts:"; Flags: unchecked

[Files]
Source: "..\dist\bundled\Monotex.exe"; DestDir: "{app}"; DestName: "{#MyAppExeName}"; Flags: ignoreversion

[Icons]
Name: "{group}\Monote"; Filename: "{app}\{#MyAppExeName}"
Name: "{autodesktop}\Monote"; Filename: "{app}\{#MyAppExeName}"; Tasks: desktopicon

[Run]
Filename: "{app}\{#MyAppExeName}"; Description: "Launch Monote"; Flags: postinstall nowait skipifsilent
