# Troubleshooting

| Symptom | Check |
|---|---|
| Google consent fails | Correct External audience, test user added, Drive API enabled, correct package + signing SHA-1 |
| Unexpected account | Explicitly choose music account; verify Drive about.get identity; clear old session |
| Consent returns after a week | Testing grant expiry; reauthorize; review limited-audience policy before production |
| Empty library | Correct account/root, pagination, folder permissions, audio filter, no trashed files |
| 401 | Refresh through native AuthorizationClient once; prompt in UI if needed |
| 403 | Inspect reason: missing permission/download blocked vs quota; do not retry permanent errors |
| 429/5xx | Bounded exponential backoff + jitter, Retry-After, cache and retry manually |
| Audio plays but won't seek | Verify alt=media Range/206 and Media3 data source; test server range behavior |
| Stops in background | MediaSessionService foreground type/permissions, audio focus and device battery settings |
| Missing local songs | MediaStore permission or SAF access, file readable, supported codec |
| No album art | Missing/unreadable embedded tags; use waveform fallback, avoid full file scan download |
| APK won't update | Same applicationId and signing certificate, greater versionCode; don't uninstall blindly |
| Release fails signing | Check four GitHub secrets, keystore bytes, alias/password, temporary path; do not print |
| Private release inaccessible | Open GitHub while authenticated; never embed PAT |
 
Report device/SDK, app version, reproduction steps and sanitized exception/status; omit account emails, file identifiers, song names, credentials, URLs with tokens and private metadata. Don't post real audio. Check actual project quota in Google Cloud rather than assuming unlimited streaming.
