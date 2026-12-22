[Setup]
AppId={{7C1E5B0A-3B52-4E0D-9C55-6A3F0D6B7E21}
AppName=کۆپیکار
AppVersion={#KopikarVersion}
AppPublisher=Dubra
DefaultDirName={localappdata}\Programs\Kopikar
DisableProgramGroupPage=yes
DisableDirPage=yes
PrivilegesRequired=lowest
ArchitecturesAllowed=x64
ArchitecturesInstallIn64BitMode=x64
MinVersion=10.0
OutputDir=.
OutputBaseFilename=KopikarSetup
SetupIconFile=icon.ico
UninstallDisplayIcon={app}\Kopikar.exe
Compression=lzma2
SolidCompression=yes
WizardStyle=modern
CloseApplications=force
[Files]
Source: "out\*"; DestDir: "{app}"; Flags: recursesubdirs ignoreversion
[Icons]
Name: "{autoprograms}\کۆپیکار"; Filename: "{app}\Kopikar.exe"
Name: "{autodesktop}\کۆپیکار"; Filename: "{app}\Kopikar.exe"
[Run]
Filename: "{app}\Kopikar.exe"; Description: "کردنەوەی کۆپیکار"; Flags: nowait postinstall skipifsilent
Filename: "{app}\Kopikar.exe"; Parameters: "--quiet"; Flags: nowait; Check: Relaunch
[UninstallRun]
Filename: "{sys}\taskkill.exe"; Parameters: "/f /im Kopikar.exe"; Flags: runhidden; RunOnceId: "stop"
[Registry]
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Run"; ValueName: "Kopikar"; Flags: uninsdeletevalue dontcreatekey
[Code]
function Relaunch: Boolean;
begin
  Result := ExpandConstant('{param:relaunch|0}') = '1';
end;
