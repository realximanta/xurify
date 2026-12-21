import {test, expect} from '@playwright/test';
import {site} from '../site.config.mjs';

const home = site.base;
const intro = '#afterglow-intro';
const movie = intro + ' video';
const key = 'xurify:afterglow:v1';

test('Afterglow plays original film muted, sound toggles, then fades to homepage', async ({page}, info) => {
  await page.emulateMedia({reducedMotion:'no-preference'});
  await page.goto(home);
  await expect(page.locator(intro)).toBeVisible();
  await expect(page.getByRole('button', {name:'Skip intro'})).toBeFocused();
  await expect(page.locator('#wave-stage canvas')).toHaveCount(0);
  await expect.poll(() => page.locator(movie).evaluate((v:HTMLVideoElement) => v.currentTime)).toBeGreaterThan(0.2);
  expect(await page.locator(movie).evaluate((v:HTMLVideoElement) => ({muted:v.muted,inline:v.playsInline,width:v.videoWidth,height:v.videoHeight,duration:v.duration,fit:getComputedStyle(v).objectFit}))).toEqual({muted:true,inline:true,width:1080,height:1920,duration:8,fit:'contain'});
  await page.getByRole('button',{name:'Sound',exact:true}).click();
  await expect(page.getByRole('button',{name:'Sound',exact:true})).toHaveAttribute('aria-pressed','true');
  expect(await page.locator(movie).evaluate((v:HTMLVideoElement)=>v.muted)).toBe(false);
  await page.getByRole('button',{name:'Sound',exact:true}).click();
  await expect.poll(()=>page.locator(movie).evaluate((v:HTMLVideoElement)=>v.currentTime)).toBeGreaterThan(1.5);
  await info.attach('afterglow-intro-'+info.project.name,{body:await page.screenshot(),contentType:'image/png'});
  await expect(page.locator(intro)).toHaveAttribute('data-dismissing','',{timeout:15000});
  await info.attach('afterglow-fade-'+info.project.name,{body:await page.screenshot(),contentType:'image/png'});
  await expect(page.locator(intro)).toHaveCount(0);
  await expect(page.locator('html')).not.toHaveClass(/afterglow-active/);
  await expect(page.locator('h1')).toContainText('Music');
  await expect(page.locator('#wave-stage')).toHaveClass(/enhanced/,{timeout:20000});
  await info.attach('afterglow-home-'+info.project.name,{body:await page.screenshot(),contentType:'image/png'});
  await page.reload();
  await expect(page.locator(intro)).toHaveCount(0);
  expect(await page.evaluate(k=>sessionStorage.getItem(k),key)).toBe('1');
});

test('keyboard skip and session persistence', async ({page}) => {
  await page.route('**/media/afterglow.mp4', route => { /* intentionally hold until dismissed */ void route; });
  await page.goto(home,{waitUntil:'domcontentloaded'});
  await expect(page.locator(intro)).toBeVisible();
  await page.keyboard.press('Escape');
  await expect(page.locator(intro)).toHaveCount(0);
  await page.unroute('**/media/afterglow.mp4');
  await page.reload();
  await expect(page.locator(intro)).toHaveCount(0);
});

test('skip button dismisses even when media is slow', async ({page}) => {
  await page.route('**/media/afterglow.mp4', route => { void route; });
  await page.goto(home,{waitUntil:'domcontentloaded'});
  await page.getByRole('button',{name:'Skip intro'}).click();
  await expect(page.locator(intro)).toHaveCount(0);
  await expect(page.locator('html')).not.toHaveClass(/afterglow-active/);
});

test('bounded startup timeout and media release on slow connection', async ({page}) => {
  await page.route('**/media/afterglow.mp4', route => { void route; });
  await page.goto(home,{waitUntil:'domcontentloaded'});
  await expect(page.locator(intro)).toBeVisible();
  await expect(page.locator(intro)).toHaveCount(0,{timeout:6000});
  await expect(page.getByRole('link',{name:'Explore Xurify'})).toBeVisible();
});

test('failed film never blocks navigation', async ({page}) => {
  await page.route('**/media/afterglow.mp4', route=>route.abort());
  await page.goto(home);
  await expect(page.locator(intro)).toHaveCount(0,{timeout:6000});
  await page.getByRole('link',{name:'Explore Xurify'}).click();
  await expect(page).toHaveURL(new RegExp(site.base+'features/$'));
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
