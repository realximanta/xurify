# Xurify — project memory

Updated: 2026-12-05. This file is the canonical project context for humans and AI agents. It supersedes all earlier proposals involving a shared streaming catalogue, hosting or a backend. Record new owner-approved decisions here; mark implementation status truthfully.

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
Confirmed: name, official Gmail created, waveform concept, approved UI, personal-only scope, repository exists. Owner's progress checklist indicated signing keystore generated; location/fingerprint not independently verified. Do not regenerate if already created.
This handoff establishes docs + branding resources only. No Android Gradle scaffold, real login, signed build, cloud configuration or test results confirmed.
Next: inspect existing repo and signing certificate privately; scaffold Android; establish CI; register OAuth Android clients; build UI using fake repository fixtures; prove real Drive authorization/listing/streaming; then offline/local features; test both phones; release v1.0.0.
Open items: actual test account emails, keystore details, Cloud project ID, device SDK levels, exact dependency versions; never publish these private details or invent them.
