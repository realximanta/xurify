# Xurify Web — review candidate

Music belongs to you. Independent editorial website for the personal Android player Xurify, inspired by the owner's brother. Not a public music service. No approved APK is linked. The Android source, signing, OAuth, releases, repository visibility and DNS were not changed.

## Run the dependency-free review

Node 22: `npm run static`, then `python -m http.server 8080 --directory preview`. Visit `http://localhost:8080/`. This is the static fallback, not the enhanced build. The checked-in HTML can be regenerated from `scripts/generate.mjs`.

## Enhanced development (pending dependency verification)

1. Use Node 22 and npm with registry access. Run `npm install --package-lock-only`, review resolved dependencies and commit the resulting lockfile. Exact direct dependency versions in package.json are proposed, not installation-verified. If any version is unavailable, select a verified compatible patched version before locking.
2. `npm ci`, `npm audit --audit-level=high`, `npm run dev`.
3. `npm run build`, `npx playwright install --with-deps chromium`, `npm test`.
4. Review actual enhanced desktop/mobile screenshots, test WebGL/context loss, reduced motion, keyboard, refresh and Lighthouse before authorizing deployment.

No npm lockfile was fabricated. The workflow deliberately fails closed until a real lockfile is committed. Registry DNS was blocked here, and browser navigation was administratively blocked. Static screenshots are actual Chromium rendering of the generated HTML with CSS and logo inlined for review, not the Vite build. See docs/VERIFICATION.md.

## Review and launch

See docs/ARCHITECTURE.md, DESIGN.md, DEPLOYMENT.md, VERIFICATION.md. The proposed separate repository `realximanta/xurify-web` has not been created. The source ZIP is the review submission. No public deployment without owner approval. The privacy and terms pages are drafts. The only published release observed on 2026-12-07 was v1.0.0, no assets; v1.0.1 is intended but not approved. Release copy is deliberately static and must be updated manually after checking the official release and obtaining owner approval.

## Existing Android repository integration — 2026-12-07

The owner selected `realximanta/xurify`, not a separate repository. Run npm commands from `xurify-web/`. The active root workflow is `.github/workflows/xurify-web.yml`. The initial review CI can generate and upload a genuine npm lockfile if missing, but production deployment requires a committed unchanged lockfile and successful checks. See the monorepo amendment in `docs/DEPLOYMENT.md`. Existing Android files remain untouched.
