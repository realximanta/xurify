# Design system

Canvas #080808, secondary #141414, lime #A3E635, text #F4F4F4, muted #888888. Large type, mono labels, hard-edged controls and rules, sparse asymmetrical columns. Static master waveform has seven bars of heights 20,38,58,78,58,38,20, widths 7, radius 3.5 in 108 viewport. Decorative SVG and Three.js sculptures are separate from the mark.

Typography: bundled Space Grotesk Variable and Manrope Variable via Fontsource with system fallback. Editorial rules, AMOLED surfaces, lime accent and the original mark remain shared across all pages.

The listening room is a CSS perspective handset with keyboard/touch-accessible Library and Now playing controls. Its cropped, redacted vector assets derive from branding/ui-reference.svg and are explicitly labeled as illustrations; real owner-approved captures are still pending. No real music or private metadata is shown. Native details-based mobile navigation keeps the release link and footer accessible.

Motion is lazy-loaded only on the home hero when visible and motion is permitted. One Three.js scene uses rounded geometry, a subtle local-coordinate machining shader, directional lights and responsive camera. The renderer pauses offscreen and on hidden documents, and cleanup reverts GSAP contexts and Lenis, removes observers/listeners and disposes geometry/materials. Reduced-motion and unavailable WebGL retain the SVG illustration. Desktop-only connection pinning is constrained; native touch and anchors remain available.

See VISUAL_INTEGRATION.md for source comparison, safeguards and evidence limitations.
