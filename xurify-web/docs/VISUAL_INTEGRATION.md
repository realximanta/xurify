# Visual integration review

Baseline: main at bda34e22d9741d4a7339d8634192cb16aee259a2 (merged custom-domain PR #10). The actual inputs were owner-review(3).zip and review(1)(1).zip; owner-review(2).zip was not attached. The newer owner archive is the visual reference; the older archive is historical. No archive dist, preview, CNAME, nested workflow, or lockfile is imported.

## Comparison and decisions

| Area | Production main | Owner archive | Integration |
|---|---|---|---|
| Source generator | Single source for routes, metadata, full privacy text | Similar generator with hardcoded origin and device markup | Extend production generator, retain its configuration |
| Domain | Root base and source-controlled site.config.mjs, no CNAME | Older CNAME and workflow | Keep existing configuration and checks |
| Hero | Seven rounded bars, PBR, static SVG, GSAP and Lenis | Machining shader, camera and choreography | Single lifecycle, shader, bounded pixel ratio and render cadence |
| Interface | Explicit screenshot approval note | CSS handset and two illustrative 366×768 WebPs | CSS handset and equivalent redacted cropped approved vector references; no claim of real app screenshots |
| Navigation | Desktop links and footer on mobile | Native details mobile menu | Native mobile menu, Escape, focus and footer preserved |
| Content | Eight routes, privacy and release safeguards | Same routes, condensed feature descriptions | Preserve production text, extend release-review feature descriptions |
| Fonts and dependencies | Local Fontsource, committed npm lock | Same runtime pins, Playwright 1.65.2 | Keep production lock/pins; avoid unnecessary dependency changes |
| Evidence | Production checks and live verification | Historical reports and captures | Add new interaction and width checks; fresh results must come from CI |

## Content preservation matrix

| Route | Content that must remain | Treatment |
|---|---|---|
| Home | Personal library, direct read-only Drive, no backend/ads/analytics, brother and Assamese origin, release pending | Existing sections retained; add interface and offline chapters |
| Features | Drive, local imports, offline, playlists, favourites, history, search, resume, queue, sleep timer | Existing rows retained; expand scanning, sorting, shuffle/repeat, storage and account controls |
| Download | No approved APK; v1.0.1 pending; historical v1.0.0; API 26; checksum and signing identity | Unchanged |
| Changelog | Historical release versus pending release; no dates invented | Unchanged |
| About | Xur (সুৰ), brother credit, Assamese/Hindi, independence | Unchanged |
| Privacy | Scope and limits, local data, history cap, tokens in memory, deletion journal, revocation caveat, Limited Use, optional update checks, hosting logs | Unchanged |
| Terms | Authorized personal audio, no distribution, availability limitations, contact, draft status | Unchanged |
| Support | Contact, diagnostic guidance, no secrets/private metadata, release gate | Unchanged |
| 404 | Recovery and noindex | Unchanged |

Source evidence: docs/PRODUCT_REQUIREMENTS.md, docs/UI_DESIGN.md, docs/ARCHITECTURE.md, docs/TESTING.md, memory.md, and existing Android release-review descriptions. PlaybackService extends MediaSessionService and M5ContractsTest covers sleep timer. Full physical-device acceptance and independent verification of every Android feature implementation are not claimed. Keep product wording qualified as release review.

## Verification status

Archive evidence only: Lighthouse 13.7.0 mobile performance 96 and desktop 92, accessibility/best practices/SEO 100 in both, 28 Playwright passes, historical audit zero vulnerabilities, 32 layout entries across 320/393/1440/2560. The 606,125-byte archive motion bundle remains a concern. None of these is a result for this branch. Local network DNS/registry failure prevented clean npm installation and live audit. Existing workflow runs install, audit, TypeScript, Vite, production validation, and Playwright; new tests cover the interface, mobile menu, WebGL fallback, 320/393/768/1024/1440/2560 widths and capture static hero/device evidence. New Lighthouse reports are CI evidence, not deployment approval. Do not claim passed scores or release readiness before inspecting actual results.

## Boundaries

No changes to Android, signing, OAuth, releases, DNS, Pages settings, custom-domain configuration or manual deployment gate. No backend, music files or external runtime services. Artwork is based on the checked-in approved reference and uses synthetic track labels. Real screenshots remain pending owner approval.
