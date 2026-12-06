# M6 release-readiness report — 2026-12-06

**Decision: HOLD.** Review branch only; not ready to merge, sign, distribute or publish. Intended first functional release v1.0.1 (10001); preserve historical v1.0.0 (zero APK assets). Baseline main 0784937 / CI 47653380574 / job 146094222254 passed lint, JVM tests, builds, fresh Room v2 schema and actual 9/9 emulator test XML; M6 CI results not yet established.

| Area | Source review and change | Outstanding verification |
|---|---|---|
| Manifest/backup | Source declares Internet, network state and foreground media service permissions. Launcher and media session exported intentionally. No broad storage permission; cleartext disabled. Expanded backup exclusions. | Inspect merged release manifest incl. transitive services/providers/receivers; test device transfer. |
| OAuth | Explicit account selection, native read-only grant, verified email/permission ID, memory-only token, single 401 refresh, revoke attempt. | Real account switching, wrong account, revoke/expiry; cancellation and stale tokens under race. |
| Drive | Fixed HTTPS host, encoded file ID, redirects disabled, bounded retry. Reject dot segments. | Integrated 401, 403/429, range/206/416, network loss and redirect tests; inspect response size bounds. |
| Room/accounts | Keyed partitions, explicit 1→2 migration and active-account transaction guards. Resume deletion now covers old revisions. | Verify M6 XML/schema. Account-switch stale workers, process-death deletion and residual storage. |
| Downloads | UUID job token, private partial files, size/revision/optional MD5, atomic rename, stopAccount invalidates jobs. | Persistent cancellation/deletion recovery, WorkManager database retention, same-size corruption, stale revision cleanup; no forensic erasure claim. |
| Media session | Trusted system controllers only, app UID alone can add items, playback source validates account/revision, paused snapshot. | Test real controller trust boundaries, lockscreen notification, repeat/end sleep, account change during playback. |
| SAF | Content URIs, audio detection and app-private copy; added 1 GiB per-file bound and metadata limits. | Invalid provider/file, cancellation and orphaned partial recovery, live local import/seek. |
| Updates | Exact tag, numeric bounds, installed version code, expected APK + checksum metadata and official release page only. | Not APK content verification. Owner must verify actual trusted signature and checksum independently. |
| Dependency/build | Pinned versions/actions; OkHttp updated to 4.12.1 for certificate blocklist (https://publicobject.com/2026/10/20/mitigating-bad-roots-in-okhttp/). No certificate pinning configured; no user-supplied network hosts. | Resolve full dependency graph, scan advisories, confirm updated library compiles and determine any remaining high/critical issue. No clean vulnerability scan asserted. |
| Release workflow | Exact current main, new approved tag, stable monotonic code, expected OAuth SHA-1 and one signer checks, package/version/non-debuggable/checksum; internal exact-SHA approval. | No production key or Google Cloud access in this session; no signed APK generated/verified. Approval settings unchanged/unreadable through connector. |
| UI/acceptance | Approved theme/reference retained; existing Compose navigation tests baseline passed. | Both phones, real Google OAuth, 360/393dp and landscape, large font/TalkBack, offline codecs/network recovery. No physical test or screenshots claimed. |

All M6 checks must pass before the owner or brother receives the application. See TESTING.md for both-device acceptance and RELEASE_GUIDE.md for safe signing/install/upgrade. No high/critical clearance claimed until dependency and runtime review are complete.
