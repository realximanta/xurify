// One public URL controls the hosting origin and Vite base path.
const url = new URL(process.env.XURIFY_SITE_URL || 'https://realximanta.github.io/xurify/');
if (url.protocol !== 'https:' || url.username || url.password || url.search || url.hash ||
    !/^\/(?:[A-Za-z0-9._~-]+\/)*$/.test(url.pathname)) {
  throw new Error('XURIFY_SITE_URL must be an HTTPS site URL with a trailing slash and no query or fragment');
}
export const site = Object.freeze({ origin: url.origin, base: url.pathname, url: url.href });
