# Xurify — project memory

Updated: 2026-12-06. This file is the canonical project context for humans and AI agents. It supersedes all earlier proposals involving a shared streaming catalogue, hosting or a backend. Record new owner-approved decisions here; mark implementation status truthfully.

## Origin and identity
- Original concept and inspiration: the repository owner's brother, who wanted a player for his own Assamese and Hindi music. His name has not been provided for publication. Credit him in About and README.
- Name: Xurify, derived from Assamese Xur (সুৰ, melody). Tagline: Your music. Your cloud. Your vibe.
- Official project/support email: xurifymusic@gmail.com. This is a project-management account, NOT a shared music source.
- Repository: realximanta/xurify. Existing visibility: public. Intended users: owner and brother only. Do not change repository visibility or publish wider releases without owner approval.
- Brother has 200+ tracks, about 1.02–1.2 GB; intends to use a separate Google account dedicated to uploading music. 15 GB free storage is shared with other Google services. No mandatory folder naming.
- Approved design: dark music-player mock-up with lime seven-bar waveform; Home/Your library and Now playing layouts in UI_DESIGN.md and branding/ui-reference.svg. Match the mock-up closely, not a generic Material template or a copy of Spotify's branding.
- Master mark: seven symmetric rounded vertical bars, #A3E635 on #000000; lengths 20,38,58,78,58,38,20 in 108-unit viewport. Preserve geometry across SVG and XML. No gradients in mark.

## Locked product decisions
- Android only, Kotlin + Jetpack Compose + Material 3 customized to approved design; Media3 ExoPlayer and MediaSessionService; Room, DataStore, OkHttp, Coroutines/Flow, Hilt, Coil and WorkManager as appropriate.
- Direct Google Drive REST v3 access with native Google Identity Services AuthorizationClient. Read-only Drive scope for recursive folder discovery and playback; verify policy and consent. No backend, Render, UptimeRobot, Firebase, service account, server OAuth client secret, or official shared Drive library.
- Users select their own Google account, then a private folder; local files optional. Do not mix data between accounts. No uploads, edits, deletes or permission changes to Drive. No analytics/ads/subscriptions. No public music distribution.
- Offline downloads, bounded streaming cache, playlists, favourites, search, recently played, resume, background playback, queue, shuffle/repeat, sleep timer, settings and update check are V1 goals; implementation sequence in development plan.
- GitHub Actions builds/tests, signed APK published from version tags vMAJOR.MINOR.PATCH; same signing identity forever. Four secrets: KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD. No PAT inside APK.

## Engineering defaults (change only with rationale)
- Application ID/namespace com.xurify.music; root Gradle Android project with app module. Min SDK 26 proposed, confirm both devices; compile/target stable compatible SDK at scaffold time. No arbitrary dependency versions before compatibility check; use version catalog and Gradle wrapper.
- Dark theme default, no dynamic system colors overriding brand. Local-only playlists/favourites. One active account at a time; account switch isolates cached music and queue. GitHub release checks opt-in, no automatic installation.
- Initial OAuth audience External / Testing with two actual music accounts entered privately in Console; reevaluate long-term consent using official policy. Personal mode only works for creator and is not suitable.
- No fixed API request quota assumptions; inspect Console and current official quota docs. Cache first; low volume is expected, not guaranteed free forever.

## Status / next actions
Confirmed: name, official Gmail created, waveform concept, approved UI, personal-only scope, repository exists. Owner reports a fresh locally generated release keystore, a production Android OAuth client for `com.xurify.music`, all four GitHub Actions signing secrets configured, and previously exposed credentials retired. Do not regenerate, request, or publish credentials. Production key/fingerprint, cloud settings, and device OAuth have not been independently verified.
M0 established docs and branding; M1 established the Android foundation and was merged in PR #1. M2 is implemented for review; live acceptance remains open.
Next: validate connection, cancellation/revocation, nested folders, Unicode titles, sync and account isolation on both intended devices using the matching signing certificate. M3 covers actual streaming with Media3. Do not approve or tag a production release until both devices pass real OAuth and playback, and the owner approves release.
Open items: exact test/production audience, actual device SDK levels, visual comparison and live two-device checks. Keep account, signing and Cloud details private.

## M1 handoff — 2026-12-05
- Review branch: `feat/m1-android-foundation`; no change to repository visibility, no tag, and no release workflow or publication.
- Single `:app` module, application ID `com.xurify.music`; minSdk 26, compile/targetSdk 36, APK bytecode target 17. Wrapper Gradle 8.13, AGP 8.13.2, Kotlin/Compose compiler plugin 2.2.21, Compose BOM 2025.10.01, Activity 1.11.0 and Navigation 2.9.5. Verified the official wrapper JAR and distribution SHA-256 values; the wrapper pins the distribution hash.
- Customized Material 3 surfaces, edge-to-edge insets, real tab/detail navigation, disconnected/empty live UI and debug-only Home/Now playing reference previews at 360dp and 393dp plus large text. Original artwork/vector resources, docs and LICENSE are unchanged; brother credit is retained and included in About.
- Player controls model and report UI actions only. The live app has no active player or sample tracks. Drive connection is informational at M1: no OAuth, Google Drive requests, playback engine, backend, account data, or real music. Media3 and native authorization dependencies are deferred until their feature milestones.
- Added least-privilege debug CI on main/PR using JDK 17, wrapper validation and the SDK packages listed in README.
- Local checks used Temurin 17.0.21.1 and Android SDK Platform 36 / Build Tools 35.0.0. `:app:testDebugUnitTest`: three tests passed. `:app:assembleDebug` and `:app:assembleDebugAndroidTest`: both APKs built.
- `:app:lintDebug` passed with 0 errors and 5 warnings: a newer Kotlin plugin is available, and four advisories concern the preserved v26 icon resources and master-mark vector. Android 13+ themed icons remain in the original v33 resources. All four M1 Gradle tasks passed together on the final run.
- Instrumentation was compiled but not executed: no physical device was attached, hardware acceleration was unavailable, and the API 35 software emulator did not reach a usable boot state. Run `./gradlew :app:connectedDebugAndroidTest` on a supported emulator or device. Visual comparison and owner sign-off remain open.

## M2 handoff — 2026-12-06
- Work branch: `feat/m2-drive-library`. No repository visibility change, production signing, release approval variable change, version tag, or release publication.
- Existing Android CI failed before Gradle because `sdkmanager` was not on PATH (exit 127). Debug CI and the tag workflow now share a checksum-pinned Android command-line tools bootstrap, license handling, and explicit SDK/PATH exports for Platform 36 and Build Tools 35.0.0.
- Explicit native Google account selection and GIS AuthorizationClient use only `drive.readonly`. Drive `about.get` validates the selected email and the stable permission ID before account binding. OAuth tokens are memory-only, invalid tokens are cleared and retried once per Drive request, and requests stop for explicit reconnection when consent is needed.
- The My Drive browser lists paginated folder children. Manual sync recursively visits the selected folder, skips shortcuts/non-audio/trashed/unavailable entries, rejects incomplete or repeating pages, and only replaces the account's Room snapshot after the scan completes. Indexed Assamese and Hindi titles stay intact, and All songs/Search read only the selected partition. Disconnect clears the active account's cache and attempts to revoke the Google grant; if revoke fails, the app explains how to remove access manually. My Drive only; Shared Drives and playback are not implemented.
- The future release pipeline checks the reviewed-main commit, exact approved tag, and increasing version code; its signing step uses only the four configured secrets and deletes the temporary keystore. It publishes only a verified release APK and SHA-256 after the owner sets `XURIFY_RELEASE_APPROVED_TAG` and pushes the approved tag.
- SDK bootstrap and sdkmanager 19.0 succeeded locally with the workspace's trusted proxy CA. Workflow actionlint and release-version shell tests passed.
- Local JDK 17 / SDK 36: `./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest` passed. Lint: 0 errors, 7 warnings (dependency updates and preserved branding resources); JVM: 10 tests, 0 failures. Both APKs built.
- Hosted CI run [47601330983](https://github.com/realximanta/xurify/actions/runs/47601330983) confirmed SDK installation and exposed a KSP plugin-marker lookup failure. Gradle now resolves the published implementation module directly. The follow-up [47601547182](https://github.com/realximanta/xurify/actions/runs/47601547182) passed all steps at commit `8373c62`.
- `:app:requireReleaseSigning` rejected absent signing configuration as intended. `:app:assembleRelease` succeeded with a disposable local test key and fixture version; apksigner verified the matching certificate, and apkanalyzer confirmed package, version name/code, and non-debuggable status. The disposable key was removed. This does not verify the owner's production key or publish any APK.
- Acceptance is still open: no physical Android device was attached, so real Google OAuth and Room/Compose instrumentation have not been executed. Test both intended accounts on devices with the correct registered signing certificate, then complete M3 and real playback acceptance before release.
