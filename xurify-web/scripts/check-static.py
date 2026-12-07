from playwright.sync_api import sync_playwright
from http.server import ThreadingHTTPServer,SimpleHTTPRequestHandler
from functools import partial
from threading import Thread
from pathlib import Path
import json,time
root=Path(__file__).resolve().parents[1]; out=root/'review';out.mkdir(exist_ok=True)
server=ThreadingHTTPServer(('127.0.0.1',0),partial(SimpleHTTPRequestHandler,directory=str(root/'preview')));Thread(target=server.serve_forever,daemon=True).start();base=f'http://127.0.0.1:{server.server_port}'
results=[]
with sync_playwright() as p:
 b=p.chromium.launch(executable_path='/usr/bin/chromium',args=['--no-sandbox']); print('Chromium',b.version)
 for w,h in [(1440,900),(393,852),(320,700),(2560,1440)]:
  page=b.new_page(viewport={'width':w,'height':h},reduced_motion='reduce');errors=[];page.on('pageerror',lambda e:errors.append(str(e)))
  for route in ['','features','download','changelog','about','privacy','terms','support']:
   response=page.goto(base+'/'+(route+'/' if route else ''));page.reload();assert page.locator('h1').is_visible(); assert response.status==200
   width=page.evaluate('document.documentElement.scrollWidth');assert width<=w,(route,w,width)
   if route=='download':assert page.get_by_text('RELEASE PENDING').is_visible() and page.locator('a[href$=".apk"]').count()==0
   if route=='' and w in [1440,393]:page.screenshot(path=str(out/f'home-{w}.png'),full_page=True);page.screenshot(path=str(out/f'hero-{w}.png'))
   if route=='privacy' and w==393:page.screenshot(path=str(out/'privacy-393.png'),full_page=True)
   results.append({'width':w,'route':'/'+route,'status':'pass','scrollWidth':width})
  page.goto(base);page.keyboard.press('Tab');assert page.locator('.skip').evaluate('(el)=>el===document.activeElement');page.keyboard.press('Enter');page.get_by_role('link',name='Explore Xurify').click();assert '/features/' in page.url;assert not errors,errors
  page.close()
 page=b.new_page();page.goto(base+'/404.html');assert page.get_by_text('Nothing playing here.').is_visible();page.close()
 b.close()
(out/'static-results.json').write_text(json.dumps({'browser':'Chromium','route_checks':results,'keyboard_and_navigation_checks':4,'custom_404':True,'scope':'Static fallback only'},indent=2));print(f'{len(results)} route checks, 4 keyboard/navigation checks, 1 custom 404 passed')
server.shutdown()
