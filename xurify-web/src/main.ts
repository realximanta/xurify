import '@fontsource-variable/space-grotesk';
import '@fontsource-variable/manrope';
import './fonts.css';
const stage=document.querySelector<HTMLElement>('#wave-stage');
const reduced=matchMedia('(prefers-reduced-motion: reduce)');
if(stage && !reduced.matches){
  import('./motion').then(m=>m.mount(stage,reduced)).catch(()=>{/* static illustration remains */});
}
