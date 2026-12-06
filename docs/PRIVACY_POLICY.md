# Xurify privacy notice — draft for implementation

Xurify is a personal, ad-free music player intended for two known users. It does not provide a public music service. Contact: xurifymusic@gmail.com. This describes intended behavior; confirm actual implementation and update before distribution.

## Google Drive access
When you connect a Google account, Google handles authentication and consent. Xurify requests read-only Drive access to find and play audio in the folder you select; the underlying permission can allow reading other accessible files, but Xurify limits its use to selected music and required account identification. The app does not request your password, upload songs, change files or sharing permissions, or sell or distribute your music.
 
## On-device data
The app stores library metadata, account identifiers, playlists, favourites, playback history, preferences, cached audio and requested offline downloads on your device. Google credentials are handled by the native authorization flow; no developer server or analytics service receives them or your music. Google Drive is contacted directly to read music and metadata. Optional manual GitHub update checks contact GitHub; those services have their own privacy policies. No ads/tracking, no sale of data, no AI training use of Drive data.
 
## Control and deletion
You can disconnect the account, revoke app authorization in Google account security, delete local downloads/cache and clear app data/uninstall. Account-specific data stays isolated and is not accessible after disconnect unless reauthorized; provide an explicit option to remove stored data. The app does not delete the original Drive files. Exclude sensitive data from automatic backups. Explain offline download retention in settings. Only use audio you are entitled to access.
 
The app's use of information received from Google APIs must adhere to Google API Services User Data Policy, including Limited Use requirements. https://developers.google.com/terms/api-services-user-data-policy . Privacy notice is not a claim of verified OAuth approval.

## Local library collections
Playlists, favourites, and up to 500 recent playback events per selected Google account are stored locally in the app database. Artist and album metadata exposed during playback may be cached for library browsing. These records are not uploaded or used for analytics. The History screen offers an account-specific Clear history control; disconnect removes that account's local library records, playlists, favourites and history. Switching accounts keeps the records separately partitioned. Missing music files are not deleted from Drive by playlist operations.


## Offline music and local import (M5 implementation)
Requested Drive downloads and user-selected local audio copies are stored in app-private, backup-excluded device storage. Local import uses Android's document picker; it does not upload, modify or remove the original file and does not request broad storage access. Download status and pending jobs are recorded locally; download requests use the verified active account and existing read-only scope. Cancelling or removing a download does not change Google Drive. Incomplete files are not offered as downloaded audio. Account changes cancel previous account's active jobs and keep explicit downloads partitioned. Confirming disconnect removes that account's local library/collections, downloads and queue and clears shared evictable streaming audio; other account downloads and local imports are not removed. The streaming cache limit can be changed or the cache cleared independently. Playback snapshot and history stay on device. Optional periodic sync and GitHub update checking are disabled by default. Manual opted-in GitHub checks request public release metadata, not your library or identity; no automatic APK installation. Device acceptance and final policy review remain required before distribution.
