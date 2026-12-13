param([string]$Version='1.0.0')
$ErrorActionPreference='Stop'
if($Version -notmatch '^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$'){throw 'Invalid version'}
Set-Location (Join-Path $PSScriptRoot '..')
& (Join-Path $PSScriptRoot 'restore-publish.ps1')
function Invoke-Dotnet { & dotnet @args; if ($LASTEXITCODE -ne 0) { throw "dotnet failed: $($args[0])" } }
Invoke-Dotnet publish src/Xurify.Desktop/Xurify.Desktop.csproj -c Release -r win-x64 --self-contained true --no-restore "-p:Version=$Version" -o out/desktop
Invoke-Dotnet publish src/Xurify.Installer/Xurify.Installer.csproj -c Release -r win-x64 --self-contained true --no-restore '-p:PublishSingleFile=true' '-p:IncludeNativeLibrariesForSelfExtract=true' "-p:Version=$Version" -o out/installer
$compiler=Join-Path ${env:ProgramFiles(x86)} 'Inno Setup 6\ISCC.exe'
if(-not (Test-Path $compiler)){throw 'Inno Setup compiler not installed.'}
& $compiler "/DAppVersion=$Version" "/DPublishDir=$(Join-Path (Get-Location) 'out\desktop')" packaging/Xurify.iss
if($LASTEXITCODE -ne 0){throw 'Inno Setup failed.'}
