# Development plan and agent work packages

Status: M1 and M2 merged; main Android CI passed before M3. M3 implementation is under review; device acceptance and M3 build verification remain open. Do not mark tasks done without evidence. Owner controls tags and secrets.

| Milestone | Deliverable | Dependencies | Exit criteria |
|---|---|---|---|
| M0 | Handoff + branding | approved scope | docs and XML committed |
| M1 | Gradle root/app, SDK/JDK compatibility, theme/nav, previews, CI | M0 | debug APK compiles, lint/tests run |
| M2 | OAuth and account-bound folder browse + scan | M1, owner Console | two accounts correctly isolated, real tracks listed |
| M3 | Media3 playback service, direct Drive Range stream, queue and controls | M2 | real track plays/seeks/background and resumes |
| M4 | Approved UI polish and library/search, playlists/faves/history | M1–M3 | screenshot and behavior acceptance |
| M5 | Cache/downloads/local tracks, sync/settings/sleep timer | M3 | offline, storage, account switch and error tests |
| M6 | Signed tag pipeline, privacy, acceptance | M1–M5 | both devices pass, owner approves v1.0.0 |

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
