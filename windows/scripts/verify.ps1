$ErrorActionPreference = 'Stop'
Set-Location (Join-Path $PSScriptRoot '..')
function Invoke-Dotnet { & dotnet @args; if ($LASTEXITCODE -ne 0) { throw "dotnet failed: $($args[0])" } }
foreach ($p in Get-ChildItem src,tests -Recurse -Filter *.csproj) {
  $lock = Join-Path $p.DirectoryName packages.lock.json
  if (-not (Test-Path $lock)) { throw "Required NuGet lock missing: $($p.Name)" }
  git ls-files --error-unmatch -- $lock
  if ($LASTEXITCODE -ne 0) { throw 'Lockfile is not tracked' }
}
Invoke-Dotnet restore Xurify.Windows.slnx --locked-mode
Invoke-Dotnet build Xurify.Windows.slnx -c Release --no-restore
& (Join-Path $PSScriptRoot 'test-fixtures.ps1')
Invoke-Dotnet test tests/Xurify.Tests/Xurify.Tests.csproj -c Release --no-build --no-restore --filter 'FullyQualifiedName!~AuthenticodeFixture' --logger 'trx;LogFileName=windows.trx'
& (Join-Path $PSScriptRoot 'test-authenticode.ps1')
$report = & dotnet list Xurify.Windows.slnx package --no-restore --vulnerable --include-transitive --format json
if ($LASTEXITCODE -ne 0) { throw 'Dependency advisory query failed' }
$report | Write-Output
$parsed = ($report -join "`n") | ConvertFrom-Json
if (-not $parsed.projects) { throw 'Incomplete dependency audit' }
foreach ($project in $parsed.projects) {
  foreach ($framework in $project.frameworks) {
    foreach ($package in @($framework.topLevelPackages) + @($framework.transitivePackages)) {
      foreach ($v in $package.vulnerabilities) { if ($v.severity -in @('High','Critical')) { throw "Unacceptable dependency advisory: $($package.id)" } }
    }
  }
}
git diff --exit-code -- '**/packages.lock.json'
if ($LASTEXITCODE -ne 0) { throw 'Lockfile drift' }
