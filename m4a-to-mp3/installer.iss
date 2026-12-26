; Конвертер м4а в мп3 — Windows · Material 3 Expressive
#define MyAppName "Конвертер м4а в мп3"
#define MyAppVersion "2.0.1"
#define MyAppPublisher "pirtech"

[Setup]
AppId={{A5A63D22-547A-4E4C-9C19-A2F53EAE6D90}
AppName={#MyAppName}
AppVersion={#MyAppVersion}
AppPublisher={#MyAppPublisher}
DefaultDirName={autopf64}\Конвертер м4а в мп3
DefaultGroupName={#MyAppName}
OutputDir=..\output
OutputBaseFilename=M4A-to-MP3-Setup
Compression=lzma2/fast
SolidCompression=no
WizardStyle=modern
PrivilegesRequired=admin
ArchitecturesAllowed=x64
ArchitecturesInstallIn64BitMode=x64
MinVersion=10.0.17763
UninstallDisplayName={#MyAppName}
DisableProgramGroupPage=yes
CloseApplications=yes
RestartApplications=no
SetupLogging=yes

[Languages]
Name: "russian"; MessagesFile: "compiler:Languages\Russian.isl"

[Tasks]
Name: "desktopicon"; Description: "Создать ярлык на рабочем столе"; GroupDescription: "Дополнительные задачи:"; Flags: checkedonce

[InstallDelete]
Type: files; Name: "{app}\Конвертер м4а в мп3.exe"

[Files]
Source: "publish\M4A-to-MP3.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "publish\ffmpeg.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "publish\ffprobe.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "THIRD-PARTY-NOTICES.txt"; DestDir: "{app}"; Flags: ignoreversion

Source: "publish\\WinampPlugin\\M4A-to-MP3-Winamp-Plugin.zip"; DestDir: "{app}\\WinampPlugin"; Flags: ignoreversion\n\n[Icons]
Name: "{group}\{#MyAppName}"; Filename: "{app}\M4A-to-MP3.exe"
Name: "{autodesktop}\{#MyAppName}"; Filename: "{app}\M4A-to-MP3.exe"; Tasks: desktopicon

[Run]
Filename: "{app}\M4A-to-MP3.exe"; Description: "Запустить {#MyAppName}"; Flags: postinstall nowait skipifsilent