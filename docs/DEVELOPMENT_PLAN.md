# Development plan and agent work packages

Status: M0–M4 merged; Android CI succeeded on main at 8e6bac6 (run 47618150110). M5 implementation is on PR #5; compiler-generated Room v2 schema committed from CI run 47618692121. Migration instrumentation and M5 CI acceptance remain open. M6 follows owner review. Owner controls tags and secrets; preserve the premature v1.0.0 release/tag and never reuse them. No APK delivery to the brother until M4–M6 are complete; no release without explicit owner approval.

| Milestone | Deliverable | Dependencies | Exit criteria |
|---|---|---|---|
| M0 | Handoff + branding | approved scope | docs and XML committed |
| M1 | Gradle root/app, SDK/JDK compatibility, theme/nav, previews, CI | M0 | debug APK compiles, lint/tests run |
| M2 | OAuth and account-bound folder browse + scan | M1, owner Console | two accounts correctly isolated, real tracks listed |
| M3 | Media3 playback service, direct Drive Range stream, queue and controls | M2 | real track plays/seeks/background and resumes |
| M4 | Approved UI polish and library/search, playlists/faves/history | M1–M3 | screenshot and behavior acceptance |
| M5 | Cache/downloads/local tracks, sync/settings/sleep timer | M3 | offline, storage, account switch and error tests |
| M6 | Signed tag pipeline, privacy, acceptance | M1–M5 | both devices pass, owner approves a fresh unused release tag |

## Parallel work packages
A Foundation: root settings.gradle.kts, build.gradle.kts, gradle/libs.versions.toml, wrapper, app/build.gradle.kts, manifest, App/Activity, .gitignore and local signing example. Preserve branding res files. Pick stable compatible versions, proposed minSdk26, record exact toolchain and commands.
B UI: Compose theme, typography, reusable waveform/track tile/row/mini-player, Home and NowPlaying previews with fake state; navigation and other screens. No real network dependency.
C Auth/Drive: authorization gateway + account model, REST client, paginated scan + fake/MockWebServer tests, Room schema. Agree contracts with B/D before changes.
D Playback: MediaSessionService, controller, source resolver, token-aware data source, queue and errors. Use fake/local track first then Drive.
E Data/offline: Room migrations/repositories, download and cache policy, search/history/playlists, WorkManager, settings. Avoid duplicating C schema.
F CI/release/security: workflow and validation, signing documentation, release checks, device/upgrade test; no secret exposure.
Each agent has separate branch; integrate in dependency order, owner reviews UI and architecture. Communicate blockers in PR. Do not add backend to unblock anything. Prefer working vertical slice first: connect -> scan -> tap track -> background playback.
 
## Handoff template
Task / branch / commit:
Scope and files:
Implementation decisions:
Tests actually run and results:
Manual steps/credentials needed (no values):
Known issues:
Next action:
Update memory.md status when integration is verified.

## M4 review checklist
- Local Room collections: explicit 1→2 migration; ordered playlist membership, favourite toggles, actual playback history and per-account clear. Preserve existing data; verify upgrade from v1 with instrumentation.
- Reactive library and native-script search; metadata artist/album groups populated only from available tags during playback; actual sort and filter criteria. Play the selected collection using the single Media3 controller.
- Validate create/rename/delete, add/remove/reorder, account switch/disconnect, favourite state across surfaces and history privacy; verify repeated playback and clear-history behavior.
- Run the Android CI lint/unit/debug APK/instrumentation compilation tasks, then execute instrumentation on a supported emulator/device. Commit the generated Room v2 schema and review the migration. Confirm visual layout at 360/393dp, large font and TalkBack. M4 is not accepted until these checks are evidenced.


## M5 review checklist
- Individual/playlist downloads with WorkManager, byte progress, cancellation, retry and removal; confirm queue survives process death and no partial file is offered for playback.
- Verify private file length, source revision and available checksum; offline playback should never require a new access token for a valid copy. Test interrupted and insufficient-storage downloads, reauthorization, Wi-Fi constraint changes and stale workers after disconnect.
- Verify independent SAF-imported local music, source labels, download and storage screens, configurable streaming cache eviction and clearing; confirm imported audio and other account downloads remain on explicit disconnect.
- Verify queue restoration without autoplay, position, shuffle/repeat flags and timed/end-of-track sleep, manual/opt-in periodic sync, About and opt-in update checks (exclude the premature v1.0.0).
- Run all debug CI tasks and actual instrumentation; no skipped emulator accepted. Complete M6 device/security acceptance before the intended v1.0.1 release, which requires explicit owner approval.

## M5 hosted verification update — 2026-12-06
[CI run 47631169187](https://github.com/realximanta/xurify/actions/runs/47631169187) passed on `0281f34`: lint, unit tests, both debug APK builds, uncached Room v2 schema comparison and all nine Android 15 instrumentation tests (9 passed, 0 failures/errors/skips). Non-destructive migration runtime gate passed. PR #5 remains unmerged for owner review; physical-device and security acceptance remain M6 requirements. See TESTING.md and memory.md for evidence. Preserve v1.0.0; no signing, tags or publication until owner approval of the intended v1.0.1.

## M6 entry — 2026-12-06
M5 PR #5 is now merged at 0784937, and post-merge CI 47653380574 verified 9/9 instrumentation plus lint/unit/build/schema. M6 remains a separate owner-reviewed security and acceptance milestone; see M6_READINESS.md, TESTING.md and RELEASE_GUIDE.md. v1.0.1 is reserved, never reuse v1.0.0.
