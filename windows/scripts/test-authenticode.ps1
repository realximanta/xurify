param([switch]$PublishedPackages)
$ErrorActionPreference='Stop'
. (Join-Path $PSScriptRoot 'authenticode-diagnostics.ps1')
Set-Location (Join-Path $PSScriptRoot '..')
$dir=Join-Path ([IO.Path]::GetTempPath()) ('xurify-authenticode-'+[Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Force $dir|Out-Null
$cert=$null
try{
  $cert=New-SelfSignedCertificate -Type CodeSigningCert -Subject ('CN=Xurify disposable CI '+[Guid]::NewGuid().ToString('N')) -CertStoreLocation Cert:\CurrentUser\My -KeyAlgorithm RSA -KeyLength 3072 -HashAlgorithm SHA256 -NotAfter (Get-Date).AddDays(1)
  $source=Get-ChildItem src/Xurify.Installer/bin/Release -Recurse -Filter Xurify-Windows-Installer.exe | Select-Object -First 1
  if(-not $source){throw 'Missing synthetic executable'}
  $signed=Join-Path $dir 'fixture.exe'
  Copy-Item $source.FullName $signed
  $signtool=Get-ChildItem "${env:ProgramFiles(x86)}\Windows Kits\10\bin\*\x64\signtool.exe"|Sort-Object FullName -Descending|Select-Object -First 1
  $untimestamped=Join-Path $dir 'untimestamped.exe'
  Copy-Item $source.FullName $untimestamped
  & $signtool.FullName sign /sha1 $cert.Thumbprint /s My /fd SHA256 $untimestamped
  if($LASTEXITCODE -ne 0){throw 'Untimestamped fixture signing failed'}
  & $signtool.FullName sign /sha1 $cert.Thumbprint /s My /fd SHA256 /tr http://timestamp.digicert.com /td SHA256 $signed
  if($LASTEXITCODE -ne 0){throw 'Disposable fixture signing failed'}
  Write-AuthenticodeDiagnostics $signed
  $env:XURIFY_TEST_UNTIMESTAMPED=$untimestamped
  $env:XURIFY_TEST_UNSIGNED=$source.FullName
  $cer=Join-Path $dir 'fixture.cer';Export-Certificate -Cert $cert -FilePath $cer|Out-Null
  $env:XURIFY_TEST_SIGNED=$signed;$env:XURIFY_TEST_CERT=$cer
  & dotnet test tests/Xurify.Tests/Xurify.Tests.csproj -c Release --no-build --no-restore --filter FullyQualifiedName~AuthenticodeFixture --logger 'trx;LogFileName=authenticode.trx' --logger 'console;verbosity=detailed'
  if($LASTEXITCODE -ne 0){throw 'Authenticode integrity tests failed'}
  if($PublishedPackages){
    $packages=@(
      @{Name='desktop';Path='out/desktop/Xurify.Desktop.exe'},
      @{Name='bootstrapper';Path='out/installer/Xurify-Windows-Installer.exe'},
      @{Name='setup';Path='out/setup/Xurify-Windows-v1.0.0-x64-Setup.exe'}
    )
    foreach($package in $packages){
      if(-not (Test-Path $package.Path)){throw "Missing published fixture: $($package.Name)"}
      $copy=Join-Path $dir ($package.Name+'.exe')
      Copy-Item $package.Path $copy
      & $signtool.FullName sign /sha1 $cert.Thumbprint /s My /fd SHA256 /tr http://timestamp.digicert.com /td SHA256 $copy
      if($LASTEXITCODE -ne 0){throw "Published fixture signing failed: $($package.Name)"}
      Write-Host "Verifying published fixture: $($package.Name)"
      Write-AuthenticodeDiagnostics $copy
      $env:XURIFY_TEST_SIGNED=$copy
      & dotnet test tests/Xurify.Tests/Xurify.Tests.csproj -c Release --no-build --no-restore --filter 'FullyQualifiedName=Xurify.Tests.IntegrationTests.AuthenticodeFixture' --logger "trx;LogFileName=authenticode-$($package.Name).trx" --logger 'console;verbosity=detailed'
      if($LASTEXITCODE -ne 0){throw "Published fixture verification failed: $($package.Name)"}
    }
  }
}finally{
  Remove-Item Env:XURIFY_TEST_SIGNED,Env:XURIFY_TEST_CERT,Env:XURIFY_TEST_UNTIMESTAMPED,Env:XURIFY_TEST_UNSIGNED -ErrorAction SilentlyContinue
  if($cert){Remove-Item ("Cert:\CurrentUser\My\"+$cert.Thumbprint) -DeleteKey -Force -ErrorAction Stop}
  Remove-Item $dir -Recurse -Force -ErrorAction SilentlyContinue
}
