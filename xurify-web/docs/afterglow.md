# Afterglow integration — draft verification

Original poster and video extracted from owner-supplied HTML without transcoding.
- JPEG git blob: 1586b6509effade7d31c737060e84f69c49c388b
- MP4 git blob: abecf8e7363799e95912e2be87189dc4ccd9ce50
- MP4 SHA-256: 54a82845e8c48f154c7c22805a33af69aa412adaf77fe3babc3692066157bcea
- 1080x1920, 24 fps, H.264 + AAC, 8 seconds, 4,067,096 bytes.
- Required path: public/media/afterglow.mp4. **Missing from this draft until uploaded** (GitHub connector rejected full binary payload).
- No changes to deploy workflow or application code. Existing web PR workflow runs TypeScript, build, Playwright and Lighthouse; screenshots are attached to Playwright report.
- Startup timeout 3.5 seconds; total watchdog 14 seconds; 600ms dismissal fade. Errors, unsupported codecs, reduced motion, keyboard Escape and storage failures skip without blocking.
- Verify actual playback and all CI reports after adding original MP4. Do not merge or deploy until verified and owner-approved.
