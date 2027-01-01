; L'installateur, fait avec Inno Setup : iscc /DVersion=3.0 installateur.iss
#ifndef Version
  #define Version "3.0"
#endif
[Setup]
AppId={{7D0C3C0E-5A0B-4F7E-9F5C-2B6F1C9F4A31}
AppName=Lucarne
AppVersion={#Version}
AppVerName=Lucarne {#Version}
AppPublisher=Lucarne
AppPublisherURL=https://github.com/Feunneck/Lucarne-IPTV
DefaultDirName={localappdata}\Programs\Lucarne
DisableProgramGroupPage=yes
DisableDirPage=auto
ShowLanguageDialog=no
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0.17763
OutputDir=.
OutputBaseFilename=Lucarne-Windows
SetupIconFile=icones\lucarne.ico
UninstallDisplayIcon={app}\Lucarne.exe
UninstallDisplayName=Lucarne
WizardStyle=modern
Compression=lzma2/ultra64
SolidCompression=yes
LZMANumBlockThreads=1
; une mise à jour attend que Lucarne soit fermé, puis le rouvre
CloseApplications=force
RestartApplications=no

[Languages]
Name: "fr"; MessagesFile: "compiler:Languages\French.isl"
Name: "en"; MessagesFile: "compiler:Default.isl"

[Tasks]
Name: "bureau"; Description: "{cm:CreateDesktopIcon}"

[InstallDelete]
Type: filesandordirs; Name: "{app}\app"
Type: filesandordirs; Name: "{app}\runtime"

[Files]
Source: "build\compose\binaries\main\app\Lucarne\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{autoprograms}\Lucarne"; Filename: "{app}\Lucarne.exe"
Name: "{autodesktop}\Lucarne"; Filename: "{app}\Lucarne.exe"; Tasks: bureau

[Run]
Filename: "{app}\Lucarne.exe"; Description: "{cm:LaunchProgram,Lucarne}"; Flags: nowait postinstall skipifsilent
Filename: "{app}\Lucarne.exe"; Flags: nowait; Check: WizardSilent and not CmdLineParamExists('/SANSOUVRIR')

[Registry]
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Run"; ValueName: "Lucarne"; Flags: dontcreatekey uninsdeletevalue

[Code]
function CmdLineParamExists(const P: String): Boolean;
var I: Integer;
begin
  Result := False;
  for I := 1 to ParamCount do if CompareText(ParamStr(I), P) = 0 then Result := True;
end;
