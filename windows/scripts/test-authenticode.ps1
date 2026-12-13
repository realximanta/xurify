$ErrorActionPreference='Stop'
Set-Location (Join-Path $PSScriptRoot '..')
$dir=Join-Path ([IO.Path]::GetTempPath()) ('xurify-authenticode-'+[Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Force $dir|Out-Null
$cert=$null
try{
  $cert=New-SelfSignedCertificate -Type CodeSigningCert -Subject ('CN=Xurify disposable CI '+[Guid]::NewGuid().ToString('N')) -CertStoreLocation Cert:\CurrentUser\My -KeyAlgorithm RSA -KeyLength 2048 -HashAlgorithm SHA256 -NotAfter (Get-Date).AddDays(1)
  $source=Get-ChildItem src/Xurify.Installer/bin/Release -Recurse -Filter Xurify-Windows-Installer.exe | Select-Object -First 1
  if(-not $source){throw 'Missing synthetic executable'}
  $signed=Join-Path $dir 'fixture.exe'
  Copy-Item $source.FullName $signed
  $signtool=Get-ChildItem "${env:ProgramFiles(x86)}\Windows Kits\10\bin\*\x64\signtool.exe"|Sort-Object FullName -Descending|Select-Object -First 1
  & $signtool.FullName sign /sha1 $cert.Thumbprint /s My /fd SHA256 /tr http://timestamp.digicert.com /td SHA256 $signed
  if($LASTEXITCODE -ne 0){throw 'Disposable fixture signing failed'}
  $status=Get-AuthenticodeSignature -LiteralPath $signed
  Write-Output "Disposable timestamped fixture: Status=$($status.Status); StatusMessage=$($status.StatusMessage)"
  $untimed=Join-Path $dir 'untimed.exe'
  Copy-Item $source.FullName $untimed
  & $signtool.FullName sign /sha1 $cert.Thumbprint /s My /fd SHA256 $untimed
  if($LASTEXITCODE -ne 0){throw 'Untimestamped fixture signing failed'}
  $env:XURIFY_TEST_UNTIMED=$untimed
  $env:XURIFY_TEST_UNSIGNED=$source.FullName
  $cer=Join-Path $dir 'fixture.cer';Export-Certificate -Cert $cert -FilePath $cer|Out-Null
  $env:XURIFY_TEST_SIGNED=$signed;$env:XURIFY_TEST_CERT=$cer
  & dotnet test tests/Xurify.Tests/Xurify.Tests.csproj -c Release --no-build --no-restore --filter FullyQualifiedName~AuthenticodeFixture --logger 'trx;LogFileName=authenticode.trx'
  if($LASTEXITCODE -ne 0){throw 'Authenticode integrity tests failed'}
}finally{
  Remove-Item Env:XURIFY_TEST_SIGNED,Env:XURIFY_TEST_CERT,Env:XURIFY_TEST_UNTIMED,Env:XURIFY_TEST_UNSIGNED -ErrorAction SilentlyContinue
  if($cert){Remove-Item ("Cert:\CurrentUser\My\"+$cert.Thumbprint) -DeleteKey -Force -ErrorAction Stop}
  Remove-Item $dir -Recurse -Force -ErrorAction SilentlyContinue
}
