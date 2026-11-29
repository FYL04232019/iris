'use strict';
// App mode, the page's side: Iris draws the page up under the status bar and says how tall that
// bar is. The page is pushed down by that much (its own background shows there, so it still looks
// whole); a bar the site pins to the top of the screen is moved down too. Browse mode: nothing.
(() => {
  if (window.top !== window) return;
  let top = 0;
  let style = null;
  const moved = new Map(); // element → its own inline top (value, priority)

  const css = () => {
    if (!top) { if (style) { style.remove(); style = null; } return; }
    if (!style) {
      style = document.createElement('style');
      style.id = 'iris-app-mode';
    }
    style.textContent = 'html{padding-top:' + top + 'px!important;scroll-padding-top:' + top + 'px!important}';
    if (!style.isConnected) (document.head || document.documentElement).appendChild(style);
  };

  const restore = () => {
    for (const [el, [v, p]] of moved) {
      if (v) el.style.setProperty('top', v, p); else el.style.removeProperty('top');
    }
    moved.clear();
  };

  // Bars pinned to the top (fixed, or sticky once stuck): whatever sits in the status bar's strip.
  const fix = () => {
    if (!top || !document.body) return;
    const y = Math.max(1, top / 2);
    for (const fx of [0.08, 0.5, 0.92]) {
      for (let el of document.elementsFromPoint(innerWidth * fx, y)) {
        for (; el && el !== document.body && el !== document.documentElement; el = el.parentElement) {
          if (moved.has(el)) continue;
          const cs = getComputedStyle(el);
          if (cs.position !== 'fixed' && cs.position !== 'sticky') continue;
          moved.set(el, [el.style.getPropertyValue('top'), el.style.getPropertyPriority('top')]);
          el.style.setProperty('top', ((parseFloat(cs.top) || 0) + top) + 'px', 'important');
        }
      }
    }
  };

  let pending = 0;
  const later = () => { if (!pending) pending = setTimeout(() => { pending = 0; fix(); }, 200); };

  const apply = (on, px) => {
    const next = on ? Math.round(px / (window.devicePixelRatio || 1)) : 0;
    if (next !== top) { restore(); top = next; }
    css();
    fix();
  };

  try {
    const port = browser.runtime.connectNative('iris');
    port.onMessage.addListener((m) => apply(!!(m && m.app), (m && m.top) || 0));
  } catch (e) { return; }

  // <head> may not exist yet at the very start: put the style back once it does.
  document.addEventListener('DOMContentLoaded', () => { css(); fix(); }, { once: true });
  addEventListener('load', fix, { once: true });
  addEventListener('scroll', later, { passive: true });
  addEventListener('resize', later);
})();
