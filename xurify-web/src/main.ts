import '@fontsource-variable/space-grotesk';
import '@fontsource-variable/manrope';
import './fonts.css';
import './afterglow.css';
import {playAfterglow} from './afterglow';

const screen = document.querySelector<HTMLImageElement>('.handset img');
const controls = document.querySelector<HTMLElement>('.switch');
if (screen && controls) {
  controls.hidden = false;
  const buttons = controls.querySelectorAll<HTMLButtonElement>('button[data-view]');
  buttons.forEach(button => button.addEventListener('click', () => {
    const player = button.dataset.view === 'player';
    const src = player ? screen.dataset.player : screen.dataset.library;
    if (!src) return;
    screen.src = src;
    screen.alt = (player ? 'Now playing' : 'Library') + ' layout from the Xurify Android design reference';
    buttons.forEach(option => option.setAttribute('aria-pressed', String(option === button)));
  }));
}
const menu = document.querySelector<HTMLDetailsElement>('.mobile-menu');
menu?.addEventListener('keydown', event => {
  if (event.key === 'Escape' && menu.open) {
    menu.open = false;
    menu.querySelector('summary')?.focus();
  }
});
menu?.querySelectorAll('a').forEach(link => link.addEventListener('click', () => { menu.open = false; }));

const stage = document.querySelector<HTMLElement>('#wave-stage');
const reduced = matchMedia('(prefers-reduced-motion: reduce)');
let stop: (() => void) | undefined;
let loading = false;
let inView = false;
let active = true;
let introPending = true;
void playAfterglow(!!stage, reduced).finally(() => { introPending = false; void start(); });
function cleanup() { stop?.(); stop = undefined; }
async function start() {
  if (!stage || introPending || !active || reduced.matches || !inView || stop || loading) return;
  loading = true;
  try {
    const module = await import('./motion');
    if (active && !introPending && !reduced.matches && inView) stop = module.mount(stage, reduced);
  } catch { /* the static artwork remains */ }
  finally { loading = false; }
}
if (stage) {
  const observer = new IntersectionObserver(([entry]) => {
    inView = !!entry?.isIntersecting;
    if (inView) void start();
  });
  observer.observe(stage);
  reduced.addEventListener('change', () => { if (reduced.matches) cleanup(); else void start(); });
  window.addEventListener('pagehide', () => { active = false; cleanup(); observer.disconnect(); });
  window.addEventListener('pageshow', () => { active = true; observer.observe(stage); void start(); });
}
