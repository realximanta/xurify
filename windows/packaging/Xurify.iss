#ifndef AppVersion
  #define AppVersion "1.0.0"
#endif
#ifndef PublishDir
  #define PublishDir "..\out\desktop"
#endif
[Setup]
AppId=XurifyWindows
AppName=Xurify
AppVersion={#AppVersion}
AppPublisher=Xurify
AppPublisherURL=https://xurify.ximanta.xyz/
DefaultDirName={localappdata}\Programs\Xurify
DefaultGroupName=Xurify
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0.19045
OutputDir=..\out\setup
OutputBaseFilename=Xurify-Windows-v{#AppVersion}-x64-Setup
Compression=lzma2
SolidCompression=yes
WizardStyle=modern
CloseApplications=yes
RestartApplications=no
UninstallDisplayIcon={app}\Xurify.Desktop.exe
[Tasks]
Name: desktopicon; Description: "Create a desktop shortcut"; GroupDescription: "Additional shortcuts:"; Flags: unchecked
[Files]
Source: "{#PublishDir}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs
[Icons]
Name: "{group}\Xurify"; Filename: "{app}\Xurify.Desktop.exe"
Name: "{autodesktop}\Xurify"; Filename: "{app}\Xurify.Desktop.exe"; Tasks: desktopicon
[Run]
Filename: "{app}\Xurify.Desktop.exe"; Description: "Launch Xurify"; Flags: nowait postinstall skipifsilent
; App-owned data is intentionally not removed on uninstall.
