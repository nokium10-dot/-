; Конвертер м4а в мп3 — Inno Setup
#define MyAppName "Конвертер м4а в мп3"
#define MyAppVersion "1.0.0"
#define MyAppPublisher "pirtech"

[Setup]
AppId={{A5A63D22-547A-4E4C-9C19-A2F53EAE6D90}
AppName={#MyAppName}
AppVersion={#MyAppVersion}
AppPublisher={#MyAppPublisher}
DefaultDirName={autopf}\Конвертер м4а в мп3
DefaultGroupName={#MyAppName}
OutputDir=..\output
OutputBaseFilename=Конвертер-м4а-в-мп3-Setup
Compression=lzma2/ultra
SolidCompression=yes
WizardStyle=modern
PrivilegesRequired=admin
ArchitecturesInstallIn64BitMode=x64
MinVersion=6.1sp1
UninstallDisplayName={#MyAppName}
DisableProgramGroupPage=yes
CloseApplications=yes
RestartApplications=no

[Languages]
Name: "russian"; MessagesFile: "compiler:Languages\Russian.isl"

[Tasks]
Name: "desktopicon"; Description: "Создать ярлык на рабочем столе"; GroupDescription: "Дополнительные задачи:"; Flags: checkedonce

[Files]
Source: "bin\Release\Конвертер м4а в мп3.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "bin\Release\ffmpeg.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "THIRD-PARTY-NOTICES.txt"; DestDir: "{app}"; Flags: ignoreversion
Source: "ucrt\Windows6.1-KB2999226-x86.msu"; DestDir: "{tmp}"; Flags: deleteafterinstall; Check: NeedsWin7Ucrt and not IsWin64
Source: "ucrt\Windows6.1-KB2999226-x64.msu"; DestDir: "{tmp}"; Flags: deleteafterinstall; Check: NeedsWin7Ucrt and IsWin64
Source: "redist\dotNetFx40_Full_x86_x64.exe"; DestDir: "{tmp}"; Flags: deleteafterinstall; Check: not IsDotNet4Installed

[Icons]
Name: "{group}\{#MyAppName}"; Filename: "{app}\Конвертер м4а в мп3.exe"
Name: "{autodesktop}\{#MyAppName}"; Filename: "{app}\Конвертер м4а в мп3.exe"; Tasks: desktopicon

[Run]
Filename: "{sys}\wusa.exe"; Parameters: """{tmp}\Windows6.1-KB2999226-x86.msu"" /quiet /norestart"; StatusMsg: "Подготовка компонентов Windows 7…"; Flags: waituntilterminated runhidden; Check: NeedsWin7Ucrt and not IsWin64
Filename: "{sys}\wusa.exe"; Parameters: """{tmp}\Windows6.1-KB2999226-x64.msu"" /quiet /norestart"; StatusMsg: "Подготовка компонентов Windows 7…"; Flags: waituntilterminated runhidden; Check: NeedsWin7Ucrt and IsWin64
Filename: "{tmp}\dotNetFx40_Full_x86_x64.exe"; Parameters: "/q /norestart"; StatusMsg: "Установка Microsoft .NET Framework 4…"; Flags: waituntilterminated; Check: not IsDotNet4Installed
Filename: "{app}\Конвертер м4а в мп3.exe"; Description: "Запустить {#MyAppName}"; Flags: postinstall nowait skipifsilent

[Code]
function IsWindows7: Boolean;
var
  ProductName: String;
begin
  Result := RegQueryStringValue(HKLM,
    'SOFTWARE\Microsoft\Windows NT\CurrentVersion', 'ProductName', ProductName)
    and (Pos('Windows 7', ProductName) > 0);
end;

function NeedsWin7Ucrt: Boolean;
begin
  if not IsWindows7 then
  begin
    Result := False;
    exit;
  end;
  if IsWin64 then
    Result := not FileExists(ExpandConstant('{syswow64}\ucrtbase.dll'))
  else
    Result := not FileExists(ExpandConstant('{sys}\ucrtbase.dll'));
end;

function IsDotNet4Installed: Boolean;
var
  InstallValue: Cardinal;
begin
  Result := RegQueryDWordValue(HKLM,
    'SOFTWARE\Microsoft\NET Framework Setup\NDP\v4\Full', 'Install', InstallValue)
    and (InstallValue = 1);
  if not Result then
  begin
    Result := RegQueryDWordValue(HKLM,
      'SOFTWARE\Microsoft\NET Framework Setup\NDP\v4\Client', 'Install', InstallValue)
      and (InstallValue = 1);
  end;
end;