import {defineConfig} from 'vite';
import {resolve} from 'node:path';
const routes=['features','download','changelog','about','privacy','terms','support'];
export default defineConfig({build:{rollupOptions:{input:{home:resolve('index.html'),notFound:resolve('404.html'),...Object.fromEntries(routes.map(r=>[r,resolve(r,'index.html')]))}}}});
