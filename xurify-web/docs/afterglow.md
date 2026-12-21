# Afterglow integration — compatibility repair

The original poster and MP4 were extracted from owner-supplied HTML and are committed unchanged:
- JPEG Git blob: 1586b6509effade7d31c737060e84f69c49c388b.
- MP4 Git blob: abecf8e7363799e95912e2be87189dc4ccd9ce50.
- MP4 SHA-256: 54a82845e8c48f154c7c22805a33af69aa412adaf77fe3babc3692066157bcea.
- Original: 1080x1920, 24 fps, H.264 High 4.1 + AAC LC, exactly 8 seconds, 4,067,096 bytes.
- Compatibility fallback: public/media/afterglow.webm, VP9 + Opus, 1080x1920, 24 fps, 8.008 seconds, 812,023 bytes; SHA-256 0efb17c31c603be2ddfc826c4ee858c04d79ef9e393b8c7227cbf1e4d1e04066.
- Fallback generated from the SHA-256-verified original using FFmpeg: `ffmpeg -i afterglow.mp4 -c:v libvpx-vp9 -crf 35 -b:v 0 -pix_fmt yuv420p -row-mt 1 -threads 4 -deadline good -cpu-used 3 -c:a libopus -b:a 80k afterglow.webm`. Full decode passed.

PR #18 was merged with the MP4 already present, but run 50724791294 failed eight intro tests while 36 passed. The dialog was absent on both desktop and mobile. Run 50774225522 subsequently confirmed that bundled Chromium reports an empty exact H.264/AAC capability while branded Chrome reports "probably". The old codec-specific gate therefore skipped the entire intro in bundled Chromium; the compatibility repair prefers MP4, falls back to WebM when unavailable or when a source fails before playback, and records codec capability diagnostics in CI. Both encodings share the existing 3.5 s startup budget and 14 s watchdog. The film's natural end and Skip retain the 600 ms fade. Unsupported media, reduced motion, storage failure and other errors leave the homepage usable.

The browser suite checks real decoding, duration and dimensions; actual media bytes; WebM selection and request failure; skip, fade and session navigation. Bundled Chromium runs desktop and mobile tests. An additional branded Chrome project asserts that the original MP4, not WebM, actually plays. Baseline site tests explicitly bypass the once-per-session overlay, independently exercising the existing post-intro website. Run 50774225522 passed 51/55 tests with two intentional skips; both remaining failures missed the short fade attribute on desktop/Chrome after genuine playback. The revised test observes the native ended event and persistently records fade/removal timestamps in the browser to verify natural completion and fade duration. Latest exact-head CI remains pending; manual Pages deployment remains owner-gated. No Android, Windows, release, DNS or signing changes.
