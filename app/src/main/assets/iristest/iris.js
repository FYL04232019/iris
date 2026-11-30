'use strict';
// Iris's script in every page (and frame): app mode's room under the status bar (top page only),
// and the userscript engine.
(() => {
  if (globalThis.__iris) return;
  globalThis.__iris = true;

  let nativePort = null;
  if (window.top === window) {

  let top = 0;
  // The status bar's height in the page's own CSS pixels: on a page shown zoomed out (made for
  // computers) these are smaller than the screen's, so the room left must be larger. The zoom the
  // page opened at, not a zoom the user pinches to (that would shift the page as they zoom).
  let fit = 1;
  const room = () => top / fit;
  const measure = () => {
    const k = window.visualViewport && visualViewport.scale > 0 ? visualViewport.scale : 1;
    if (Math.abs(k - fit) > 0.02) { fit = k; return true; }
    return false;
  };
  let style = null;
  const moved = new Map(); // element → its own inline top (value, priority)

  // App mode: the status bar is covered in the page's own colour, solid, and a band 8px below it
  // fades from that colour to clear, so what scrolls up fades into the page instead of being cut or
  // blurred (as chat apps do under their title bar). Clicks pass through; it lives in a closed shadow
  // root with no text, so scripts reading or clicking the page never meet it.
  let veil = null;
  let veilInner = null;
  let veilTint = null;
  const pageColor = () => {
    const pick = (el) => {
      if (!el) return null;
      const c = getComputedStyle(el).backgroundColor;
      return c && c !== 'transparent' && !/rgba\(\s*0,\s*0,\s*0,\s*0\s*\)/.test(c) ? c : null;
    };
    return pick(document.body) || pick(document.documentElement) || 'rgb(255, 255, 255)';
  };
  // The colour right under the status bar: the first thing there with a colour of its own (its
  // background colour; a gradient's first colour; a picture's average along its top), else the page's.
  const pictures = new Map(); // picture address → its colour ('' while being worked out)
  const pictureColor = (u) => {
    if (pictures.has(u)) return pictures.get(u) || null;
    pictures.set(u, '');
    (async () => {
      const blob = await get(u);
      if (!blob) return;
      const img = await createImageBitmap(blob);
      const c = document.createElement('canvas');
      c.width = 16; c.height = 4;
      const g = c.getContext('2d');
      g.drawImage(img, 0, 0, img.width, Math.max(1, img.height / 4), 0, 0, 16, 4);
      const d = g.getImageData(0, 0, 16, 4).data;
      let r = 0, gg = 0, b = 0, n = 0;
      for (let i = 0; i < d.length; i += 4) { if (d[i + 3] < 128) continue; r += d[i]; gg += d[i + 1]; b += d[i + 2]; n++; }
      if (!n) return;
      pictures.set(u, 'rgb(' + Math.round(r / n) + ', ' + Math.round(gg / n) + ', ' + Math.round(b / n) + ')');
      place();
    })().catch(() => {});
    return null;
  };
  const colorUnder = () => {
    const y = Math.max(1, room() + 1);
    let el = null;
    for (const e of document.elementsFromPoint(innerWidth / 2, y)) { if (e !== veil) { el = e; break; } }
    for (let e = el; e; e = e.parentElement) {
      const cs = getComputedStyle(e);
      const bi = cs.backgroundImage;
      if (bi && bi !== 'none') {
        const url = /url\(["']?([^"')]+)["']?\)/.exec(bi);
        if (url) { const c = pictureColor(new URL(url[1], location.href).href); if (c) return c; }
        else { const first = /rgba?\([^)]+\)|#[0-9a-f]{3,8}/i.exec(bi); if (first) return first[0]; }
      }
      const c = cs.backgroundColor;
      if (c && c !== 'transparent' && !/rgba\(\s*0,\s*0,\s*0,\s*0\s*\)/.test(c)) return c;
    }
    return pageColor();
  };

  const frost = () => {
    if (!top) { if (veil) { veil.remove(); veil = null; veilInner = null; veilTint = null; } return; }
    if (!veil) {
      veil = document.createElement('iris-veil');
      veil.setAttribute('aria-hidden', 'true');
      const root = veil.attachShadow({ mode: 'closed' });
      veilInner = document.createElement('div');
      veilTint = document.createElement('div');
      root.append(veilInner, veilTint);
    }
    if (!veil.isConnected) document.documentElement.appendChild(veil);
    place();
  };
  // Sized to the screen, not the page: a page made for computers is shown zoomed out (or the user
  // zooms), and its CSS pixels are then smaller than the screen's. The strip follows what is shown.
  const place = () => {
    if (!veil) return;
    const vv = window.visualViewport;
    const k = vv && vv.scale > 0 ? vv.scale : 1;
    const x = vv ? vv.offsetLeft : 0, y = vv ? vv.offsetTop : 0, w = vv ? vv.width : innerWidth;
    veil.style.cssText = 'all:initial;position:fixed;left:' + x + 'px;top:' + y + 'px;width:' + w + 'px;' +
      'height:' + ((top + 8) / k) + 'px;z-index:2147483647;pointer-events:none;display:block;contain:size layout style';
    const c = colorUnder();
    veilInner.style.cssText = 'position:absolute;top:0;bottom:0;left:' + (-20 / k) + 'px;right:' + (-20 / k) + 'px;pointer-events:none;' +
      'background:linear-gradient(to bottom,' + c + ' 0,' + c + ' ' + (top / k) + 'px,transparent 100%)';
    veilTint.style.cssText = 'display:none';
  };
  let placing = 0;
  const placeSoon = () => { if (!placing) placing = requestAnimationFrame(() => { placing = 0; place(); }); };
  if (window.visualViewport) {
    visualViewport.addEventListener('resize', placeSoon);
    visualViewport.addEventListener('scroll', placeSoon);
  }

  const css = () => {
    frost();
    if (!top) { if (style) { style.remove(); style = null; } return; }
    if (!style) {
      style = document.createElement('style');
      style.id = 'iris-app-mode';
    }
    // A clear top border on <html>, and <html> the box positioned things are placed in: what is laid
    // out normally and what is pinned by coordinates from the page's top (a logo on a banner) both
    // move down together. (Padding moved only the first: the logo was left behind, off its banner.)
    style.textContent = 'html{position:relative!important;border-top:' + room() + 'px solid transparent!important;' +
      'scroll-padding-top:' + room() + 'px!important}';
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
    const y = Math.max(1, room() / 2);
    for (const fx of [0.08, 0.5, 0.92]) {
      for (let el of document.elementsFromPoint(innerWidth * fx, y)) {
        if (el === veil) continue;
        for (; el && el !== document.body && el !== document.documentElement; el = el.parentElement) {
          if (moved.has(el)) continue;
          const cs = getComputedStyle(el);
          if (cs.position !== 'fixed' && cs.position !== 'sticky') continue;
          moved.set(el, [el.style.getPropertyValue('top'), el.style.getPropertyPriority('top')]);
          el.style.setProperty('top', ((parseFloat(cs.top) || 0) + room()) + 'px', 'important');
        }
      }
    }
  };

  let pending = 0;
  const later = () => { if (!pending) pending = setTimeout(() => { pending = 0; fix(); if (veil && !veil.isConnected) frost(); else place(); }, 200); };

  const apply = (on, px) => {
    const next = on ? Math.round(px / (window.devicePixelRatio || 1)) : 0;
    if (next !== top) { restore(); top = next; }
    css();
    fix();
  };

  try {
    nativePort = browser.runtime.connectNative('iris');
    nativePort.onMessage.addListener((m) => {
      if (m && 'app' in m) apply(!!m.app, m.top || 0);
      if (m && m.needIcon) iconSoon();
    });
  } catch (e) { nativePort = null; }

  // The site's icon for the home page, taken here, in the page: Iris fetching it on its own is
  // turned away by sites behind a check (Cloudflare and the like), the page itself is past it.
  // Only when Iris asks (a site on the home page with no icon yet). Best first: apple-touch-icon,
  // then the largest <link rel=icon>, then /favicon.ico; drawn at 128 px, sent as PNG.
  let iconAsked = false;
  const iconSoon = () => {
    if (iconAsked) return;
    iconAsked = true;
    const go = () => setTimeout(() => { takeIcon().catch(() => {}); }, 800);
    if (document.readyState === 'complete') go(); else addEventListener('load', go, { once: true });
  };
  const sizeOf = (l) => Math.max(0, ...String(l.getAttribute('sizes') || '').split(/\s+/).map((x) => parseInt(x, 10) || 0));
  const takeIcon = async () => {
    const links = [...document.querySelectorAll('link[rel]')];
    const has = (l, w) => String(l.getAttribute('rel')).toLowerCase().split(/\s+/).includes(w);
    const touch = links.filter((l) => has(l, 'apple-touch-icon') || has(l, 'apple-touch-icon-precomposed'));
    const icons = links.filter((l) => has(l, 'icon')).sort((a, b) => sizeOf(b) - sizeOf(a));
    const tries = [...touch, ...icons].map((l) => l.href).filter(Boolean);
    tries.push(location.origin + '/favicon.ico');
    for (const u of [...new Set(tries)]) {
      const png = await draw(u).catch(() => null);
      if (png) { nativePort.postMessage({ kind: 'icon', url: location.href, png }); return; }
    }
  };
  // As the page would ask for it (its cookies, past its check); a file elsewhere (a CDN) as the extension.
  const get = async (u) => {
    const pageFetch = (typeof content !== 'undefined' && content.fetch) ? content.fetch.bind(content) : null;
    for (const f of [pageFetch, fetch]) {
      if (!f) continue;
      try { const r = await f(u, { credentials: 'include' }); if (r.ok) return await r.blob(); } catch (e) { /* next */ }
    }
    return null;
  };
  const draw = async (u) => {
    const blob = await get(u);
    if (!blob || !blob.size) return null;
    let img;
    if (/svg/i.test(blob.type) || /\.svg(\?|#|$)/i.test(u)) {
      const text = await blob.text();
      img = new Image();
      img.src = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(text);
      await img.decode();
    } else {
      try { img = await createImageBitmap(blob); } catch (e) {
        // some formats (.ico in some builds) only through an <img>
        img = new Image();
        img.src = URL.createObjectURL(blob);
        await img.decode();
      }
    }
    const w = img.width || 128, h = img.height || 128;
    if (Math.max(w, h) < 16) return null;
    const c = document.createElement('canvas');
    c.width = c.height = 128;
    const k = Math.min(128 / w, 128 / h);
    c.getContext('2d').drawImage(img, (128 - w * k) / 2, (128 - h * k) / 2, w * k, h * k);
    return c.toDataURL('image/png');
  };

  // <head> may not exist yet at the very start: put the style back once it does.
  // The zoom is known once the page is laid out, and again after a turn of the phone.
  const refit = () => { if (measure()) { restore(); css(); fix(); } };
  document.addEventListener('DOMContentLoaded', () => { refit(); css(); fix(); }, { once: true });
  addEventListener('load', () => { refit(); fix(); frost(); }, { once: true });
  addEventListener('orientationchange', () => setTimeout(refit, 300));
  addEventListener('scroll', later, { passive: true });
  addEventListener('resize', later);

  }
  let bg = null;
  try { bg = browser.runtime.connect({ name: 'iris' }); } catch (e) { bg = null; }
  if (bg) globalThis.__irisEngine(bg, nativePort, false);
})();
