; Конвертер м4а в мп3 — Windows · Material 3 Expressive
#define MyAppName "Конвертер м4а в мп3"
#define MyAppVersion "2.0.2"
#define MyAppPublisher "pirtech"
#define FrameworkInstaller "NDP461-KB3102436-x86-x64-AllOS-ENU.exe"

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
; .NET Framework 4.6.1 supports Windows 7 SP1, Windows 8/8.1 and Windows 10.
; Newer .NET Framework versions already present on Windows 11 are accepted.
MinVersion=6.1sp1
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
; Install every output produced by the .NET Framework WPF publish, including Newtonsoft.Json
; and the Winamp plugin bundle. Existing queue/settings in %APPDATA% are untouched.
Source: "publish\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs
; Offline .NET Framework prerequisite. It is extracted only when the target PC needs it.
Source: "prerequisites\{#FrameworkInstaller}"; DestDir: "{tmp}"; Flags: dontcopy

[Icons]
Name: "{group}\{#MyAppName}"; Filename: "{app}\M4A-to-MP3.exe"
Name: "{autodesktop}\{#MyAppName}"; Filename: "{app}\M4A-to-MP3.exe"; Tasks: desktopicon

[Run]
Filename: "{app}\M4A-to-MP3.exe"; Description: "Запустить {#MyAppName}"; Flags: postinstall nowait skipifsilent; Check: ShouldLaunchApp

[Code]
var
  FrameworkRestartRequired: Boolean;

function IsDotNet461Installed: Boolean;
var
  ReleaseValue: Cardinal;
begin
  Result := RegQueryDWordValue(HKLM64,
    'SOFTWARE\Microsoft\NET Framework Setup\NDP\v4\Full',
    'Release', ReleaseValue) and (ReleaseValue >= 394254);
end;

function ShouldLaunchApp: Boolean;
begin
  Result := not FrameworkRestartRequired;
end;

function PrepareToInstall(var NeedsRestart: Boolean): String;
var
  ResultCode: Integer;
  FrameworkPath: String;
begin
  Result := '';
  FrameworkRestartRequired := False;

  if IsDotNet461Installed then
    Exit;

  ExtractTemporaryFile('{#FrameworkInstaller}');
  FrameworkPath := ExpandConstant('{tmp}\{#FrameworkInstaller}');

  if not Exec(FrameworkPath, '/q /norestart', '', SW_HIDE,
      ewWaitUntilTerminated, ResultCode) then
  begin
    Result := 'Не удалось запустить установщик Microsoft .NET Framework 4.6.1.';
    Exit;
  end;

  if (ResultCode = 3010) or (ResultCode = 1641) then
  begin
    NeedsRestart := True;
    FrameworkRestartRequired := True;
    Exit;
  end;

  if ResultCode <> 0 then
  begin
    Result := 'Не удалось установить Microsoft .NET Framework 4.6.1. Код: ' +
      IntToStr(ResultCode) + '.';
    Exit;
  end;

  if not IsDotNet461Installed then
    Result := 'Microsoft .NET Framework 4.6.1 не обнаружен после установки. ' +
      'Проверь системные обновления Windows и повтори установку.';
end;
