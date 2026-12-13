param([Parameter(Mandatory=$true)][string]$Version,[switch]$BootstrapperOnly)
$ErrorActionPreference='Stop'
Set-Location (Join-Path $PSScriptRoot '..')
& (Join-Path $PSScriptRoot 'restore-publish.ps1')
if($Version -notmatch '^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$'){throw 'Invalid version'}
$expected='EEE168C725A3FA6901B51B4BE4F14280679781CE'
if($env:XURIFY_WINDOWS_CERT_THUMBPRINT -ne $expected){throw 'Publisher thumbprint configuration mismatch'}
if(-not (Test-Path packaging/publisher.cer)){throw 'Reviewed public publisher certificate required'}
$public=[System.Security.Cryptography.X509Certificates.X509Certificate2]::new((Resolve-Path packaging/publisher.cer).Path)
if($public.Thumbprint -ne $expected -or (Get-FileHash packaging/publisher.cer -Algorithm SHA256).Hash -ne '3EE94D642181419EADFAE0D97B0E7CDC4BE6678541E81211EE221280B10814C3'){throw 'Public publisher certificate mismatch'}
if($public.NotAfter -lt (Get-Date) -or $public.NotBefore -gt (Get-Date)){throw 'Publisher certificate outside validity period'}
if(-not $env:WINDOWS_PFX_BASE64 -or -not $env:WINDOWS_PFX_PASSWORD){throw 'Missing owner-approved signing configuration'}
if(-not $BootstrapperOnly -and (-not $env:XURIFY_WINDOWS_OAUTH_CLIENT_ID -or -not $env:XURIFY_WINDOWS_OAUTH_CLIENT_SECRET)){throw 'Missing trusted OAuth build configuration'}
$generated='src/Xurify.Desktop/oauth.generated.json'
$pfx=Join-Path $env:RUNNER_TEMP ('xurify-'+[Guid]::NewGuid().ToString('N')+'.pfx')
$cert=$null
$verifier=Join-Path $env:RUNNER_TEMP ('xurify-verifier-'+[Guid]::NewGuid().ToString('N')+'.exe')
$storePath="Cert:\CurrentUser\My\$expected"
if(Test-Path $storePath){throw 'Unexpected pre-existing signing certificate'}
function Assert-Native { if($LASTEXITCODE -ne 0){throw 'Native tool failed'} }
try {
  if(-not $BootstrapperOnly){@{ClientId=$env:XURIFY_WINDOWS_OAUTH_CLIENT_ID;ClientSecret=$env:XURIFY_WINDOWS_OAUTH_CLIENT_SECRET}|ConvertTo-Json -Compress|Set-Content $generated -Encoding utf8NoBOM}
  [IO.File]::WriteAllBytes($pfx,[Convert]::FromBase64String($env:WINDOWS_PFX_BASE64))
  $password=ConvertTo-SecureString $env:WINDOWS_PFX_PASSWORD -AsPlainText -Force
  $certs=@(Import-PfxCertificate -FilePath $pfx -CertStoreLocation Cert:\CurrentUser\My -Password $password)
  $cert=$certs|Where-Object Thumbprint -eq $expected|Select-Object -First 1
  if($certs.Count -ne 1 -or -not $cert -or -not $cert.HasPrivateKey -or [Convert]::ToBase64String($cert.RawData) -cne [Convert]::ToBase64String($public.RawData)){throw 'Signing certificate mismatch'}
  $signtool=Get-ChildItem "${env:ProgramFiles(x86)}\Windows Kits\10\bin\*\x64\signtool.exe" | Sort-Object FullName -Descending | Select-Object -First 1
  if(-not $signtool){throw 'SignTool unavailable'}
  function Sign-File([string]$path){
    & $signtool.FullName sign /sha1 $expected /s My /fd SHA256 /tr http://timestamp.digicert.com /td SHA256 $path
    Assert-Native
    $full=(Resolve-Path $path).Path
    $diagnostic=Join-Path $env:RUNNER_TEMP ('xurify-trust-'+[Guid]::NewGuid().ToString('N')+'.txt')
    try{
      $check=Start-Process $verifier -ArgumentList @('--verify-signed',('"'+$full+'"'),('"'+$diagnostic+'"')) -PassThru -Wait
      if(Test-Path $diagnostic){Get-Content $diagnostic | Write-Output}
      $signature=Get-AuthenticodeSignature -LiteralPath $full
      Write-Output "PowerShell Authenticode Status=$($signature.Status); StatusMessage=$($signature.StatusMessage)"
      if($check.ExitCode -ne 0){throw 'Native executable digest, pinned signer or timestamp verification failed'}
      if($signature.Status -in @('HashMismatch','NotSigned')){throw 'PowerShell reported missing or modified signature'}
      # Other PowerShell statuses are diagnostics only: the native verifier must independently pass.
    }finally{Remove-Item $diagnostic -Force -ErrorAction SilentlyContinue}
  }
  if(-not $BootstrapperOnly){
    & dotnet publish src/Xurify.Desktop/Xurify.Desktop.csproj -c Release -r win-x64 --self-contained true --no-restore "-p:Version=$Version" -o out/desktop
    Assert-Native
  }
  & dotnet publish src/Xurify.Installer/Xurify.Installer.csproj -c Release -r win-x64 --self-contained true --no-restore '-p:PublishSingleFile=true' '-p:IncludeNativeLibrariesForSelfExtract=true' "-p:Version=$Version" -o out/installer
  Assert-Native
  $bootstrap='out/installer/Xurify-Windows-Installer.exe'
  Copy-Item $bootstrap $verifier
  if(-not $BootstrapperOnly){Sign-File 'out/desktop/Xurify.Desktop.exe'}
  Sign-File $bootstrap
  "$((Get-FileHash $bootstrap -Algorithm SHA256).Hash)  Xurify-Windows-Installer.exe"|Set-Content "$bootstrap.sha256" -Encoding ascii
  $rsa=[System.Security.Cryptography.X509Certificates.RSACertificateExtensions]::GetRSAPrivateKey($cert)
  $key=[System.Security.Cryptography.X509Certificates.RSACertificateExtensions]::GetRSAPublicKey($public)
  try{
    $stream=[IO.File]::OpenRead((Resolve-Path $bootstrap).Path)
    try{$detached=$rsa.SignData($stream,[System.Security.Cryptography.HashAlgorithmName]::SHA256,[System.Security.Cryptography.RSASignaturePadding]::Pkcs1);$stream.Position=0;if(-not $key.VerifyData($stream,$detached,[System.Security.Cryptography.HashAlgorithmName]::SHA256,[System.Security.Cryptography.RSASignaturePadding]::Pkcs1)){throw 'Bootstrapper signature verification failed'}}finally{$stream.Dispose()}
    [IO.File]::WriteAllBytes((Resolve-Path $bootstrap).Path+'.sig',$detached)
  }finally{$rsa.Dispose();$key.Dispose()}
  if($BootstrapperOnly){return}
  $compiler=Join-Path ${env:ProgramFiles(x86)} 'Inno Setup 6\ISCC.exe'
  & $compiler "/DAppVersion=$Version" "/DPublishDir=$(Join-Path (Get-Location) 'out\desktop')" packaging/Xurify.iss
  Assert-Native
  $setup="out/setup/Xurify-Windows-v$Version-x64-Setup.exe"
  Sign-File $setup
  $sha=(Get-FileHash $setup -Algorithm SHA256).Hash
  $manifest="out/setup/Xurify-Windows-v$Version-manifest.json"
  $payload=[ordered]@{Tag="windows-v$Version";Architecture='x64';FileName=(Split-Path $setup -Leaf);Size=(Get-Item $setup).Length;Sha256=$sha;DatabaseSchema=2}|ConvertTo-Json -Compress
  [IO.File]::WriteAllText((Join-Path (Get-Location) $manifest),$payload,[Text.UTF8Encoding]::new($false))
  $bytes=[IO.File]::ReadAllBytes((Join-Path (Get-Location) $manifest))
  $rsa=[System.Security.Cryptography.X509Certificates.RSACertificateExtensions]::GetRSAPrivateKey($cert)
  $key=[System.Security.Cryptography.X509Certificates.RSACertificateExtensions]::GetRSAPublicKey($public)
  try{
    $sig=$rsa.SignData($bytes,[System.Security.Cryptography.HashAlgorithmName]::SHA256,[System.Security.Cryptography.RSASignaturePadding]::Pkcs1)
    if(-not $key.VerifyData($bytes,$sig,[System.Security.Cryptography.HashAlgorithmName]::SHA256,[System.Security.Cryptography.RSASignaturePadding]::Pkcs1)){throw 'Manifest signature verification failed'}
    [IO.File]::WriteAllBytes((Join-Path (Get-Location) "out/setup/Xurify-Windows-v$Version-manifest.sig"),$sig)
  }finally{$rsa.Dispose();$key.Dispose()}
  "$sha  $(Split-Path $setup -Leaf)"|Set-Content "$setup.sha256" -Encoding ascii
}finally{
  Remove-Item $generated,$pfx,$verifier -Force -ErrorAction SilentlyContinue
  if($certs){foreach($c in $certs){Remove-Item ("Cert:\CurrentUser\My\"+$c.Thumbprint) -DeleteKey -Force -ErrorAction Stop}}
  if(Test-Path $storePath){Remove-Item $storePath -DeleteKey -Force}
  $public.Dispose()
}
