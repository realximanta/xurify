from playwright.sync_api import sync_playwright
from pathlib import Path
import json
root=Path(__file__).resolve().parents[1];out=root/'review';out.mkdir(exist_ok=True); preview=root/'preview';css=(preview/'style.css').read_text(); logo=(preview/'logo.svg').read_text();import base64
uri='data:image/svg+xml;base64,'+base64.b64encode(logo.encode()).decode();results=[]
with sync_playwright() as p:
 b=p.chromium.launch(executable_path='/usr/bin/chromium',args=['--no-sandbox']);version=b.version
 for w,h in [(1440,900),(393,852),(320,700),(2560,1440)]:
  page=b.new_page(viewport={'width':w,'height':h},reduced_motion='reduce')
  for route in ['','features','download','changelog','about','privacy','terms','support']:
   html=(preview/route/'index.html').read_text().replace('<link rel="stylesheet" href="/style.css">','<style>'+css+'</style>').replace('src="/logo.svg"','src="'+uri+'"');page.set_content(html);assert page.locator('h1').is_visible();width=page.evaluate('document.documentElement.scrollWidth');assert width<=w,(route,w,width)
   if route=='download':assert page.get_by_text('RELEASE PENDING').is_visible() and page.locator('a[href$=".apk"]').count()==0
   if route=='' and w in [1440,393]:page.screenshot(path=str(out/f'home-{w}.png'),full_page=True);page.screenshot(path=str(out/f'hero-{w}.png'))
   if route=='privacy' and w==393:page.screenshot(path=str(out/'privacy-393.png'),full_page=True)
   results.append({'width':w,'route':'/'+route,'status':'pass','scrollWidth':width})
  page.close()
 b.close()
(out/'static-results.json').write_text(json.dumps({'browser':'Chromium '+version,'render_checks':results,'scope':'set_content with inline stylesheet and logo; no navigation or WebGL tested'},indent=2));print(f'{len(results)} static render checks passed in Chromium {version}')
