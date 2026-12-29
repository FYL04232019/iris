'use strict';
// Iris's script in every page (and frame): app mode's status bar colour (top page only),
// and the userscript engine.
(() => {
  if (globalThis.__iris) return;
  globalThis.__iris = true;

  let nativePort = null;
  if (window.top === window) {

  // App mode: the page starts under the status bar (as an installed web app's does); the status
  // bar is a strip of colour drawn by the app. Its colour (外观 → 状态栏 → 颜色) is worked out here,
  // the ways in the app's order, the first that gives one wins, and told to the app.
  let app = false;
  let plan = null;
  let shot = null;
  let shotAsked = false;
  const pick = (el) => {
    if (!el) return null;
    const c = getComputedStyle(el).backgroundColor;
    return c && c !== 'transparent' && !/rgba\(\s*0,\s*0,\s*0,\s*0\s*\)/.test(c) ? c : null;
  };
  // A background painted as gradients (no colour of its own): the bottom layer's first solid stop
  // (its top, for the usual top-to-bottom gradient).
  const gradTop = (el) => {
    if (!el) return null;
    const bi = getComputedStyle(el).backgroundImage;
    if (!bi || bi === 'none') return null;
    const layers = [];
    let depth = 0, from = 0;
    for (let i = 0; i < bi.length; i++) {
      const ch = bi[i];
      if (ch === '(') depth++;
      else if (ch === ')') depth--;
      else if (ch === ',' && depth === 0) { layers.push(bi.slice(from, i)); from = i + 1; }
    }
    layers.push(bi.slice(from));
    const last = layers[layers.length - 1];
    if (!/gradient\(/.test(last)) return null;
    for (const c of last.match(/rgba?\([^)]*\)|#[0-9a-f]{3,8}\b/gi) || []) { if (hex(c)) return c; }
    return null;
  };
  const pageColor = () => {
    for (const f of [() => pick(document.body), () => pick(document.documentElement), () => gradTop(document.body), () => gradTop(document.documentElement)]) {
      const c = f();
      if (hex(c)) return c;
    }
    return null;
  };
  const themeColor = () => {
    for (const m of document.querySelectorAll('meta[name="theme-color" i]')) {
      const media = m.getAttribute('media');
      if (media && !matchMedia(media).matches) continue;
      const v = (m.getAttribute('content') || '').trim();
      if (v && CSS.supports('color', v)) return v;
    }
    return null;
  };
  // The site's own bar pinned to the top of the page (fixed, or sticky once stuck): its colour.
  let pinnedEl = null;
  const pinnedTop = () => {
    for (const x of [innerWidth * 0.25, innerWidth * 0.5, innerWidth * 0.75]) {
      for (const el of document.elementsFromPoint(x, 2)) {
        for (let e = el; e && e !== document.documentElement; e = e.parentElement) {
          const pos = getComputedStyle(e).position;
          if (pos === 'fixed' || pos === 'sticky') {
            const r = e.getBoundingClientRect();
            if (Math.abs(r.top) < 2 && r.width > innerWidth * 0.6) return e;
          }
        }
        break;
      }
    }
    return null;
  };
  const headerColor = () => {
    pinnedEl = pinnedTop();
    if (!pinnedEl) return null;
    // The first solid colour from what is at the top up to the bar itself (a see-through one: on).
    const hit = document.elementFromPoint(innerWidth / 2, 2);
    for (let e = hit; e; e = e.parentElement) {
      const c = pick(e);
      if (hex(c)) return c;
      if (e === pinnedEl) break;
    }
    return null;
  };
  // 取色: the app looks at the top row of the page on screen — once it has loaded (and again when
  // the page changes its look, or the tab comes back; the app also when the page is first painted).
  const wantsShot = () => app && plan && Array.isArray(plan.sources) && plan.sources.includes('shot');
  // (A page changing its style many times in a row: one look, after the last.)
  let shotTimer = 0;
  const askShot = () => {
    if (!wantsShot() || !nativePort || document.readyState !== 'complete') return;
    clearTimeout(shotTimer);
    shotTimer = setTimeout(() => { try { nativePort.postMessage({ kind: 'shot' }); } catch (e) {} }, 250);
  };
  const shotColor = () => {
    if (shot) return shot;
    if (!shotAsked && document.readyState === 'complete') { shotAsked = true; askShot(); }
    return null;
  };
  const barColor = () => {
    const ways = plan && Array.isArray(plan.sources) ? plan.sources : ['body'];
    // The first way that gives a solid colour (none, or one see-through: the next way).
    for (const w of ways) {
      const c = w === 'theme' ? themeColor() : w === 'header' ? headerColor() : w === 'body' ? pageColor()
        : w === 'shot' ? shotColor() : w === 'fixed' ? (plan && plan.color) : null;
      const h = hex(c);
      if (h) return h;
    }
    return '#ffffff';
  };
  // As #rrggbb (the app reads no CSS colour names); see-through: none.
  let ink = null;
  const hex = (c) => {
    if (!c) return null;
    try {
      if (!ink) ink = document.createElement('canvas').getContext('2d');
      ink.fillStyle = '#000000';
      ink.fillStyle = c;
      const v = String(ink.fillStyle);
      if (/^#[0-9a-f]{6}$/i.test(v)) return v;
      const m = v.match(/rgba?\(\s*(\d+),\s*(\d+),\s*(\d+)(?:,\s*([\d.]+))?/);
      if (!m || (m[4] !== undefined && parseFloat(m[4]) < 0.9)) return null;
      return '#' + [m[1], m[2], m[3]].map((n) => (+n).toString(16).padStart(2, '0')).join('');
    } catch (e) { return null; }
  };
  let told = null;
  const tellBar = () => {
    if (!app || !nativePort) return;
    const c = barColor();
    if (!c || c === told) return;
    told = c;
    try { nativePort.postMessage({ kind: 'bar', color: c }); } catch (e) {}
  };
  let barSoon = 0;
  const barLater = () => { if (!barSoon) barSoon = requestAnimationFrame(() => { barSoon = 0; tellBar(); }); };

  try {
    nativePort = browser.runtime.connectNative('iris');
    nativePort.onMessage.addListener((m) => {
      if (m && 'app' in m) { plan = m.bar || plan; app = !!m.app; told = null; tellBar(); askShot(); }
      if (m && m.shot) { shot = m.shot; tellBar(); }
      if (m && m.needIcon) iconSoon();
      if (m && m.read && reader) reader(m);
      if (m && m.text) tellText(m);
    });
  } catch (e) { nativePort = null; }
  // AI: the page's words as they are seen (not what is typed into its boxes), only when a question
  // is asked about it; [max] letters at most. With [pics], as many of its pictures too.
  // Those shown at a size to be looked at (not icons, faces, or hidden ones), each once.
  const shown = () => {
    const all = new Map();
    for (const i of document.images) {
      const r = i.getBoundingClientRect();
      const u = i.currentSrc || i.src;
      if (u && r.width >= 120 && r.height >= 60 && i.checkVisibility({ visibilityProperty: true, opacityProperty: true })) {
        // Not loaded yet, a stand-in's address is shared by many: each counts.
        const k = i.naturalWidth > 8 ? u : i;
        if (!all.has(k)) all.set(k, { i, size: r.width * r.height });
      }
    }
    return [...all.values()];
  };
  // One picture as a JPEG, its longer side 1280 at most: drawn from the page as it is there; not
  // loaded yet (or not to be read), fetched from its address.
  const jpeg = (x, w, h) => {
    const k = Math.min(1, 1280 / Math.max(w, h));
    const c = document.createElement('canvas');
    c.width = Math.max(1, Math.round(w * k)); c.height = Math.max(1, Math.round(h * k));
    const g = c.getContext('2d');
    g.fillStyle = '#fff'; g.fillRect(0, 0, c.width, c.height);
    g.drawImage(x, 0, 0, c.width, c.height);
    const d = c.toDataURL('image/jpeg', 0.8);
    return d.startsWith('data:image/jpeg') ? d : null;
  };
  const picture = async (i) => {
    const late = i.dataset.src || i.dataset.original || i.getAttribute('zoomfile') || i.getAttribute('file');
    if (i.complete && i.naturalWidth >= 100 && i.naturalHeight >= 50) {
      try { const d = jpeg(i, i.naturalWidth, i.naturalHeight); if (d) return d; } catch (e) { /* fetched, then */ }
    }
    const u = new URL(late && i.naturalWidth < 100 ? late : i.currentSrc || i.src, document.baseURI);
    if (!/^https?:$/.test(u.protocol)) return null;
    const stop = new AbortController();
    const t = setTimeout(() => stop.abort(), 10000);
    try {
      const r = await fetch(u.href, { credentials: 'include', signal: stop.signal });
      if (!r.ok) return null;
      const b = await createImageBitmap(await r.blob());
      return b.width >= 100 && b.height >= 50 ? jpeg(b, b.width, b.height) : null;
    } catch (e) { return null; } finally { clearTimeout(t); }
  };
  const tellText = async (m) => {
    let text = '';
    try { text = (document.body ? document.body.innerText : '').replace(/[ \t\u00a0]+/g, ' ').replace(/\s*\n\s*/g, '\n').trim(); } catch (e) { /* none */ }
    const max = m.max || 24000;
    let all = [];
    try { all = shown(); } catch (e) { /* none */ }
    // More than asked for: the largest, in the page's order.
    const big = new Set([...all].sort((a, b) => b.size - a.size).slice(0, m.pics || 0));
    const pics = (await Promise.all(all.filter((x) => big.has(x)).map((x) => picture(x.i).catch(() => null)))).filter(Boolean);
    try { nativePort.postMessage({ kind: 'text', id: m.text, url: location.href, title: document.title, text: text.slice(0, max), cut: text.length > max, pictures: all.length, pics }); } catch (e) { /* gone */ }
  };
  // 阅读 (reader.js): the app's toolbar drives it.
  const reader = nativePort && globalThis.__irisReader
    ? globalThis.__irisReader((x) => { try { nativePort.postMessage(x); } catch (e) { /* gone */ } }) : null;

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

  // Look again: as the page builds, once loaded, as a bar sticks while scrolling, and when the site
  // changes its theme colour (a night mode).
  document.addEventListener('DOMContentLoaded', barLater, { once: true });
  addEventListener('load', barLater, { once: true });
  // The page changing its look (a night mode: a class, a style, data-theme on <html> or <body>).
  const looks = new MutationObserver(() => { if (!app) return; barLater(); askShot(); });
  looks.observe(document.documentElement, { attributes: true, attributeFilter: ['class', 'style', 'data-theme'] });
  document.addEventListener('DOMContentLoaded', () => {
    if (document.body) looks.observe(document.body, { attributes: true, attributeFilter: ['class', 'style', 'data-theme'] });
  }, { once: true });
  addEventListener('scroll', () => { if (app && plan && Array.isArray(plan.sources) && plan.sources.includes('header')) barLater(); }, { passive: true });
  new MutationObserver((ms) => {
    if (!app) return;
    for (const m of ms) {
      if ((m.target && m.target.nodeName === 'META') || [...m.addedNodes].some((n) => n.nodeName === 'META')) { barLater(); return; }
    }
  }).observe(document.documentElement, { subtree: true, childList: true, attributes: true, attributeFilter: ['content', 'media'] });

  }
  let bg = null;
  try { bg = browser.runtime.connect({ name: 'iris' }); } catch (e) { bg = null; }
  if (bg) globalThis.__irisEngine(bg, nativePort, false);
})();
