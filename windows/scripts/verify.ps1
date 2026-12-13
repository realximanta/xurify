param([switch]$AllowInitialLockGeneration)
$ErrorActionPreference = 'Stop'
Set-Location (Join-Path $PSScriptRoot '..')
function Invoke-Dotnet { & dotnet @args; if ($LASTEXITCODE -ne 0) { throw "dotnet failed: $($args[0])" } }
$projects = @(Get-ChildItem src,tests -Recurse -Filter *.csproj)
$missing = @($projects | Where-Object { -not (Test-Path (Join-Path $_.DirectoryName 'packages.lock.json')) })
if ($missing.Count -gt 0) {
  if (-not $AllowInitialLockGeneration) { throw 'Tracked package lockfiles required.' }
  Invoke-Dotnet restore Xurify.Windows.slnx -r win-x64 --use-lock-file '-p:SelfContained=true'
}
Invoke-Dotnet restore Xurify.Windows.slnx -r win-x64 --locked-mode '-p:SelfContained=true'
Invoke-Dotnet build Xurify.Windows.slnx -c Release --no-restore -r win-x64 '-p:SelfContained=true'
Invoke-Dotnet test tests/Xurify.Tests/Xurify.Tests.csproj -c Release --no-build --no-restore -r win-x64 --logger 'trx;LogFileName=windows.trx'
Invoke-Dotnet list Xurify.Windows.slnx package --no-restore --vulnerable --include-transitive --format json
