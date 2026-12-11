# Approved UI specification

Owner explicitly approved the two-screen dark mock-up on 2026-12-05 and asked for it to be reproduced closely. See [vector reference](../branding/ui-reference.svg), a redrawn layout reference, not a screenshot or runnable app. Preserve its hierarchy, spacing, icons and colors; minor adaptations for actual device dimensions, system insets and accessibility are expected.

## Design tokens (implementation defaults)
AMOLED base #000000; content surface #101010; tiles #222222; divider #303030; artwork fallback #192719; primary #A3E635; text #F5F5F5; secondary #A7A7A7; inactive #BDBDBD; progress rail #444444. System icons follow dark theme. Use rounded cards 12–16dp, mini player 12dp, artwork 12dp, no gradients, no decorative shadows. Use system sans (Roboto) with script fallback. Brand lime is accent only; primary play button lime with black glyph. Avoid dynamic color overrides.
Reference layout uses ~360dp wide screen, 16dp horizontal gutter, 12dp section spacing, 8dp tile gap. Heading 20sp semibold, title 18–20sp, normal 14–16sp, metadata 12–14sp. Minimum interactive hit area 48dp, contrast and TalkBack labels; allow font scaling and scroll. No hardcoded screen pixels.

## Home
Top row: compact waveform + Xurify in lime left, settings gear right. Below: Your library heading; full-width My Google Drive tile with lime outline cloud and status line. Two columns x two rows: All songs (music), Favourites (heart), Playlists (list music), Downloads (download). Icon above label, dark rounded surface. Recently played heading then rows with small rounded artwork, title and trailing overflow menu. Empty states show honest explanatory text, not demo songs. Bottom navigation four equally spaced outline icons: Home (lime active), Search, Library, Settings. Include accessible labels (visually unobtrusive if needed). Mini-player appears immediately above navigation only during active/paused session; use compact art/title and play/pause, tap to expand.
Drive tile routes to connect/folder management. Library and Search use same surface rhythm. Navigation selection restores state and avoids duplicate stacks.

## Now playing
Top bar: down chevron left, centered NOW PLAYING (small muted uppercase), overflow right. Large square art fills content width, rounded; fallback dark green square with centered seven-bar lime waveform at ~50–55% width. Real embedded art replaces fallback. Below artwork: title (Mayabini in reference), artist (Zubeen Garg in reference), heart aligned right. Seek rail with lime progress, elapsed left and duration right. Controls row: shuffle, previous, circular lime play/pause (56–64dp), next, repeat; enabled shuffle/repeat lime; repeat-one distinguished. Bottom row: download, centered source label Google Drive / Local / Downloaded, queue. Support disabled/unknown-duration seek, buffering indicator, pending download and error/retry. Preserve vertical composition; scroll on short screens. Use example tracks only in previews/test data, never ship audio.
 
## Extra screens
Onboarding/connect, account selector, folder browser, list tabs, search, playlist editor, queue sheet, downloads, settings and error states should share tokens; no generic white Material cards. Dark-only default; additional theme optional later. Material 3 components can be customized; don't imitate Spotify logo/assets or claim affiliation.
 
## Branding
Use branding/logo.svg as master; XML resources in app/src/main/res. Exact rounded bars in 108 viewport at x=12+13i, width=7, y=(108-h)/2. The transparent mark is used on colored backgrounds; full logo has black background. Adaptive launcher foreground scaled to 75% around center for safe crop; themed icon same mark rendered monochrome by Android. In-app vector uses original geometry. Don't stretch, rotate, recolor or animate the static logo without approval.
 
## Acceptance
Compare Home and Player screenshots at 360/393dp widths, default text scale, then at large font and smaller screen. Verify section order, title position, 2x2 tiles, row density, primary color, artwork square, control order and contrast. Document screenshots with synthetic content. Owner signs off on visual differences before v1.0.

Albums reuse the existing collection list with lime album icon, exact folder name, track count and parent-path distinction for duplicate names. Album detail reuses song rows and Play all; missing migrated folder metadata prompts a Drive sync.
