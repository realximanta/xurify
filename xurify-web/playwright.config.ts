import {defineConfig,devices} from '@playwright/test';
import {site} from './site.config.mjs';
const server='http://127.0.0.1:4173';
const live=process.env.XURIFY_LIVE_TEST==='1';
export default defineConfig({
 testDir:'tests', reporter:[['list'],['html',{open:'never'}]],
 use:{baseURL:live?site.url:server+site.base,launchOptions:{args:['--use-angle=swiftshader','--enable-unsafe-swiftshader']}},
 webServer:live?undefined:{command:'npm run preview -- --host 127.0.0.1 --port 4173 --strictPort',url:server+site.base,reuseExistingServer:false},
 projects:[
  {name:'desktop',use:{...devices['Desktop Chrome']}},
  {name:'mobile',use:{...devices['Pixel 7']}},
  // Branded Chrome provides a separate real H.264/AAC acceptance run.
  {name:'chrome-original',testMatch:'**/afterglow.spec.ts',
   grep:/Afterglow plays original film/,use:{...devices['Desktop Chrome'],channel:'chrome'}}
 ]
});
