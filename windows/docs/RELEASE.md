# Windows release gate and owner steps (no signing authorization)
The public certificate has been provided and independently verified. Do not regenerate it or disclose private material.

## Required protected GitHub environments
Repository Settings > Environments: create `windows-internal-signing` (selected branch main only), `windows-release-signing` (selected tag pattern windows-v* only), and `windows-bootstrapper-signing` (selected tag pattern installer-v* only). Require your approval before deployment; prevent unreviewed branches and tags from deploying; protect main and tag creation with rulesets. Limit repository write access. Do not configure signing on an arbitrary feature branch.

In each environment, add the existing values from your securely retained local originals under **new environment-only names**:
- WINDOWS_ENV_PFX_BASE64
- WINDOWS_ENV_PFX_PASSWORD
- XURIFY_WINDOWS_ENV_OAUTH_CLIENT_SECRET (internal and Windows release environments only; bootstrapper never needs OAuth).
The new names are deliberately not the prior repository secret names. After copying them, delete the Windows-only repository-level secrets WINDOWS_PFX_BASE64, WINDOWS_PFX_PASSWORD, XURIFY_WINDOWS_OAUTH_CLIENT_SECRET. Do not delete or touch the Android signing secrets. Existing nonsecret repository variables XURIFY_WINDOWS_OAUTH_CLIENT_ID and XURIFY_WINDOWS_CERT_THUMBPRINT stay unchanged. GitHub cannot reveal stored secret values; use your original files/password. Do not paste them into chat. Repository secrets remain accessible to same-repository unreviewed workflows until removed; workflow conditions are not a substitute for secret isolation.

## Release approval and verification
1. Confirm exact-head Windows CI and Android regression CI, inspect actual screenshots and decoder evidence, and complete the remaining implementation/physical acceptance checks before approving a release. Leave all approval variables unset until authorization.
2. For an internal, exact-head candidate, follow the instructions below. A successful unsigned CI run is **not** a signed installer, and a signed internal candidate is **not** a published release.
3. For approved Windows production release only, set XURIFY_WINDOWS_RELEASE_APPROVED_TAG=windows-v1.0.0; push the exact reviewed main tag. The workflow verifies version/history, runs tests, signs, verifies and publishes the four versioned setup assets only. Clear approval.
4. Separately authorize bootstrapper tag installer-v1.0.0 with XURIFY_WINDOWS_BOOTSTRAPPER_APPROVED_TAG, after independent bootstrapper acceptance. The bootstrapper release produces the signed EXE, SHA-256 and detached RSA signature over exact executable bytes. Never create an empty release or overwrite existing releases. All Windows/installer releases use --latest=false. Do not create tags or approval variables without owner authorization.

## Internal candidate: skipped is not failed, and green is not signed

1. Open [Windows internal signed installer](https://github.com/realximanta/xurify/actions/workflows/windows-internal.yml) and inspect both jobs. In [run 49152247154](https://github.com/realximanta/xurify/actions/runs/49152247154) and [run 49152356838](https://github.com/realximanta/xurify/actions/runs/49152356838), **verify** and **sign** were both skipped. No signing step ran and no installer was produced. That pattern points to the workflow's branch/SHA gate, not a bad certificate, SDK, or installer script. The run alone does not tell you which value was missing or different. If **verify** failed instead, inspect its first failing step; if **sign** is waiting, check the protected environment review.
2. Review the proposed commit on `main`, copy its full 40-character SHA from [main history](https://github.com/realximanta/xurify/commits/main/), and check CI for **that** source. First obtain explicit owner approval for that SHA **and** for uploading the output to this public repository's Actions artifacts. One-day retention and an “internal” filename do not restrict a download to the owner. Do not use this workflow for owner-only delivery.
3. Once authorized, go to **Settings → Secrets and variables → Actions → Variables** and set the **repository variable** `XURIFY_WINDOWS_INTERNAL_APPROVED_SHA` to that SHA. Open the workflow, choose **Run workflow**, select branch **main**, and paste the identical full SHA in **Exact reviewed main commit SHA**. The [workflow](../../.github/workflows/windows-internal.yml) requires the input and repository variable to equal the actual run's `github.sha` on `refs/heads/main`. An environment variable of that name cannot open the first job. If main advanced, stop, review the new SHA, and obtain fresh approval rather than reusing the old one.
4. After **verify** passes, confirm the run and SHA in **Review deployments** and authorize `windows-internal-signing` only for the approved build. After the run, clear the repository approval variable, including if the run failed or was cancelled. Neither a tag nor a public release is needed.
5. On success, download **windows-internal-signed** from the run summary. For this candidate use the **versioned direct installer** (currently `Xurify-Windows-v1.0.0-x64-Setup.exe`), not `Xurify-Windows-Installer.exe`. The latter is a bootstrapper for the *published* Windows release catalog; an empty catalog before the first Windows release is expected. No new artifact means no new installer. See [physical acceptance](TESTING.md#physical-windows-10-acceptance).

### Identify the build you actually have

Record the full run SHA, run URL, artifact name, exact setup filename, and its SHA-256. A later build can reuse the same 1.0.0 filename; the name alone is not provenance. In PowerShell, from the extracted directory containing the setup and its matching checksum:

```powershell
$setup = Get-Item '.\Xurify-Windows-v1.0.0-x64-Setup.exe'
$expected = ((Get-Content -LiteralPath ($setup.FullName + '.sha256') -Raw).Trim() -split '\s+')[0]
$actual = (Get-FileHash -LiteralPath $setup.FullName -Algorithm SHA256).Hash
if ($expected -notmatch '^[0-9A-Fa-f]{64}$' -or $actual -ne $expected) { throw 'Setup checksum mismatch; do not run.' }
$actual
```

This detects a wrong or damaged file, not a forged file accompanied by its own checksum. Use the trusted run, successful signing evidence for the exact binary, and the publisher policy below. Stop on signer/pin/timestamp discrepancies; do not import a root or disable security warnings to make a test pass.

## Publisher pin and trust
DER SHA-1 EEE168C725A3FA6901B51B4BE4F14280679781CE; SHA-256 3EE94D642181419EADFAE0D97B0E7CDC4BE6678541E81211EE221280B10814C3; RSA 3072, CN=Xurify, code signing EKU, expiry 2029-12-13 08:34:56 UTC. No trust-store root import. Windows may display SmartScreen warnings. The installer and signing script independently verify the PE Authenticode policy/digest via Windows WinVerifyTrust and exact signer pin. The signed manifest uses RSA SHA-256 PKCS#1 v1.5 over original JSON bytes and exact size/hash, separate from chain trust. The direct setup invokes a native guard that reads SQLite user_version, installed version and app mutex. No silent downgrade or automatic data deletion.
Verify bootstrapper detached signature from reviewed public CER (PowerShell 7):
    $cert=[System.Security.Cryptography.X509Certificates.X509Certificate2]::new((Resolve-Path 'publisher.cer').Path)
    $rsa=[System.Security.Cryptography.X509Certificates.RSACertificateExtensions]::GetRSAPublicKey($cert)
    $stream=[IO.File]::OpenRead((Resolve-Path 'Xurify-Windows-Installer.exe').Path)
    try { $rsa.VerifyData($stream,[IO.File]::ReadAllBytes((Resolve-Path 'Xurify-Windows-Installer.exe.sig').Path),[System.Security.Cryptography.HashAlgorithmName]::SHA256,[System.Security.Cryptography.RSASignaturePadding]::Pkcs1) } finally { $stream.Dispose();$rsa.Dispose();$cert.Dispose() }
First independently compare the public CER SHA-256 with the pinned fingerprint above. A checksum alone is not publisher authentication. Rotation requires a reviewed bootstrapper with a new explicitly approved pin and independent distribution/verification before expiry; old bootstrappers reject new keys and expired pins. No automatic trust-on-first-use.

Physical test: Windows 10 Pro build 19045 x64, ordinary user, both real Google accounts; test actual playback/seek, system media keys, tray, sync and account switching/removal, persisted jobs and queue, Unicode, download corruption, direct setup upgrade/downgrade, data-preserving uninstall. Hosted Windows Server 2022 does not establish Windows 10 support.

### Authenticode diagnostic policy
The PowerShell signature status and StatusMessage are diagnostic only; UnknownError is never a success criterion. The native verifier logs the actual WinVerifyTrust HRESULT, requires zero or the exact pinned self-signed publisher's CERT_E_UNTRUSTEDROOT (0x800B0109), and independently validates RFC 3161 SHA-256 timestamp signature/imprint, publisher validity at timestamp and current time, and TSA EKU/system chain with revocation checks. No custom root store or root installation. SignTool retains /tr http://timestamp.digicert.com /td SHA256; any verification failure blocks packaging.
