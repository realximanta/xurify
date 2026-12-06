# GitHub, signing and releases

Repository: https://github.com/realximanta/xurify. It is public at handoff; intended audience two users. Public source and GitHub releases are publicly accessible, so don't publish signed APK unless owner accepts that distinction. Private repo requires authenticated download; never put PAT in APK. The repo visibility is the owner's decision.

## 1. Local tools and signing
Install Android Studio stable, required SDK tools and JDK matching AGP (JDK 17 proposed; verify at scaffold). Use checked-in Gradle wrapper and version catalog. Owner indicated a release keystore may already exist: DO NOT replace or regenerate it without checking. Back up encrypted offline, never commit.
If and only if no key exists, run in terminal outside repository:
    keytool -genkeypair -v -keystore xurify-release.jks -alias xurify -keyalg RSA -keysize 3072 -validity 10000
Inspect actual key:
    keytool -list -v -keystore xurify-release.jks -alias xurify
Use SHA-1 for Android OAuth release client; SHA-256 certificate fingerprint for verification. Debug key via ./gradlew signingReport after scaffold (Windows gradlew.bat signingReport).
Local signing: ignored keystore.properties with storeFile, storePassword, keyAlias, keyPassword; or env variables below. local.properties holds sdk.dir. Never put secrets in gradle.properties, source, README or build logs.

## 2. GitHub secrets
Settings > Secrets and variables > Actions > New repository secret:
- KEYSTORE_BASE64: base64 encoded release JKS bytes (not encryption).
- KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD: actual values.
PowerShell: [Convert]::ToBase64String([IO.File]::ReadAllBytes((Resolve-Path 'xurify-release.jks'))) | Set-Clipboard
Linux: base64 -w0 xurify-release.jks ; macOS: base64 < xurify-release.jks | tr -d '\n'
Paste privately; clear clipboard. No Google credentials or PAT required. Optional app name/application ID are source constants, not secrets. Build env: VERSION_NAME, VERSION_CODE, KEYSTORE_PATH (temporary runner path) and above passwords; fail release when missing rather than silently debug signing.
Ignore local.properties, keystore.properties, *.jks, *.keystore, *.p12, .env*, .gradle/, **/build/, .idea/, private fixtures. Keep example file with empty placeholders only.

## 3. CI and owner approval
.github/workflows/android-ci.yml: push main, PR; contents:read; checkout, setup compatible Java/SDK/Gradle, wrapper validation, ./gradlew --no-daemon :app:lintDebug :app:testDebugUnitTest :app:assembleDebug. No release secrets on PR; upload debug artifact if useful. Pin trusted action versions/SHAs; cache Gradle; don't cache secrets.
.github/workflows/release.yml: push tags v*; validate exact stable semver vMAJOR.MINOR.PATCH (no leading zeros, minor/patch 0..99, major 1..209999 and total versionCode <= 2100000000); versionName stripped v, versionCode major*10000+minor*100+patch. Ensure monotonic code relative to prior release; reject tag not from reviewed main; use checkout exact tag commit. Read permissions except publish job contents:write; serialize by tag; prevent duplicate overwrite. Run tests/lint, decode key into RUNNER_TEMP with restrictive permissions, sign assembleRelease via Gradle env, apksigner verify --print-certs APK, confirm release package/version/cert, compute sha256sum, clean temporary key in always step. Publish GitHub release using built-in GITHUB_TOKEN (gh release create with explicit tag, notes and assets). No external token or backend.
The workflow also requires the non-secret repository Actions variable `XURIFY_RELEASE_APPROVED_TAG` to equal the exact tag. Leave it unset until the owner confirms release acceptance on both devices, including real OAuth, sync, and playback. Set it only for the approved tag and clear it after the release. There is no approval variable or signing key in source.

Artifacts Xurify-v1.0.1.apk and Xurify-v1.0.1.apk.sha256; universal APK initially. Only the verified APK and checksum are uploaded. Do not tag until tests and device acceptance pass. Commands from repo root:
    git tag -a v1.0.1 -m "Xurify v1.0.1"
    git push origin v1.0.1
Check Actions run, release assets and verify checksum before installation. Same package and signing cert across releases. Never force-move a published tag; fix with new patch version.
 
## 4. Install/update
Install from trusted GitHub release after checking SHA-256, allow installation from chosen source only as needed. Use Android system package installer, not silent install. Test upgrade retains Room data and preferences. App update checker opt-in/manual GET /repos/realximanta/xurify/releases/latest, compare validated version code, open official release page; no private repo token. Respect API rate limit and failures. No Play Console required for this distribution model; check current Android sideloading/developer verification rules for actual devices before release.

## 5. Internal production-certificate test (M3 review)
After reviewing and merging the M3 PR, configure GitHub environment `internal-signing` with required reviewers and main-only deployment branch protection where available. Set the separate repository Actions variable `XURIFY_INTERNAL_SIGNING_APPROVED` to the exact reviewed full main commit SHA only when you intend to build the test. Actions > Internal production-signed APK > Run workflow > main. The workflow runs lint/tests before loading the existing four secrets, signs and verifies the APK, and uploads only APK + checksum as a one-day Actions artifact. It never creates or modifies a tag/release; it has contents:read. Clear the approval variable after use. Version 0.3.0-internal (code 300) is deliberately below intended v1.0.1 (10001). A public repository does not provide private artifact distribution; anyone with eligible read access may download an artifact. Do not enable if that is unacceptable. Verify SHA-1 against the registered OAuth client privately before installing.
The pre-existing v1.0.0 tag/release is premature and has zero APK assets. Its signing workflow failed validation before accessing secrets. Leave both unchanged pending owner decision; do not rerun with the release approval variable or delete/move either.

## 6. M6 signing and acceptance gate (not authorized)
The first functional target is **v1.0.1**, Android version code **10001**. v1.0.0 is historical, has no APK and must never be reused or moved. The tag workflow now requires the exact main tip at validation, an approved new tag, monotonically increasing code, one signer, the matching keystore SHA-256 certificate, registered OAuth SHA-1, package/version/non-debuggable checks and checksum verification. Both signing workflows require the separate non-secret Actions variable `XURIFY_OAUTH_CERT_SHA1`: the owner must copy the existing Android OAuth client's SHA-1 from Google Cloud Console (colon-separated or 40 hex characters). Do not change the OAuth client, generate a new key, paste credentials into chat or commit fingerprints to source. A mismatch fails the workflow before any artifact is uploaded. The four existing signing secrets remain unchanged.

Do not set either approval variable, dispatch signing, create tags, publish or distribute APKs until explicit owner authorization. For private physical-device acceptance, prefer a locally signed APK on the owner's trusted machine; the public repository's Actions artifacts are not confidential. A local build must set VERSION_NAME=0.3.0-internal and VERSION_CODE=300 for a pre-release acceptance build; only use if no higher installed code. Never downgrade; if a later version exists, use a separately approved higher version. Verify `apksigner verify --verbose --print-certs`, `apkanalyzer manifest application-id/version-name/version-code/debuggable` (each as separate command), and SHA-256 against the trusted build output. Compare the certificate SHA-1 privately to Google Cloud, and SHA-256 against the existing trusted key/certificate. Verify the checksum obtained via a trusted channel, not just the APK's co-hosted checksum. No APK install offered by Xurify itself. Sideload only the verified file via Android's system installer; disable permission to install unknown apps afterwards. For updates, retain the same package and certificate, use a strictly higher code, install over existing app and verify Room, downloads, settings and queue; do not uninstall as a workaround unless owner accepts local data loss. Real Google OAuth and actual APK verification remain outstanding.
