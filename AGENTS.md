# Instructions for Xurify contributors and coding agents

Read memory.md first, then docs/PRODUCT_REQUIREMENTS.md, UI_DESIGN.md, ARCHITECTURE.md, DEVELOPMENT_PLAN.md and TESTING.md. For setup/release use the dedicated guides. Latest explicit owner instruction wins; update memory.md and affected docs when decisions change. Do not treat earlier speculative plans as requirements.

## Non-negotiables
- No backend or shared music catalogue. No Firebase/Render/UptimeRobot. No credentials or music in Git. No scraping/downloading third-party music services.
- Match approved home/player layout and colors. Use existing waveform vector paths and same icon geometry; preserve existing LICENSE and brother credit. Do not replace design with a stock Material screen.
- Drive read-only; actual selected account is authoritative; never use the project Gmail as a default music library. OAuth scopes, account and token handling must be tested. Do not hardcode personal email addresses.
- Use test fixtures and synthetic/audio files with distribution permission. No token, file name, URL with sensitive params, or private metadata in public logs/screenshots.
- No fabricated test results, placeholder buttons represented as complete, or secret defaults. Avoid unrelated refactors.

## Workflow
1. Inspect repo, git status, current docs and dependency versions before editing. Work on focused branches/PRs; never force-push or change visibility.
2. Pick one milestone; define acceptance criteria. Coordinate shared contracts and resource paths across agents. Prefer small reviewable commits.
3. Implement Kotlin with unidirectional UI state, coroutines, clear interfaces and DI. No networking on main thread; no Activity-owned playback engine. Keep UI previews independent from real accounts.
4. Run applicable Gradle lint/unit/build checks and targeted device tests. If SDK/credentials unavailable, report the exact blocker and what remains unverified.
5. Update memory.md status and changelog as needed. Include files changed, commands run, actual results, known limitations, manual setup and next task in handoff. Never create release tags or expose secrets without owner approval.

Recommended first task: scaffold root Android app around existing res/ branding, establish compatible pinned tooling, implement navigation/theme + previews, add CI. Do not claim the UI is accepted until screenshot comparison against branding/ui-reference.svg and the owner-approved mock-up.

## Release gate
Keep premature v1.0.0 immutable. v1.0.1 (10001) is the intended first functional release. M6 changes require a reviewed separate PR, passing XML instrumentation and schema evidence, and both-device acceptance; no automatic merge. Leave release/internal approval variables unset until explicit owner authorization. Do not sign, tag, publish, or distribute an APK without that authorization; never expose signing material or modify the existing Cloud configuration. The public repository is not a private delivery channel.
