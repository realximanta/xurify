# Architecture

Multi-page static site: generator produces eight standalone HTML documents and 404; Vite multi-input build preserves directory/index.html paths for static refresh. All essential content and links work without JavaScript. Shared CSS uses semantic HTML and responsive editorial grids. No user input is collected. No backend, login, cookies, analytics, runtime CDN scripts, or API polling.

`src/main.ts` lazily imports `motion.ts` only on the hero and when reduced motion is not requested. Three.js uses procedural rounded boxes, directional/hemisphere lights, capped pixel ratio, resize and intersection observers, pointer easing, time-based bar scale, and GSAP/ScrollTrigger-driven camera changes. Lenis shares GSAP's ticker. The static waveform illustration remains until rendering succeeds, with resource cleanup on pagehide, context loss, or reduced-motion changes. The previous hosted desktop/mobile suite verified the animation lifecycle; the migration reruns the same checks. The current animation scope is hero only: custom GLSL, cross-section pinning, animated device, animated cloud signal and extended text reveals are not implemented. No microphone or audio access.

Release state is intentionally curated offline. Use the Android repository release list and owner approval before changing it. v1.0.0 is never a download. A future release must be stable, approved and have the expected APK and checksum; verify authenticity independently. No automated distribution.

Source references (read 2026-12-07): https://github.com/realximanta/xurify/blob/main/README.md ; /blob/main/memory.md ; /blob/main/docs/ARCHITECTURE.md ; /blob/main/docs/PRIVACY_POLICY.md ; /blob/main/docs/RELEASE_GUIDE.md ; /blob/main/docs/UI_DESIGN.md ; /blob/main/branding/logo.svg ; https://github.com/realximanta/xurify/releases . Some handoff documents describe pending review changes; website claims are deliberately qualified.

## Hosting base
The shared site.config.mjs derives Vite base and metadata from XURIFY_SITE_URL (default https://xurify.ximanta.xyz/; root base /). Build validation and browser tests use the same base. The static historical preview is root-mounted only.
