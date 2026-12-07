# Deployment and DNS — do not execute before owner approval

1. Create separate repository `realximanta/xurify-web` after approval; upload reviewed source and real npm lockfile. Configure branch protection and review CI. Use GitHub Pages source: GitHub Actions. Set required reviewers on github-pages environment if available. No Android repository changes.
2. Run workflow with deploy false, review build/test/audit evidence. Pin action references to reviewed commit SHAs before production. Run workflow manually on main with deploy true only after explicit approval. No public deploy on push/PR.
3. In the owner domain DNS provider create a CNAME record: host/name `xurify`, target `realximanta.github.io` (no scheme/path), TTL provider default or 300 seconds. Remove conflicting xurify A/AAAA/CNAME records only after checking existing usage and owner approval. If using Cloudflare, DNS-only initially. Verify domain ownership using the exact TXT challenge GitHub supplies; do not invent the token. Configure Pages custom domain `xurify.ximanta.xyz`, verify DNS, enable Enforce HTTPS after certificate issuance. Never alter the root domain. The exact provider UI and current DNS have not been checked.
4. Verify each path, canonical metadata, sitemap, robots, HTTPS, 404, social preview and certificate. GitHub Pages provides limited control over custom HTTP security headers; no claim of custom CSP/HSTS response headers. Consider a compatible host or owner-approved reverse proxy if full headers are required. No unapproved tracking.

The public/CNAME file is staged only. No domain, repo or deployment changes were made.

## Monorepo import amendment — 2026-12-07

The owner has selected the existing `realximanta/xurify` repository, with the site in `xurify-web/`. This supersedes the separate-repository instructions above. The active workflow is `.github/workflows/xurify-web.yml`; the nested workflow is retained solely as original review material and is not executed by GitHub. Website CI is path-filtered; existing Android workflows are unchanged to preserve required checks and release safety. The workflow uses a read-only token for verification and grants Pages/OIDC write access only to deployment. No Android signing secrets are referenced.

If the lockfile is absent, CI generates a real one using npm and uploads it for review; commit that exact artifact before deployment. CI must pass npm audit, TypeScript, Vite and Playwright. The owner should set repository Settings → Pages → Source: GitHub Actions; configure the custom domain and HTTPS as above, then approve the manual deployment from main. A CNAME file in the build alone does not configure GitHub Pages or DNS.
