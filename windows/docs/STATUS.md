# Windows implementation status — 2026-12-13
Owner physically installed the signed internal Windows build and rejected its utility-style UI. This branch is the requested experience overhaul; no new signing, release/tag, website deployment or Cloud changes.

## What is ready to test?

- The experience overhaul ([PR #16](https://github.com/realximanta/xurify/pull/16)) landed on main at `5bdf093172723db5f0aadbe974e22c4de1abc512`. Its [Windows CI](https://github.com/realximanta/xurify/actions/runs/49147542830) passed compilation, tests, unsigned packaging and smoke checks. [Screenshots and test reports](https://github.com/realximanta/xurify/actions/runs/49147542830/artifacts/16690745667) are evidence, not an installer.
- CI used synthetic Google responses and, because no Windows audio device was available, a sample-consuming test output. It did not verify audible playback or a real Google account.
- Both newer [first](https://github.com/realximanta/xurify/actions/runs/49152247154) and [second](https://github.com/realximanta/xurify/actions/runs/49152356838) internal-installer attempts skipped both jobs and made no artifact. No signing error was reached. See the [release guide](RELEASE.md) for the exact-SHA approval gate and delivery restrictions.
- A signed candidate and a physical Windows 10 22H2 x64 run with real Drive and speakers remain separate owner acceptance steps.

## Verified hosted history
- 49089367786: genuine locks generated; NETSDK1134 solution RID build failure.
- 49102822028 at 5cf0a2e: framework-dependent locked restore/compile/audit, 8/8 tests; superseded during packaging.
- 49102950540 at d200bd8: all steps green; 10/10 tests, unsigned packaging, WPF screenshots and install/uninstall smoke. Artifact 16671463363 retrieved and inspected; prior sidebar clipping and installer selector contrast corrected in later source.
- 49103229242 at 8fd26fe: all steps green; 11/11 tests, unsigned packaging, UI and install/uninstall. Includes persistent queue/jobs, erasure recovery, tray, sleep, settings, reordering, foreground media keys and bounded worker cleanup.
- 49103634903 at 536307a: Windows SDK projection TFM migration compiled, 13/13 tests, audit; deliberate tracked-lock drift failure. Actual generated lock retrieved from job 151047167937 and committed. The temporary generation step was removed.
- Exact later CI must establish results for expanded decoder, transport, DPAPI, Authenticode and upgrade/downgrade fixtures, separate bootstrapper release automation and settings improvements.

## Current source
Native WPF/.NET 10 x64; MVVM; OAuth PKCE/DPAPI and verified Drive permission ID; recursive pagination and folder albums; SQLite schema 2 with non-destructive metadata migration; local file/folder import, queue, search, favourites, playlists and order, history, explicit downloads, persistent jobs with recovery and pause/retry, per-account queue/position, read-only range playback with revision checks, configurable memory window, native Media Foundation or bounded compressed fallback, WinRT SMTC and OS media commands, tray, sleep timer, background sync while app runs, window geometry, local erasure journal. Embedded tags are separate from folder grouping: local Windows music properties and bounded ID3 v2.3/v2.4 prefix for cloud. No external art service. Inno direct downgrade guard and independent bootstrapper signature workflow added. All newer features require exact-head testing; live Google and physical PC acceptance are not verified.

## Publisher
Owner-provided public CER committed at da5a5f5. Independently matched exact SHA-1 and SHA-256, RSA 3072, code-signing key usage, CN=Xurify, self-signature and expiry 2029-12-13. No private key accessed. No public trust asserted. CI uses synthetic configuration and disposable test signing only; private environment migration remains owner-side.

## Remaining limitations
Format support depends on actual decoder results and installed Windows media components; only declared results should be reported. Some compressed containers may require bounded full-file fallback; Ogg/FLAC/AAC cannot be promised without evidence. No real OAuth/account data on CI. Background sync only while app runs; device-local state only. Local music references originals, rather than copying files. No forensic erasure guarantee. Physical SMTC/tray/DPI, Google refresh/revocation, offline data integrity under real interruption, and signed production package acceptance remain. Verify all exact-head automated results before marking ready. See ARCHITECTURE.md, TESTING.md and RELEASE.md.

## Experience overhaul (historical implementation notes)
- Rebuilt native shell, contextual actions, distinct navigation, standard Windows captions and responsive playback bar.
- Automatic first-time folder chooser after verified OAuth, breadcrumb navigation, recursive progress, accurate callback page after DPAPI storage, sanitized stage/error diagnostics.
- Official waveform ICO in 16/24/32/48/64/128/256, executable and tray resources and Inno imagery.
- Running-app smoke uses isolated synthetic DPAPI and Drive HTTP fixtures, actual folder dialog and recursive scan, real NAudio decoders, playback controls and offline/local playback. WaveOutEvent is used if available; otherwise a sample-consuming explicitly identified test output is used. No claim of physical speakers or real Google authorization in CI.
- Capture requirements: onboarding, connected, folder selector, all songs, albums, playlist, active playback, home, settings, installer, maximized and compact. Native direct wizard capture is attempted and recorded if unavailable. Exact results and visual review are required before merge.
- Physical owner acceptance still required: live OAuth and account switching, real Drive network/refresh, audio device and audible output, taskbar top/bottom, DPI and signed installer. No production build approval requested.

Confirmed playback defect in original source: NAudio WaveOutEvent.Volume was assigned before device Init; the setter calls waveOutSetVolume with an unopened handle. Corrected using PcmOutput software gain and Init on normalized PCM. Real hardware audio remains an owner acceptance gate.

Actual Windows run 49146858972 (3862a4f): compile/test/audit and disposable published executable signing passed; running WPF produced 11 requested app screenshots plus installer/desktop and experience JSON. Smoke wrapper failed afterward because .NET ReadAllBytes resolved a relative PNG path against the repository root, so direct wizard and install regression did not run. Inspected actual captures: contrast on lime buttons, white scrollbars/sliders, connected-home differentiation and playlist count corrected; offline assertion strengthened after detecting that selection reset could let previous playback continue. Exact new head must pass again.
