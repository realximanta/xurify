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
$experience=Join-Path (Get-Location) 'out/screenshots'
$p=Start-Process (Resolve-Path out/desktop/Xurify.Desktop.exe) -ArgumentList @('--experience-smoke',('"'+$experience+'"')) -PassThru
if(-not $p.WaitForExit(180000)){Stop-Process -Id $p.Id -Force;throw 'Experience smoke timeout'}
if($p.ExitCode -ne 0){if(Test-Path out/screenshots/failure.txt){Get-Content out/screenshots/failure.txt};throw 'Running WPF experience acceptance failed'}
foreach($name in @('onboarding','connected','folder-selector','all-songs','active-playback','albums','playlist-detail','home','settings','maximized','compact')){
  $path="out/screenshots/$name.png"
  if(-not (Test-Path $path) -or [Convert]::ToHexString([IO.File]::ReadAllBytes((Resolve-Path $path).Path)[0..7]) -ne '89504E470D0A1A0A'){throw "Missing or invalid experience capture: $name"}
}
Get-Content out/screenshots/experience-results.json
# Verify the checked-in ICO contains all required representations.
$ico=[IO.File]::ReadAllBytes((Resolve-Path packaging/Xurify.ico))
$count=[BitConverter]::ToUInt16($ico,4)
if($count -ne 7){throw 'Wrong icon representation count'}
$sizes=for($i=0;$i -lt $count;$i++){if($ico[6+16*$i] -eq 0){256}else{[int]$ico[6+16*$i]}}
if(($sizes -join ',') -ne '16,24,32,48,64,128,256'){throw 'Incorrect icon sizes'}
# The noninteractive hosted runner may not support capture of a separate native installer HWND.
# Record an explicit result rather than substituting a mock image.
& (Join-Path $PSScriptRoot 'capture-setup.ps1') -Setup (Resolve-Path out/setup/Xurify-Windows-v1.0.0-x64-Setup.exe).Path -Destination (Join-Path $experience 'direct-setup.png')
$dir=Join-Path $env:RUNNER_TEMP 'Xurify-install-smoke'
$marker=Join-Path $env:LOCALAPPDATA 'Xurify\Windows\ci-preserve-marker'
New-Item -ItemType Directory -Force (Split-Path $marker) | Out-Null
Set-Content $marker 'synthetic test marker'
$setup=Resolve-Path out/setup/Xurify-Windows-v1.0.0-x64-Setup.exe
$db=Join-Path (Split-Path $marker) 'library.db'
& python -c 'import sqlite3,sys; db=sqlite3.connect(sys.argv[1]); db.execute("PRAGMA user_version=1"); db.commit(); db.close()' $db
if($LASTEXITCODE -ne 0){throw 'Could not create isolated schema fixture'}
function Run-Setup([string]$exe){
  $p=Start-Process $exe -ArgumentList @('/VERYSILENT','/SUPPRESSMSGBOXES','/NORESTART',('/DIR="'+$dir+'"')) -PassThru
  if(-not $p.WaitForExit(180000)){Stop-Process -Id $p.Id -Force;throw 'Setup smoke timeout'}
  return $p
}
$p=Run-Setup $setup.Path
if($p.ExitCode -ne 0 -or -not (Test-Path "$dir\Xurify.Desktop.exe")){throw 'Installation smoke failed'}
& python -c 'import sqlite3,sys; db=sqlite3.connect(sys.argv[1]); db.execute("PRAGMA user_version=2"); db.commit(); db.close()' $db
if($LASTEXITCODE -ne 0){throw 'Could not advance isolated schema fixture'}
$compiler=Join-Path ${env:ProgramFiles(x86)} 'Inno Setup 6\ISCC.exe'
foreach($case in @(@('0.9.9','1'),@('1.0.1','2'))){
  & $compiler "/DAppVersion=$($case[0])" "/DSupportedSchema=$($case[1])" "/DPublishDir=$(Join-Path (Get-Location) 'out\desktop')" packaging/Xurify.iss
  if($LASTEXITCODE -ne 0){throw 'Versioned smoke package build failed'}
}
$old=(Resolve-Path out/setup/Xurify-Windows-v0.9.9-x64-Setup.exe).Path
$new=(Resolve-Path out/setup/Xurify-Windows-v1.0.1-x64-Setup.exe).Path
if((Run-Setup $old).ExitCode -eq 0){throw 'Direct downgrade unexpectedly succeeded'}
if((Run-Setup $new).ExitCode -ne 0 -or -not (Test-Path $marker)){throw 'Upgrade or preservation failed'}
$p=Start-Process "$dir\unins000.exe" -ArgumentList @('/VERYSILENT','/SUPPRESSMSGBOXES','/NORESTART') -PassThru -Wait
if($p.ExitCode -ne 0 -or (Test-Path "$dir\Xurify.Desktop.exe") -or -not (Test-Path $marker)){throw 'Uninstall or data-preservation smoke failed'}
if((Run-Setup $old).ExitCode -eq 0){throw 'Incompatible schema after uninstall unexpectedly accepted'}
if(-not (Test-Path $db)){throw 'Database was removed by setup'}
$actual=& python -c 'import sqlite3,sys; db=sqlite3.connect(sys.argv[1]); print(db.execute("PRAGMA user_version").fetchone()[0])' $db
if($LASTEXITCODE -ne 0 -or $actual.Trim() -ne '2'){throw 'Database schema not preserved'}
New-Item -ItemType Directory -Force out/evidence|Out-Null
@{initialInstall='passed';directDowngrade='blocked';upgrade='passed';uninstall='passed';schemaDowngradeAfterUninstall='blocked';dataPreservation='passed'}|ConvertTo-Json|Set-Content out/evidence/installation-results.json
Remove-Item $marker,$db
