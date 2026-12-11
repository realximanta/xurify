# Product requirements — Xurify v1

## Goal
Two people can listen to audio uploaded to their own Google Drive accounts with a familiar, fast, ad-free Android experience. The brother's dedicated music account may differ from his everyday phone account. No one needs to share their Drive publicly.

## User journeys
1. First open: show Home with disconnected My Google Drive card and connect action; allow local playback without login. Explain read-only access before consent. Let user choose Google account, authorize, browse folders, choose root and scan recursively.
2. Home: Drive card status and four tiles (All songs, Favourites, Playlists, Downloads), recently played, bottom Home/Search/Library/Settings. Persistent mini-player when a track is active. No fabricated music in live UI.
3. Library: songs/artists/albums/folders, sort title/artist/date added, search local cached metadata, clear source badges (Drive/local/downloaded); play all/shuffle, add to queue/playlist, favourite, download.
4. Player: full artwork, title/artist, favourite, seek/time labels, shuffle/previous/play-pause/next/repeat, download, source label, queue. Expand from mini-player; swipe/back collapses without stopping playback. Background media controls.
5. Settings: current selected music account, switch/disconnect, folder selection/rescan, cache quota/clear, downloads/storage, Wi-Fi-only sync/download preference, sleep timer, about/credits/privacy, version and GitHub updates. Confirm destructive local actions.
6. Offline: cached catalogue remains available; fully downloaded and local files playable; noncached Drive tracks clearly marked unavailable. Downloads persist separately from evictable streaming cache.

## Requirements
P0 release foundation: native app, approved UI fidelity, real account selection + read-only authorization, folder browse + recursive paginated scan, search, direct streaming/seek, background/notification/lockscreen/Bluetooth, queue/repeat/shuffle, reliable errors, signed CI APK.
P1 before v1.0 acceptance: favourites, playlists, recent history, resume, local audio, offline download management, bounded cache, metadata/artwork, sleep timer, settings/account switch, manual update checker. Any deferral requires owner approval.
Support Assamese and Devanagari Unicode in filenames, metadata, search and UI; no transliteration requirement. Support common MP3/AAC/M4A/FLAC/WAV/Ogg where Android/Media3 codec supports it. Unknown tags use filename without extension and unknown artist. Avoid guessing track language from filename.
No commercial catalogue, public sharing, streaming proxy, recommendations server, social or telemetry. No automatic full-library audio download. Local playlists only; cloud sync is out of scope.

## Folder-based Albums (owner-approved)
Drive folder IDs within each account define albums; exact immediate folder names, including the selected root, are displayed without rewriting. Empty folders are excluded. Embedded album tags remain player/search metadata, not album membership. Resync after changes; existing songs remain playable before folder metadata is populated.
