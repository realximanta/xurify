# Google Cloud setup — A to Z

Owner-only manual configuration. Do not publish console screenshots with private details. This guide is not proof that the Console has been configured.

1. Sign into https://console.cloud.google.com/ with xurifymusic@gmail.com (project administrator, not music source). Enable account recovery/2FA. Create project Xurify; choose globally available project ID e.g. xurify-music; record privately. No hosting or service account.
2. APIs & Services > Library > Google Drive API > Enable. Confirm selected project. Inspect Quotas & System Limits / Workspace usage tier; use Standard/default unless requirements justify change. Never enable paid tier automatically.
3. Google Auth Platform > Get started / Branding: app name Xurify, official support/developer contact email, optional waveform logo PNG, privacy link if required. Use accurate details and verified domains only if required; do not invent domain. Branding requirements may differ for unverified limited apps.
4. Audience: choose External, Testing; add the actual two music account emails as test users (not necessarily project Gmail). Do NOT select irreversible Personal mode: only creator account can authorize. Internal mode requires organization. Testing grants using Drive scopes can expire after 7 days, so design reauthorization. See audience docs below.
5. Data Access: add https://www.googleapis.com/auth/drive.readonly. This restricted scope reads all accessible Drive files; app itself limits scan to chosen root and never writes. Request only scope(s) needed. If identity flow needs basic identity scopes, document separately. drive.file is narrower but does not automatically authorize arbitrary pre-existing descendants; not a drop-in replacement. Verify intended use and compliance with Google API Services User Data Policy; if restricted authorization is unavailable, consider explicitly selected files via SAF/Drive provider instead of expanding scopes or bypassing policy.
6. Clients > Create client > Android. Name Xurify Release, package com.xurify.music, SHA-1 from actual permanent release signing cert (see RELEASE_GUIDE). Create separate Android client for actual debug SHA-1, same package unless debug suffix used (register exact debug applicationId). Debug signatures vary across machines. No Web client ID, OAuth client secret, service account, API key, google-services.json or backend needed for native authorization. Do not request offline server auth code. Client ID is not a secret; native SDK matches package/certificate.
7. Confirm both accounts have private Music folder(s) and playable test audio. Upload songs with Drive app/site, not Xurify. No public sharing required. Build/install signed APK and select dedicated music account; grant consent. Confirm about.get identifies correct account, list/stream with Range and switch accounts. Test cancellation, revocation and re-consent.
8. For long-term personal use, evaluate External/In production and Google's limited-audience verification exception (fewer than 100 users, warnings may remain). Production is NOT a two-account allowlist. Keep Testing if strict Google test-user restriction matters; otherwise only move after owner approval, policy review and understanding unverified warning/user cap. Local allowlist is optional and tamperable; never publish actual email allowlist. Do not bypass consent or verification requirements. Public expansion is out of scope.
9. Monitor actual Drive API usage/errors in Console. Current quota/tier rules may change (Google documents April 1 2027 enforcement transition); do not rely on fixed historic limits. At two users cache metadata, avoid bulk downloads, back off on 403 rate limit and 429. Storage and API egress are distinct.
10. Troubleshoot: wrong project/API disabled, exact package or SHA mismatch, test account omitted, wrong account, expired grant, missing scope, files not downloadable. Compare APK cert via apksigner and Cloud client SHA; never expose access tokens in bug reports.

M2 uses the Android Google account chooser, then passes that specific account to the native AuthorizationClient for `drive.readonly`. Xurify checks that Drive's own-account email and permission ID match before binding a local library or refreshing an existing session. If Google does not return the identity fields, the app does not activate the account. No OAuth client ID or shared server credentials need to be placed in the app.

Official references (checked 2026-12-05):
- https://developer.android.com/identity/authorization
- https://support.google.com/cloud/answer/15544987
- https://support.google.com/cloud/answer/15549945
- https://support.google.com/cloud/answer/13464323
- https://developers.google.com/workspace/drive/api/guides/api-specific-auth
- https://developers.google.com/workspace/workspace-api-user-data-developer-policy
- https://developers.google.com/workspace/drive/api/guides/quotas
- https://developers.google.com/workspace/guides/quota-usage-tiers
