import {readFileSync,existsSync} from 'node:fs';
import assert from 'node:assert/strict';
import {site} from '../site.config.mjs';
if(process.argv.includes('--production')){
 assert.equal(site.url,'https://xurify.ximanta.xyz/','Production URL mismatch');
 assert.equal(site.base,'/','Production base must be /');
}
const routes=['','features/','download/','changelog/','about/','privacy/','terms/','support/'];
assert(!existsSync('dist/CNAME'),'Custom-domain CNAME must not be deployed');
assert(existsSync('dist/.nojekyll'));
for(const r of [...routes,'404.html']){
 const html=readFileSync('dist/'+(r==='404.html'?r:r+'index.html'),'utf8');
 assert(html.includes('href="'+site.url+r+'"'),'canonical '+r);
 assert(html.includes('content="'+site.url+'social.png"'),'OG image '+r);
 assert(html.includes('content="'+site.url+r+'"'),'OG URL '+r);
 if(process.argv.includes('--production')){
  assert(!html.includes('https://realximanta.github.io/xurify/'),'Old hosting URL in '+r);
  assert(!/(?:href|src)="\/xurify\//.test(html),'Old hosting base in '+r);
 }
 for(const [,url] of html.matchAll(/(?:href|src)="(\/(?!\/)[^"]*)"/g)){
  assert(url.startsWith(site.base),'Outside base: '+url);
  const local=url.slice(site.base.length).split(/[?#]/)[0];
  assert(existsSync('dist/'+(local.endsWith('/')||!local?local+'index.html':local)),'Missing '+url);
 }
}
for(const r of routes)assert(readFileSync('dist/sitemap.xml','utf8').includes('<loc>'+site.url+r+'</loc>'));
assert(readFileSync('dist/robots.txt','utf8').includes('Sitemap: '+site.url+'sitemap.xml'));
if(process.argv.includes('--production')){
 for(const f of ['sitemap.xml','robots.txt'])assert(!readFileSync('dist/'+f,'utf8').includes('https://realximanta.github.io/xurify/'),'Old URL in '+f);
}
console.log('Verified eight pages, 404, base-relative links/assets, SEO and no CNAME: '+site.url);
