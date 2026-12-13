$ErrorActionPreference='Stop'
Set-Location (Join-Path $PSScriptRoot '..')
New-Item -ItemType Directory -Force out/screenshots | Out-Null
foreach($item in @(@('out/desktop/Xurify.Desktop.exe','desktop.png'),@('out/installer/Xurify-Windows-Installer.exe','installer.png'))){
  $png=Join-Path (Get-Location) ('out/screenshots/'+$item[1])
  $p=Start-Process (Resolve-Path $item[0]) -ArgumentList @('--smoke',('"' + $png + '"')) -PassThru
  if(-not $p.WaitForExit(30000)){Stop-Process -Id $p.Id -Force;throw 'UI smoke timeout'}
  if($p.ExitCode -ne 0 -or -not (Test-Path $png)){throw 'UI smoke failed'}
  $signature=[IO.File]::ReadAllBytes($png)[0..7]
  if([Convert]::ToHexString($signature) -ne '89504E470D0A1A0A'){throw 'Invalid screenshot'}
}
$dir=Join-Path $env:RUNNER_TEMP 'Xurify-install-smoke'
$marker=Join-Path $env:LOCALAPPDATA 'Xurify\Windows\ci-preserve-marker'
New-Item -ItemType Directory -Force (Split-Path $marker) | Out-Null
Set-Content $marker 'synthetic test marker'
$setup=Resolve-Path out/setup/Xurify-Windows-v1.0.0-x64-Setup.exe
$p=Start-Process $setup -ArgumentList @('/VERYSILENT','/SUPPRESSMSGBOXES','/NORESTART',('/DIR="'+$dir+'"')) -PassThru -Wait
if($p.ExitCode -ne 0 -or -not (Test-Path "$dir\Xurify.Desktop.exe")){throw 'Installation smoke failed'}
$p=Start-Process "$dir\unins000.exe" -ArgumentList @('/VERYSILENT','/SUPPRESSMSGBOXES','/NORESTART') -PassThru -Wait
if($p.ExitCode -ne 0 -or (Test-Path "$dir\Xurify.Desktop.exe") -or -not (Test-Path $marker)){throw 'Uninstall or data-preservation smoke failed'}
Remove-Item $marker
