$ErrorActionPreference='Stop'
Set-Location (Join-Path $PSScriptRoot '..')
foreach($project in @('src/Xurify.Desktop/Xurify.Desktop.csproj','src/Xurify.Installer/Xurify.Installer.csproj')){
  & dotnet restore $project -r win-x64 --locked-mode '-p:SelfContained=true'
  if($LASTEXITCODE -ne 0){throw 'Application publish restore failed'}
}
