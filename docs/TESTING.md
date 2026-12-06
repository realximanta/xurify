# Testing and acceptance

Do not ship until core tests pass and both intended users approve on actual phones. Use synthetic audio/authorized fixtures and fake metadata, no private song uploads in repo.

## Automated
Unit: version tag parser (invalid/overflow/monotonic), recursive paginated scan (folders, empty, MIME, Unicode, trashed, failed page, duplicate, shortcut), source keys/account isolation, metadata fallback, queue shuffle/repeat, playlist ordering, sleep timer, cache invalidation, bounded retry, update comparison. MockWebServer: files.list fields/query/encoding, pagination, auth header only for trusted endpoint, 206 Range and seek, 401 refresh once, 403 permission vs quota, 429 Retry-After, 404, 5xx and offline/cancel; ensure tokens redacted. Room: migrations, transactions and per-account queries. Compose UI tests: home tiles/nav, player controls and state, empty/loading/error/offline, consent cancel, large font, accessibility labels, preview screenshots.
After scaffold run ./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug and connectedDebugAndroidTest on supported emulator/device when possible. Record actual results and SDK. CI release verify signing and SHA-256.

For M2, also run `./gradlew :app:assembleDebugAndroidTest` and `bash scripts/test-release-version.sh`. The Room instrumentation fixture checks overlapping file IDs, wrong-account replacement, and disconnect cleanup. For real-device testing, register the signing certificate used by the installed APK; JVM and fixture tests do not require OAuth or release signing.

## Manual device matrix
- Install fresh on both phones; account A/B are different from device primary account where applicable. Connect, cancel, deny/retry, choose folder and nested subfolders, verify only selected account contents. Confirm unrelated files ignored and no Drive mutations.
- Scan 200+ real private tracks on brother device (never upload metadata to repo); compare counts, Unicode titles, artwork/fallback; rescan added/moved/deleted tracks; failed scan preserves existing metadata.
- Play MP3 and available formats, seek at beginning/middle/end, queue, previous/next, shuffle, repeat-one/all, pause/resume, headphone disconnect, Bluetooth and audio focus, lockscreen, notification, Home/background, screen rotation, process restart. Test low network and buffering without crash.
- Expire/revoke grant, test re-consent; switch accounts during playback/download; confirm prior account queue/data not visible. Local music works without login. Offline fully downloaded track plays, missing download marked; cancellation removes partial file, cache eviction does not delete explicit downloads. Clear/disconnect confirmation and no cross-account data.
- Test slow/offline/permission/quota errors with mock or controlled state, not deliberate quota exhaustion. Check Wi-Fi-only constraints and low storage. Check battery/background behavior.
- Visual compare Home/Player at 360/393dp + both phones to UI_DESIGN and reference; check spacing, colors, lime controls, artwork, navigation, fallback logo, TalkBack, text scaling and insets. Adaptive icons verify circle/squircle masks and Android themed icon.
- Signed release: verify actual cert, checksum, versionName/versionCode, install upgrade without data loss, rollback policy (no versionCode decrease), no debug signing. Review APK/logs for secrets and private account names. Verify update action opens correct GitHub page; no auto install.
 
## Release gate
P0/P1 requirements in PRODUCT_REQUIREMENTS completed or explicit owner-approved deferral; no P0 crash/security issue; two device runs with evidence; privacy review, actual Google authorization, CI pass and signed APK verified. Owner approves release tag.

## M3 review checklist
Added JVM contract tests for cache-key isolation, revision invalidation, trusted encoded media URL, repeat cycling and configured cache capacity. CI must execute lint, unit tests, debug APK and instrumentation compilation; actual M3 results are pending. A synthetic 206 Range instrumentation test checks the Media3/OkHttp request and received bytes. Execute it and add/run integrated 401 retry tests, no auth on redirects, disconnect while buffering, cache eviction and network interruption tests before accepting M3. Test embedded artwork, seek, queue, background/notification controls, headphone unplug, resume by track selection and real OAuth on both devices with the production certificate. No release until verified.

## M4 review checklist
- JVM: LibrarySearchTest covers Assamese/Hindi, NFC English equivalents, multi-term metadata matching, real sorts/filters and ordered collection/recent projection.
- Instrumentation: LibraryPersistenceTest creates the v1 schema with a fixture, opens through the actual migration, verifies rescan, reorder, rename, duplicate prevention, favourites, history, stale-account writes, reopen and cascade deletion. XurifyAppTest covers collection navigation and playlist queue order.
- Run connectedDebugAndroidTest in addition to CI compilation. Confirm history is not recorded for failed play or buffering, ordinary pause/resume is not a second play, and clearing history while playing does not immediately recreate it.
- Verify account switching while a playlist/track dialog is open, overlapping file IDs, Unicode search in both accounts, screen-reader labels and large text. Existing v1.0.0 release/tag must remain untouched. Do not use a public signed artifact for acceptance.


## M5 verification (implementation branch)
- Baseline main 8e6bac6: CI 47618150110 success. Preliminary fix run 47618692121: Gradle verification and schema export success; emulator instrumentation failure (ADB timeout/no emulator detected, exit 124); no migration test was executed in that run. Compiler schema committed as 4dd5451. The revised emulator script requires KVM, an actual booted serial and passing test XML, prints emulator stderr and executes the full instrumentation suite.
- M5ContractsTest: size contract, JSON queue round trip/filtering and flags, monotonic timer boundaries, numeric release versions and exclusion of drafts/prereleases/empty assets/v1.0.0.
- OfflinePersistenceTest: fixture partial and complete publication, cancellation/stale worker rejection, same file IDs across two accounts, read actual downloaded bytes through Media3 without remote access, deletion isolation and cache eviction.
- Execute `./gradlew --no-daemon :app:lintDebug :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest` and `./gradlew --no-daemon :app:connectedDebugAndroidTest`. New M5 test results and repaired emulator migration remain pending until CI finishes on the exact head. Do not treat compilation or a skipped test as runtime success.
- Physical device requirements: real Google authorization, expired token refresh, no-network playback and seek across supported codecs, WorkManager cancellation under slow networks/low space, switch/reconnect/disconnect race and physical data deletion, cache shrink/clear, 200+ tracks/playlist bulk download, local import without login, process death restore paused, sleep at track end/repeat and background timer, sync and update opt-in, TalkBack/large fonts and approved visual reference. M6 remains required.
