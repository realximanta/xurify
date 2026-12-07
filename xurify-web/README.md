# Xurify Web
Independent static editorial website for the personal Android player. No approved APK is linked. All commands run from `xurify-web/` in the existing Android repository.
## Development
Node 22: `npm ci`, `npm run dev` (open the printed root URL). For production verification: `npm audit --audit-level=high`, `npm run check`, `npm run build`, `node scripts/verify-build.mjs`, `npx playwright install --with-deps chromium`, `npm test`. Preview the compiled site with `npm run preview` at /.
The permanent default is https://xurify.ximanta.xyz/ (base /). For local development or fallback builds only, set XURIFY_SITE_URL to another HTTPS URL with trailing slash, e.g. https://realximanta.github.io/xurify/. Production CI pins the custom domain and ignores any repository variable. The static review preview remains a root-mounted fallback: `npm run static`, then `python -m http.server 8080 --directory preview`. Existing review screenshots are historical.
## Deployment
See [deployment guide](docs/DEPLOYMENT.md). Only the repository-level workflow is active. Public deployment requires explicit approval, manual dispatch from main with deploy=true, and GitHub Pages configured for GitHub Actions. No DNS or Android changes. Release information is curated and remains pending approval.
