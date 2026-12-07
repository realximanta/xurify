import * as THREE from 'three';
import {RoundedBoxGeometry} from 'three/addons/geometries/RoundedBoxGeometry.js';
import {gsap} from 'gsap';
import {ScrollTrigger} from 'gsap/ScrollTrigger';
import Lenis from 'lenis';

export function mount(stage: HTMLElement, reduced: MediaQueryList): (() => void) | undefined {
  if (reduced.matches) return;
  // Small/coarse-pointer screens have a tighter render budget. Preserve the
  // silhouette and material while reducing GPU fill and multisampling work.
  const compact = matchMedia('(pointer:coarse)').matches || innerWidth < 760;
  let renderer: THREE.WebGLRenderer;
  try { renderer = new THREE.WebGLRenderer({alpha:true,antialias:!compact,powerPreference:'low-power'}); }
  catch { return; }
  gsap.registerPlugin(ScrollTrigger);
  const scene = new THREE.Scene();
  const camera = new THREE.PerspectiveCamera(33,1,.1,60);
  const group = new THREE.Group(); scene.add(group);
  const finish = new THREE.MeshStandardMaterial({color:0xa3e635,roughness:.3,metalness:.32});
  finish.onBeforeCompile = shader => {
    shader.vertexShader = 'varying vec3 vSurface;\n' + shader.vertexShader.replace('#include <begin_vertex>', '#include <begin_vertex>\nvSurface = position;');
    shader.fragmentShader = 'varying vec3 vSurface;\n' + shader.fragmentShader.replace('#include <color_fragment>', '#include <color_fragment>\nfloat bands = sin(vSurface.y * 58.0); diffuseColor.rgb *= 1.0 + 0.032 * bands / (1.0 + fwidth(vSurface.y) * 58.0);');
  };
  const bars = [20,38,58,78,58,38,20].map((height,i) => {
    const mesh = new THREE.Mesh(new RoundedBoxGeometry(.63,height/12,.95,compact ? 3 : 4,.29),finish);
    mesh.position.x = (i-3)*1.08; group.add(mesh); return mesh;
  });
  scene.add(new THREE.HemisphereLight(0xeeffd0,0x26300d,1.9));
  const key = new THREE.DirectionalLight(0xffffff,3); key.position.set(-5,7,8);
  const rim = new THREE.DirectionalLight(0xb7ff43,2.4); rim.position.set(6,-3,-5);
  scene.add(key,rim);
  renderer.setPixelRatio(Math.min(devicePixelRatio,compact ? 1 : 1.5));
  renderer.setClearColor(0,0);
  renderer.domElement.setAttribute('aria-hidden','true');
  stage.append(renderer.domElement);
  const resize = () => {
    const w=stage.clientWidth,h=stage.clientHeight;
    if (w&&h) { renderer.setSize(w,h,false); camera.aspect=w/h; camera.updateProjectionMatrix(); }
  };
  resize();
  const ro=new ResizeObserver(resize); ro.observe(stage);
  let visible=true,disposed=false;
  const io=new IntersectionObserver(([entry])=>{visible=!!entry?.isIntersecting;}); io.observe(stage);
  const aim=new THREE.Vector2();
  const pointer=(e:PointerEvent)=>{const b=stage.getBoundingClientRect();if(b.width&&b.height)aim.set((e.clientX-b.left)/b.width-.5,(e.clientY-b.top)/b.height-.5);};
  const reset=()=>{aim.set(0,0);};
  stage.addEventListener('pointermove',pointer);stage.addEventListener('pointerleave',reset);
  // Leave keyboard, touch, anchors and history to the native browser.
  const lenis=new Lenis({autoRaf:false,smoothWheel:matchMedia('(pointer:fine)').matches,anchors:false});
  lenis.on('scroll',ScrollTrigger.update);
  const state={progress:0,entrance:0};
  const animations=gsap.context(()=>{
    gsap.to(state,{entrance:1,duration:.95,ease:'power3.out'});
    gsap.to(state,{progress:1,ease:'none',scrollTrigger:{trigger:'.hero',start:'top top',end:'bottom top',scrub:true,onUpdate:s=>{stage.dataset.scrollProgress=String(s.progress);}}});
    gsap.fromTo('.signal-line',{backgroundPositionX:'0px'},{backgroundPositionX:'88px',ease:'none',scrollTrigger:{trigger:'.cloud',start:'top bottom',end:'bottom top',scrub:true}});
    gsap.fromTo('.handset',{rotationY:-17,rotationZ:5,y:14},{rotationY:4,rotationZ:-2,y:-10,ease:'none',scrollTrigger:{trigger:'.device-story',start:'top bottom',end:'bottom top',scrub:true}});
  });
  const desktop=gsap.matchMedia();
  desktop.add('(min-width: 1000px) and (min-height: 700px) and (pointer:fine)',()=>{
    gsap.fromTo('.signal',{xPercent:3},{xPercent:-2,ease:'none',scrollTrigger:{trigger:'.cloud',start:'center center',end:'+=160',pin:true,scrub:true}});
  });
  let lastFrame=0, frameRate=compact ? 24 : 45, slowFrames=0, enhanced=false;
  function tick(t:number){
    if(disposed||document.hidden)return;
    lenis.raf(t*1000);
    if(!visible || t-lastFrame < 1/frameRate)return;
    lastFrame=t;
    const p=state.progress;
    group.rotation.y+=(.34+aim.x*.6+p*.7-group.rotation.y)*.075;
    group.rotation.x+=(-.13-aim.y*.3-group.rotation.x)*.075;
    group.rotation.z=-.14+p*.12;
    group.scale.setScalar(.86+.14*state.entrance);
    bars.forEach((bar,i)=>{bar.scale.y=1+.032*Math.sin(t*1.7+i*.62)+p*.13*Math.sin(i*.8+p*4);});
    camera.position.z=Math.max(15,15/camera.aspect)-p*1.5;
    try {
      const began=performance.now();
      renderer.render(scene,camera);
      if (!enhanced) { stage.classList.add('enhanced'); enhanced=true; }
      // Back off only when actual render cost exceeds the mobile frame budget.
      if (compact && frameRate>16) {
        slowFrames=performance.now()-began>32 ? slowFrames+1 : Math.max(0,slowFrames-1);
        if (slowFrames>=3) { frameRate=16; slowFrames=0; }
      }
    } catch { dispose(); }
  }
  function lost(e:Event){e.preventDefault();dispose();}
  function dispose(){
    if(disposed)return;disposed=true;
    gsap.ticker.remove(tick);desktop.revert();animations.revert();
    lenis.destroy();ro.disconnect();io.disconnect();
    stage.removeEventListener('pointermove',pointer);stage.removeEventListener('pointerleave',reset);
    renderer.domElement.removeEventListener('webglcontextlost',lost);
    bars.forEach(b=>b.geometry.dispose());finish.dispose();renderer.dispose();
    renderer.domElement.remove();stage.classList.remove('enhanced');delete stage.dataset.scrollProgress;
  }
  renderer.domElement.addEventListener('webglcontextlost',lost);
  stage.dataset.scrollProgress='0';
  gsap.ticker.add(tick);
  return dispose;
}
