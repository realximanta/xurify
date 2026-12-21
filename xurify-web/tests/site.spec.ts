import {test,expect} from '@playwright/test';
import {site} from '../site.config.mjs';
const routes=[['','Music belongs'],['features/','Your library. Your rules.'],['download/','Not released yet.'],['changelog/','Progress, not promises.'],['about/','A little more melody.'],['privacy/','Your data is yours.'],['terms/','Use it responsibly.'],['support/','Need a hand?']] as const;
const path=(route='')=>site.base+route;
// The intro has its own real-media suite. Keep baseline page/navigation checks
// independent of the eight-second film and test the post-intro experience.
test.beforeEach(async({page})=>{
 await page.addInitScript(()=>{try {sessionStorage.setItem('xurify:afterglow:v1','1');} catch {}});
});
for(const [route,heading] of routes)test(path(route)+' direct navigation, assets and refresh',async({page})=>{
 const errors:string[]=[];page.on('pageerror',e=>errors.push(e.message));
 page.on('response',r=>{if(r.status()>=400)errors.push(r.status()+' '+r.url());});
 page.on('requestfailed',r=>errors.push(r.url()+' '+r.failure()?.errorText));
 await page.emulateMedia({reducedMotion:'reduce'});
 const response=await page.goto(path(route));expect(response?.status()).toBe(200);
 await expect(page.locator('h1')).toContainText(heading,{useInnerText:true});
 await expect(page.locator('link[rel=canonical]')).toHaveAttribute('href',site.url+route);
 await expect(page.locator('meta[property="og:url"]')).toHaveAttribute('content',site.url+route);
 await expect(page.locator('meta[property="og:image"]')).toHaveAttribute('content',site.url+'social.png');
 await expect(page.locator('header img')).toBeVisible();
 expect(await page.locator('header img').evaluate((el:HTMLImageElement)=>el.complete&&el.naturalWidth>0)).toBeTruthy();
 expect(await page.locator('body').evaluate(el=>getComputedStyle(el).backgroundColor)).toBe('rgb(8, 8, 8)');
 await page.evaluate(()=>document.fonts.ready);
 expect(await page.evaluate(()=>[...document.fonts].some(f=>f.family.includes('Manrope')&&f.status==='loaded')&&[...document.fonts].some(f=>f.family.includes('Space Grotesk')&&f.status==='loaded'))).toBeTruthy();
 expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth)).toBeTruthy();
 const links=await page.locator('footer nav a').evaluateAll(els=>els.map(e=>e.getAttribute('href')));
 expect(links).toEqual(routes.map(([r])=>path(r)));
 expect((await page.reload())?.status()).toBe(200);await expect(page.locator('h1')).toContainText(heading,{useInnerText:true});
 await page.evaluate(()=>document.fonts.ready);expect(errors).toEqual([]);
});
test('release remains gated',async({page})=>{await page.goto(path('download/'));await expect(page.getByText('RELEASE PENDING')).toBeVisible();await expect(page.locator('a[href$=".apk"]')).toHaveCount(0);});
test('home navigation, keyboard and reduced motion',async({page})=>{
 await page.emulateMedia({reducedMotion:'reduce'});await page.goto(path());await expect(page.locator('.sculpture')).toBeVisible();await expect(page.locator('canvas')).toHaveCount(0);
 await page.keyboard.press('Tab');await expect(page.locator('.skip')).toBeFocused();
 await page.getByRole('link',{name:'Explore Xurify'}).click();await expect(page).toHaveURL(new RegExp(path('features/')+'$'));
 await page.getByRole('navigation',{name:'Footer'}).getByRole('link',{name:'Home'}).click();await expect(page.locator('h1')).toContainText('Music belongs',{useInnerText:true});
});
test('Three.js, Lenis and ScrollTrigger mount and respond to scroll',async({page})=>{
 const errors:string[]=[];page.on('pageerror',e=>errors.push(e.message));await page.emulateMedia({reducedMotion:'no-preference'});await page.goto(path());
 const stage=page.locator('#wave-stage');await expect(stage).toHaveClass(/enhanced/,{timeout:20000});await expect(stage.locator('canvas')).toBeVisible();await expect(page.locator('html')).toHaveClass(/lenis/);
 await page.evaluate(()=>window.scrollTo({top:Math.round(document.querySelector('.hero')!.getBoundingClientRect().height/2),behavior:'instant'}));
 await expect.poll(async()=>Number(await stage.getAttribute('data-scroll-progress'))).toBeGreaterThan(0);
 await page.emulateMedia({reducedMotion:'reduce'});await expect(stage.locator('canvas')).toHaveCount(0);await expect(stage.locator('.sculpture')).toBeVisible();expect(errors).toEqual([]);
});
test('404 recovery and metadata files',async({page,request})=>{
 await page.goto(path('404.html'));await expect(page.getByText('Nothing playing here.')).toBeVisible();await page.getByRole('link',{name:'Back to Xurify'}).click();await expect(page.locator('h1')).toContainText('Music belongs',{useInnerText:true});
 const sitemap=await request.get(path('sitemap.xml'));expect(sitemap.ok()).toBeTruthy();for(const [r] of routes)expect(await sitemap.text()).toContain('<loc>'+site.url+r+'</loc>');
 const robots=await request.get(path('robots.txt'));expect(robots.ok()).toBeTruthy();expect(await robots.text()).toContain('Sitemap: '+site.url+'sitemap.xml');
});

if(process.env.XURIFY_LIVE_TEST==='1')test('live missing page has custom 404 and valid recovery link',async({page})=>{
 const response=await page.goto(path('__xurify_missing_page__/'));expect(response?.status()).toBe(404);
 await expect(page.getByText('Nothing playing here.')).toBeVisible();
 await page.getByRole('link',{name:'Back to Xurify'}).click();await expect(page.locator('h1')).toContainText('Music belongs',{useInnerText:true});
});

test('interface study switches with keyboard and keeps illustrative labels',async({page})=>{
 await page.emulateMedia({reducedMotion:'reduce'});
 await page.goto(path());
 const screen=page.locator('.handset img');
 const player=page.getByRole('button',{name:'Now playing',exact:true});
 await player.focus();await page.keyboard.press('Enter');
 await expect(player).toHaveAttribute('aria-pressed','true');
 await expect(screen).toHaveAttribute('src',path('player.svg'));
 await expect(screen).toHaveAttribute('alt',/design reference/);
 await expect(page.locator('.device-story figcaption')).toContainText('not an app screenshot');
 await expect.poll(()=>screen.evaluate((img:HTMLImageElement)=>img.complete&&img.naturalWidth>0)).toBeTruthy();
 await page.getByRole('button',{name:'Library',exact:true}).click();
 await expect(screen).toHaveAttribute('src',path('library.svg'));
 await expect(page.getByRole('button',{name:'Library',exact:true})).toHaveAttribute('aria-pressed','true');
});
test('native mobile menu supports Escape and navigation',async({page,isMobile})=>{
 test.skip(!isMobile,'Mobile viewport only');
 await page.goto(path());const menu=page.locator('.mobile-menu');const summary=menu.locator('summary');
 await summary.click();await expect(menu).toHaveAttribute('open','');
 await page.keyboard.press('Escape');await expect(menu).not.toHaveAttribute('open','');await expect(summary).toBeFocused();
 await summary.click();await menu.getByRole('link',{name:'Privacy',exact:true}).click();await expect(page).toHaveURL(new RegExp(path('privacy/')+'$'));
});
test('WebGL failure leaves the static illustration and usable handset',async({page})=>{
 await page.addInitScript(()=>{
  const original=HTMLCanvasElement.prototype.getContext;
  Object.defineProperty(HTMLCanvasElement.prototype,'getContext',{value:function(this:HTMLCanvasElement,type:string,...args:unknown[]){
   return type.includes('webgl')?null:Reflect.apply(original,this,[type,...args]);
  }});
 });
 await page.goto(path());
 await expect(page.locator('.sculpture')).toBeVisible();await expect(page.locator('canvas')).toHaveCount(0);
 await page.getByRole('button',{name:'Now playing',exact:true}).click();
 await expect(page.locator('.handset img')).toHaveAttribute('src',path('player.svg'));
});
test('six viewport widths, all routes and screenshot evidence',async({page,isMobile},testInfo)=>{
 test.skip(isMobile,'Viewport matrix runs once');
 test.setTimeout(120000);
 await page.emulateMedia({reducedMotion:'reduce'});
 for(const width of [320,393,768,1024,1440,2560]){
  await page.setViewportSize({width,height:900});
  for(const [route] of [...routes,['404.html','']] as const){
   await page.goto(path(route));await page.evaluate(()=>document.fonts.ready);
   expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),width+' '+route).toBeTruthy();
  }
  if(width===393||width===1440){
   await page.goto(path());await page.evaluate(()=>document.fonts.ready);
   await testInfo.attach('hero-'+width,{body:await page.locator('.hero').screenshot(),contentType:'image/png'});
   await testInfo.attach('device-'+width,{body:await page.locator('.device-story').screenshot(),contentType:'image/png'});
  }
 }
});
