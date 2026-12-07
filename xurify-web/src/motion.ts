import * as THREE from 'three';
import {RoundedBoxGeometry} from 'three/addons/geometries/RoundedBoxGeometry.js';
import {gsap} from 'gsap';
import {ScrollTrigger} from 'gsap/ScrollTrigger';
import Lenis from 'lenis';
export function mount(stage:HTMLElement,reduced:MediaQueryList):void {
 if(reduced.matches)return;
 let renderer:THREE.WebGLRenderer;
 try{renderer=new THREE.WebGLRenderer({alpha:true,antialias:true,powerPreference:'low-power'});}catch{return;}
 gsap.registerPlugin(ScrollTrigger);
 const scene=new THREE.Scene(); const camera=new THREE.PerspectiveCamera(35,1,.1,100);camera.position.set(0,0,19);
 const group=new THREE.Group();scene.add(group); const heights=[20,38,58,78,58,38,20];
 const material=new THREE.MeshStandardMaterial({color:0xa3e635,roughness:.27,metalness:.28});
 const bars=heights.map((h,i)=>{const mesh=new THREE.Mesh(new RoundedBoxGeometry(.66,h/12,.9,4,.32),material);mesh.position.x=(i-3)*1.15;group.add(mesh);return mesh;});
 scene.add(new THREE.HemisphereLight(0xeaffcb,0x222222,2.3));
 const key=new THREE.DirectionalLight(0xffffff,3.2);key.position.set(-5,7,8);scene.add(key);
 const rim=new THREE.DirectionalLight(0xb7ff43,2);rim.position.set(6,-3,-5);scene.add(rim);
 renderer.setPixelRatio(Math.min(devicePixelRatio,1.5));renderer.setClearColor(0x000000,0);renderer.domElement.setAttribute('aria-hidden','true');stage.append(renderer.domElement);
 const size=()=>{const w=stage.clientWidth,h=stage.clientHeight;if(w&&h){renderer.setSize(w,h,false);camera.aspect=w/h;camera.updateProjectionMatrix();}};size();const ro=new ResizeObserver(size);ro.observe(stage);
 let visible=true, disposed=false, px=0,py=0;const io=new IntersectionObserver(e=>{visible=e[0]?.isIntersecting??false;});io.observe(stage);
 const pointer=(e:PointerEvent)=>{const b=stage.getBoundingClientRect();px=(e.clientX-b.left)/b.width-.5;py=(e.clientY-b.top)/b.height-.5;};const reset=()=>{px=0;py=0;};stage.addEventListener('pointermove',pointer);stage.addEventListener('pointerleave',reset);
 const lenis=new Lenis({autoRaf:false,smoothWheel:true,anchors:true});lenis.on('scroll',ScrollTrigger.update);
 const state={scroll:0,entrance:0};const entrance=gsap.to(state,{entrance:1,duration:1.25,ease:'power3.out'});const trigger=ScrollTrigger.create({trigger:'.hero',start:'top top',end:'bottom top',onUpdate:s=>{state.scroll=s.progress;stage.dataset.scrollProgress=String(s.progress);}});
 const tick=(t:number)=>{if(disposed||document.hidden)return;lenis.raf(t*1000);if(!visible)return;group.rotation.y+=(px*.5+.25+state.scroll*.7-group.rotation.y)*.055;group.rotation.x+=(-py*.25-.1-group.rotation.x)*.055;group.rotation.z=-.1;group.scale.setScalar(.85+.15*state.entrance);camera.position.z=19-state.scroll*3;bars.forEach((b,i)=>{b.scale.y=1+Math.sin(t*1.9+i*.7)*.035+Math.sin(i*.85+state.scroll*4)*state.scroll*.18;});renderer.render(scene,camera);};
 function cleanup(){if(disposed)return;disposed=true;gsap.ticker.remove(tick);entrance.kill();trigger.kill();lenis.destroy();ro.disconnect();io.disconnect();stage.removeEventListener('pointermove',pointer);stage.removeEventListener('pointerleave',reset);reduced.removeEventListener('change',onReduced);window.removeEventListener('pagehide',cleanup);renderer.domElement.removeEventListener('webglcontextlost',lost);bars.forEach(b=>b.geometry.dispose());material.dispose();renderer.dispose();renderer.domElement.remove();stage.classList.remove('enhanced');delete stage.dataset.scrollProgress;}
 const onReduced=()=>{if(reduced.matches)cleanup();};const lost=(e:Event)=>{e.preventDefault();cleanup();};reduced.addEventListener('change',onReduced);renderer.domElement.addEventListener('webglcontextlost',lost);window.addEventListener('pagehide',cleanup,{once:true});
 try{renderer.render(scene,camera);stage.classList.add('enhanced');gsap.ticker.add(tick);}catch{cleanup();return;}

}
