import {defineConfig,devices} from '@playwright/test';
import {site} from './site.config.mjs';
const server='http://127.0.0.1:4173';
export default defineConfig({
 testDir:'tests', reporter:[['list'],['html',{open:'never'}]],
 use:{baseURL:server+site.base,launchOptions:{args:['--use-angle=swiftshader','--enable-unsafe-swiftshader']}},
 webServer:{command:'npm run preview -- --host 127.0.0.1 --port 4173 --strictPort',url:server+site.base,reuseExistingServer:false},
 projects:[{name:'desktop',use:{...devices['Desktop Chrome']}},{name:'mobile',use:{...devices['Pixel 7']}}]
});
