import {test, expect} from '@playwright/test';
import {createHash} from 'node:crypto';
import {site} from '../site.config.mjs';

const home = site.base;
const intro = '#afterglow-intro';
const movie = intro + ' video';
const key = 'xurify:afterglow:v1';
const mediaRoute = '**/media/afterglow.{mp4,webm}';
type IntroTrace = {endedAt: number; fadeAt: number; removedAt: number; videoTime: number; duration: number};

// Keep eligibility explicit and let the browser perform genuine media decoding.
test.beforeEach(async ({page}) => {
  await page.bringToFront();
  await page.emulateMedia({reducedMotion:'no-preference'});
});

test('Afterglow plays original film muted, sound toggles, then fades to homepage', async ({page}, info) => {
  await page.emulateMedia({reducedMotion:'no-preference'});
  // Record actual events at browser speed rather than polling for a transient
  // 600ms DOM attribute with Playwright's eventual 1s backoff.
  await page.addInitScript(() => {
    const trace = {endedAt:0,fadeAt:0,removedAt:0,videoTime:0,duration:0};
    Object.defineProperty(window,'__afterglowTrace',{value:trace});
    document.addEventListener('ended',event=>{
      const video = event.target;
      if (video instanceof HTMLVideoElement && video.closest('#afterglow-intro')) {
        trace.endedAt=performance.now(); trace.videoTime=video.currentTime; trace.duration=video.duration;
      }
    },true);
    const observer = new MutationObserver(records=>{
      for (const record of records) {
        if (record.attributeName==='data-dismissing' &&
            record.target instanceof HTMLElement && record.target.id==='afterglow-intro') {
          trace.fadeAt ||= performance.now();
        }
      }
      if (trace.fadeAt && !document.getElementById('afterglow-intro')) {
        trace.removedAt=performance.now(); observer.disconnect();
      }
    });
    observer.observe(document,{subtree:true,childList:true,attributes:true,attributeFilter:['data-dismissing']});
  });
  await page.goto(home,{waitUntil:'domcontentloaded'});
  const capabilities = await page.evaluate(() => {
    const video = document.createElement('video');
    return {visibility:document.visibilityState, mp4:video.canPlayType('video/mp4'),
      exactMP4:video.canPlayType('video/mp4; codecs="avc1.640029, mp4a.40.2"'),
      webm:video.canPlayType('video/webm; codecs="vp9, opus"')};
  });
  console.log('Afterglow capabilities', info.project.name, JSON.stringify(capabilities));
  await expect(page.locator(intro),JSON.stringify(capabilities)).toBeVisible();
  await expect(page.getByRole('button', {name:'Skip intro'})).toBeFocused();
  await expect(page.locator('#wave-stage canvas')).toHaveCount(0);
  await expect.poll(() => page.locator(movie).evaluate((v:HTMLVideoElement) => v.currentTime)).toBeGreaterThan(0.2);
  const media = await page.locator(movie).evaluate((v:HTMLVideoElement) => ({muted:v.muted,inline:v.playsInline,width:v.videoWidth,height:v.videoHeight,duration:v.duration,fit:getComputedStyle(v).objectFit,src:v.currentSrc}));
  expect(media).toMatchObject({muted:true,inline:true,width:1080,height:1920,fit:'contain'});
  expect(media.duration).toBeCloseTo(8,1);
  expect(media.src).toMatch(/\/media\/afterglow\.(mp4|webm)$/);
  if (info.project.name === 'chrome-original') expect(media.src).toMatch(/\/afterglow\.mp4$/);
  await page.getByRole('button',{name:'Sound',exact:true}).click();
  await expect(page.getByRole('button',{name:'Sound',exact:true})).toHaveAttribute('aria-pressed','true');
  expect(await page.locator(movie).evaluate((v:HTMLVideoElement)=>v.muted)).toBe(false);
  await page.getByRole('button',{name:'Sound',exact:true}).click();
  await expect.poll(()=>page.locator(movie).evaluate((v:HTMLVideoElement)=>v.currentTime)).toBeGreaterThan(1.5);
  await info.attach('afterglow-intro-'+info.project.name,{body:await page.screenshot(),contentType:'image/png'});
  const readTrace = () => page.evaluate(() => Object.getOwnPropertyDescriptor(window,'__afterglowTrace')!.value as IntroTrace);
  await expect.poll(async()=> (await readTrace()).fadeAt,{timeout:15000,intervals:[50,100,100]}).toBeGreaterThan(0);
  if (await page.locator(intro+'[data-dismissing]').count()) {
    await info.attach('afterglow-fade-'+info.project.name,{body:await page.screenshot(),contentType:'image/png'});
  }
  await expect(page.locator(intro)).toHaveCount(0);
  const trace = await readTrace();
  expect(trace.endedAt).toBeGreaterThan(0);
  expect(trace.videoTime).toBeCloseTo(trace.duration,1);
  expect(trace.fadeAt).toBeGreaterThanOrEqual(trace.endedAt);
  expect(trace.removedAt-trace.fadeAt).toBeGreaterThanOrEqual(500);
  console.log('Afterglow natural completion',info.project.name,JSON.stringify(trace));
  await expect(page.locator('html')).not.toHaveClass(/afterglow-active/);
  await expect(page.locator('h1')).toContainText('Music');
  await expect(page.locator('#wave-stage')).toHaveClass(/enhanced/,{timeout:20000});
  await info.attach('afterglow-home-'+info.project.name,{body:await page.screenshot(),contentType:'image/png'});
  await page.reload();
  await expect(page.locator(intro)).toHaveCount(0);
  expect(await page.evaluate(k=>sessionStorage.getItem(k),key)).toBe('1');
});

test('keyboard skip and session persistence', async ({page}) => {
  await page.route(mediaRoute, route => { /* intentionally hold until dismissed */ void route; });
  await page.goto(home,{waitUntil:'domcontentloaded'});
  await expect(page.locator(intro)).toBeVisible();
  await page.keyboard.press('Escape');
  await expect(page.locator(intro)).toHaveCount(0);
  await page.unroute(mediaRoute);
  await page.reload();
  await expect(page.locator(intro)).toHaveCount(0);
});

test('skip button dismisses even when media is slow', async ({page}) => {
  await page.route(mediaRoute, route => { void route; });
  await page.goto(home,{waitUntil:'domcontentloaded'});
  await page.getByRole('button',{name:'Skip intro'}).click();
  await expect(page.locator(intro)).toHaveCount(0);
  await expect(page.locator('html')).not.toHaveClass(/afterglow-active/);
});

test('bounded startup timeout and media release on slow connection', async ({page}) => {
  await page.route(mediaRoute, route => { void route; });
  await page.goto(home,{waitUntil:'domcontentloaded'});
  await expect(page.locator(intro)).toBeVisible();
  await expect(page.locator(intro)).toHaveCount(0,{timeout:6000});
  await expect(page.getByRole('link',{name:'Explore Xurify'})).toBeVisible();
});

test('failed film never blocks navigation', async ({page}) => {
  const attempted: string[] = [];
  await page.route(mediaRoute, route=>{attempted.push(route.request().url()); return route.abort();});
  await page.goto(home,{waitUntil:'domcontentloaded'});
  await expect.poll(()=>attempted.length).toBeGreaterThan(0);
  await expect(page.locator(intro)).toHaveCount(0,{timeout:6000});
  await page.getByRole('link',{name:'Explore Xurify'}).click();
  await expect(page).toHaveURL(new RegExp(site.base+'features/$'));
});

test('original MP4 is byte-for-byte preserved and fallback is served', async ({request}) => {
  for (const [filename,hash] of [
    ['afterglow.mp4','54a82845e8c48f154c7c22805a33af69aa412adaf77fe3babc3692066157bcea'],
    ['afterglow.webm','0efb17c31c603be2ddfc826c4ee858c04d79ef9e393b8c7227cbf1e4d1e04066'],
  ]) {
    const response = await request.get(home+'media/'+filename);
    expect(response.ok()).toBeTruthy();
    expect(createHash('sha256').update(await response.body()).digest('hex')).toBe(hash);
  }
});

test('WebM really decodes when MP4 codecs are unavailable', async ({page}) => {
  // Change the capability report only; never stub play(), events or currentTime.
  await page.addInitScript(() => {
    const original = HTMLMediaElement.prototype.canPlayType;
    HTMLMediaElement.prototype.canPlayType = function(type: string) {
      return type.includes('video/mp4') ? '' : original.call(this,type);
    };
  });
  await page.goto(home,{waitUntil:'domcontentloaded'});
  await expect(page.locator(intro)).toBeVisible();
  await expect.poll(()=>page.locator(movie).evaluate((v:HTMLVideoElement)=>v.currentTime)).toBeGreaterThan(0.2);
  const media = await page.locator(movie).evaluate((v:HTMLVideoElement)=>({src:v.currentSrc,width:v.videoWidth,height:v.videoHeight,duration:v.duration}));
  expect(media.src).toMatch(/\/afterglow\.webm$/);
  expect(media).toMatchObject({width:1080,height:1920});
  expect(media.duration).toBeCloseTo(8,1);
  await page.getByRole('button',{name:'Skip intro'}).click();
  await expect(page.locator(intro)).toHaveCount(0);
});

test('an MP4 request failure falls back to actual WebM playback', async ({page}) => {
  await page.route('**/media/afterglow.mp4',route=>route.abort());
  await page.goto(home,{waitUntil:'domcontentloaded'});
  await expect(page.locator(intro)).toBeVisible();
  await expect.poll(()=>page.locator(movie).evaluate((v:HTMLVideoElement)=>v.currentTime)).toBeGreaterThan(0.2);
  expect(await page.locator(movie).evaluate((v:HTMLVideoElement)=>v.currentSrc)).toMatch(/\/afterglow\.webm$/);
  await page.getByRole('button',{name:'Skip intro'}).click();
  await expect(page.locator(intro)).toHaveCount(0);
});

test('unsupported media does not request film or block the homepage', async ({page}) => {
  const requested: string[] = [];
  page.on('request',r=>{if(r.url().includes('/media/afterglow.')) requested.push(r.url());});
  await page.addInitScript(()=>{HTMLMediaElement.prototype.canPlayType = ()=>'';});
  await page.goto(home);
  await expect(page.locator(intro)).toHaveCount(0);
  await expect(page.getByRole('link',{name:'Explore Xurify'})).toBeVisible();
  expect(requested).toEqual([]);
});

test('reduced motion and internal navigation do not request film', async ({page}) => {
  const media: string[] = [];
  page.on('request',r=>{if(r.url().includes('/media/afterglow.')) media.push(r.url());});
  await page.emulateMedia({reducedMotion:'reduce'});
  await page.goto(home);
  await expect(page.locator(intro)).toHaveCount(0);
  await page.evaluate(k=>sessionStorage.removeItem(k),key);
  await page.emulateMedia({reducedMotion:'no-preference'});
  await page.goto(site.base+'features/');
  await expect(page.locator(intro)).toHaveCount(0);
  await page.getByRole('navigation',{name:'Footer'}).getByRole('link',{name:'Home'}).click();
  await expect(page.locator(intro)).toHaveCount(0);
  expect(media).toEqual([]);
});

test('no JavaScript leaves homepage and navigation usable', async ({browser}) => {
  const context = await browser.newContext({javaScriptEnabled:false,baseURL:process.env.XURIFY_LIVE_TEST==='1'?site.url:'http://127.0.0.1:4173'});
  try {
    const page = await context.newPage();
    await page.goto(home);
    await expect(page.locator(intro)).toHaveCount(0);
    await page.getByRole('link',{name:'Explore Xurify'}).click();
    await expect(page).toHaveURL(new RegExp(site.base+'features/$'));
  } finally { await context.close(); }
});
