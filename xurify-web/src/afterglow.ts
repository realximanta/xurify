const sessionKey = 'xurify:afterglow:v1';
const startTimeoutMs = 3500;
const overallTimeoutMs = 14000;
const fadeMs = 600;

/** Return immediately on ineligible visits; never hide the static homepage. */
export function playAfterglow(isHome: boolean, reduced: MediaQueryList): Promise<void> {
  const done = Promise.resolve();
  try {
    if (!isHome) { sessionStorage.setItem(sessionKey, '1'); return done; }
    if (sessionStorage.getItem(sessionKey)) return done;
    sessionStorage.setItem(sessionKey, '1');
  } catch { return done; } // storage blocked: do not repeatedly interrupt navigation
  if (reduced.matches || location.hash || document.hidden ||
      (document.referrer && new URL(document.referrer).origin === location.origin)) return done;

  const dialog = document.createElement('dialog');
  const video = document.createElement('video');
  if (typeof dialog.showModal !== 'function' ||
      !video.canPlayType('video/mp4; codecs="avc1.640028, mp4a.40.2"')) return done;
  dialog.id = 'afterglow-intro';
  dialog.setAttribute('aria-label', 'Xurify — Afterglow product film');
  video.setAttribute('aria-label', 'Eight-second Xurify Android product film with instrumental soundtrack');
  video.muted = true;
  video.defaultMuted = true;
  video.autoplay = true;
  video.playsInline = true;
  video.preload = 'auto';
  video.disablePictureInPicture = true;
  // The homepage is at the site base, including subdirectory hosting.
  const media = new URL('media/', location.href);
  video.poster = new URL('afterglow.jpg', media).href;

  const controls = document.createElement('div');
  controls.className = 'afterglow-controls';
  const sound = document.createElement('button');
  sound.type = 'button';
  sound.textContent = 'Sound off';
  sound.setAttribute('aria-label', 'Sound');
  sound.setAttribute('aria-pressed', 'false');
  const skip = document.createElement('button');
  skip.type = 'button';
  skip.textContent = 'Skip intro';
  skip.autofocus = true;
  const progress = document.createElement('progress');
  progress.className = 'afterglow-progress';
  progress.setAttribute('aria-label', 'Film playback progress');
  progress.max = 8;
  progress.value = 0;
  controls.append(sound, skip);
  dialog.append(video, controls, progress);

  return new Promise<void>(resolve => {
    let dismissing = false;
    let finished = false;
    let startTimer = 0, deadline = 0, fadeTimer = 0;
    const listeners = new AbortController();
    const opts = {signal: listeners.signal};
    const root = document.documentElement;
    const cleanup = () => {
      if (finished) return;
      finished = true;
      listeners.abort();
      clearTimeout(startTimer); clearTimeout(deadline); clearTimeout(fadeTimer);
      video.pause();
      video.removeAttribute('src'); video.removeAttribute('poster'); video.load();
      if (dialog.open) dialog.close();
      dialog.remove();
      root.classList.remove('afterglow-active');
      resolve();
    };
    const dismiss = (immediate = false) => {
      if (finished) return;
      if (immediate) { cleanup(); return; }
      if (dismissing) return;
      dismissing = true;
      clearTimeout(startTimer); clearTimeout(deadline);
      video.pause();
      dialog.dataset.dismissing = '';
      fadeTimer = window.setTimeout(cleanup, fadeMs);
    };

    skip.addEventListener('click', () => dismiss(), opts);
    sound.addEventListener('click', () => {
      if (dismissing) return;
      video.muted = !video.muted;
      sound.textContent = video.muted ? 'Sound off' : 'Sound on';
      sound.setAttribute('aria-pressed', String(!video.muted));
      if (!video.muted && video.paused) void video.play().catch(() => dismiss(true));
    }, opts);
    dialog.addEventListener('cancel', event => { event.preventDefault(); dismiss(true); }, opts);
    dialog.addEventListener('close', cleanup, opts);
    video.addEventListener('playing', () => clearTimeout(startTimer), opts);
    video.addEventListener('timeupdate', () => {
      progress.max = Number.isFinite(video.duration) && video.duration > 0 ? video.duration : 8;
      progress.value = video.currentTime;
    }, opts);
    video.addEventListener('ended', () => dismiss(), opts);
    video.addEventListener('error', () => dismiss(true), opts);
    reduced.addEventListener('change', () => { if (reduced.matches) dismiss(true); }, opts);
    window.addEventListener('pagehide', () => dismiss(true), opts);
    document.addEventListener('visibilitychange', () => { if (document.hidden) dismiss(true); }, opts);

    try {
      document.body.append(dialog);
      dialog.showModal(); // native inert background and keyboard focus containment
      root.classList.add('afterglow-active');
      skip.focus({preventScroll: true});
      startTimer = window.setTimeout(() => dismiss(true), startTimeoutMs);
      deadline = window.setTimeout(() => dismiss(true), overallTimeoutMs);
      video.src = new URL('afterglow.mp4', media).href;
      void video.play().catch(() => dismiss(true));
    } catch { cleanup(); }
  });
}
