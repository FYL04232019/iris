'use strict';
// Inside a script's own page (a sandboxed frame: no extension powers): the engine, talking to the
// background through the page above (home.js), runs the one script this page is for.
(() => {
  const listeners = [];
  addEventListener('message', (e) => {
    if (e.source !== parent) return;
    listeners.forEach((f) => f(e.data));
  });
  const bg = {
    postMessage: (m) => parent.postMessage(m, '*'),
    onMessage: { addListener: (f) => listeners.push(f) },
  };
  // Leave no <script> behind: a script may check its page has none (Consora's console does).
  for (const s of [...document.scripts]) s.remove();
  globalThis.__irisEngine(bg, null, true);
  // Tell the page above the colour of this page, for the strip under the status bar.
  const tell = () => {
    const c = getComputedStyle(document.body).backgroundColor;
    const h = getComputedStyle(document.documentElement).backgroundColor;
    const color = c && c !== 'rgba(0, 0, 0, 0)' ? c : h && h !== 'rgba(0, 0, 0, 0)' ? h : '#ffffff';
    parent.postMessage({ kind: 'iris-bg', color }, '*');
  };
  addEventListener('load', () => { tell(); setTimeout(tell, 800); setTimeout(tell, 3000); });
})();
