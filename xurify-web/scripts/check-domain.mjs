// Network checks run on hosted CI; no DNS or Pages settings are modified.
import {resolveCname,resolve4,resolve6} from 'node:dns/promises';
import {setTimeout as delay} from 'node:timers/promises';
import {site} from '../site.config.mjs';
const host=new URL(site.url).hostname;
const strict=process.argv.includes('--require-live');
const expected='realximanta.github.io';
let cnameOK=false;
for(const [label,lookup] of [['CNAME',resolveCname],['A',resolve4],['AAAA',resolve6]]){
 try{const values=await lookup(host);console.log(label,host,values.join(', '));if(label==='CNAME')cnameOK=values.some(v=>v.toLowerCase().replace(/\.$/,'')===expected);}
 catch(e){console.log(label,host,e.code||e.message);}
}
console.log('Expected DNS-only CNAME observed:',cnameOK);
let live=false;
for(let attempt=0;attempt<(strict?10:1);attempt++){
 try{
  const response=await fetch(site.url,{redirect:'follow',signal:AbortSignal.timeout(12000)});
  const html=await response.text();
  console.log('HTTPS:',response.status,response.url,'canonical:',html.includes('href="'+site.url+'"'));
  live=response.ok&&response.url===site.url&&html.includes('href="'+site.url+'"')&&html.includes('Music<br>belongs');
  if(live)break;
 }catch(e){console.log('HTTPS error:',e.message,e.cause?.code||'');}
 if(strict&&attempt<9)await delay(5000);
}
try{
 const response=await fetch('https://realximanta.github.io/xurify/',{redirect:'manual',signal:AbortSignal.timeout(12000)});
 console.log('Legacy URL:',response.status,'Location:',response.headers.get('location'));
}catch(e){console.log('Legacy URL check:',e.message,e.cause?.code||'');}
if(strict&&(!cnameOK||!live))throw Error('Live custom domain DNS or trusted HTTPS/canonical verification failed');
