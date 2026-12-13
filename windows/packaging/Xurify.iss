#ifndef AppVersion
  #define AppVersion "1.0.0"
#endif
#ifndef SupportedSchema
  #define SupportedSchema "2"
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
ArchitecturesAllowed=x64os
ArchitecturesInstallIn64BitMode=x64os
MinVersion=10.0.19045
OutputDir=..\out\setup
OutputBaseFilename=Xurify-Windows-v{#AppVersion}-x64-Setup
Compression=lzma2
SolidCompression=yes
WizardStyle=modern
SetupIconFile=Xurify.ico
WizardImageFile=wizard.bmp
WizardSmallImageFile=wizard-small.bmp
AppMutex=Local\Xurify.Desktop.v1
CloseApplications=yes
RestartApplications=no
UninstallDisplayIcon={app}\Xurify.Desktop.exe
[Tasks]
Name: desktopicon; Description: "Create a desktop shortcut"; GroupDescription: "Additional shortcuts:"; Flags: unchecked
[Files]
Source: "..\out\installer\Xurify-Windows-Installer.exe"; Flags: dontcopy
Source: "{#PublishDir}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs
[Icons]
Name: "{group}\Xurify"; Filename: "{app}\Xurify.Desktop.exe"; IconFilename: "{app}\Xurify.Desktop.exe"
Name: "{autodesktop}\Xurify"; Filename: "{app}\Xurify.Desktop.exe"; IconFilename: "{app}\Xurify.Desktop.exe"; Tasks: desktopicon
[Run]
Filename: "{app}\Xurify.Desktop.exe"; Description: "Launch Xurify"; Flags: nowait postinstall skipifsilent
; App-owned data is intentionally not removed on uninstall.

[Code]
function InitializeSetup(): Boolean;
var
  ExitCode: Integer;
begin
  Result := False;
  try
    ExtractTemporaryFile('Xurify-Windows-Installer.exe');
    if not Exec(ExpandConstant('{tmp}\Xurify-Windows-Installer.exe'),
      '--check-install {#AppVersion} {#SupportedSchema}', '', SW_HIDE, ewWaitUntilTerminated, ExitCode) then
    begin
      SuppressibleMsgBox('Could not verify the existing installation. Setup is blocked.', mbError, MB_OK, IDOK);
      exit;
    end;
    if ExitCode <> 0 then
    begin
      SuppressibleMsgBox('Close Xurify or resolve the incompatible installed version/database. No data has been changed.', mbError, MB_OK, IDOK);
      exit;
    end;
    Result := True;
  except
    SuppressibleMsgBox('Installation compatibility could not be verified. Setup is blocked.', mbError, MB_OK, IDOK);
  end;
end;

procedure CurUninstallStepChanged(CurUninstallStep: TUninstallStep);
begin
  if CurUninstallStep = usUninstall then
    RegDeleteValue(HKCU, 'Software\Microsoft\Windows\CurrentVersion\Run', 'Xurify');
end;
