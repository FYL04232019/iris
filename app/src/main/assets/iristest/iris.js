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

  // App mode: the status bar is covered in the page's own colour (see place() for its lower edge), so what scrolls up fades into the page instead of being cut or
  // blurred (as chat apps do under their title bar). Clicks pass through; it lives in a closed shadow
  // root with no text, so scripts reading or clicking the page never meet it.
  let veil = null;
  let veilInner = null;
  let veilTint = null;
  const pick = (el) => {
    if (!el) return null;
    const c = getComputedStyle(el).backgroundColor;
    return c && c !== 'transparent' && !/rgba\(\s*0,\s*0,\s*0,\s*0\s*\)/.test(c) ? c : null;
  };
  const pageColor = () => pick(document.body) || pick(document.documentElement);
  // The status bar's colour (外观 → 状态栏): the ways the app says, tried in its order; the first
  // that gives one wins; none: white. Without a word from the app yet: the page's background.
  let plan = null;
  let shot = null;
  let shotAsked = false;
  const themeColor = () => {
    for (const m of document.querySelectorAll('meta[name="theme-color" i]')) {
      const media = m.getAttribute('media');
      if (media && !matchMedia(media).matches) continue;
      const v = (m.getAttribute('content') || '').trim();
      if (v && CSS.supports('color', v)) return v;
    }
    return null;
  };
  // The site's own bar pinned under the status bar: its colour (or what it shows there).
  const headerColor = () => {
    if (!pinnedEl) return null;
    const hit = document.elementsFromPoint(innerWidth / 2, room() + 2).find((e) => e !== veil);
    for (let e = hit; e; e = e.parentElement) {
      const c = pick(e);
      if (c) return c;
      if (e === pinnedEl) break;
    }
    return null;
  };
  // Once the page has loaded, the app looks at the screen just under the status bar.
  const shotColor = () => {
    if (shot) return shot;
    if (!shotAsked && document.readyState === 'complete' && nativePort) {
      shotAsked = true;
      try { nativePort.postMessage({ kind: 'shot' }); } catch (e) {}
    }
    return null;
  };
  const barColor = () => {
    const ways = plan && Array.isArray(plan.sources) ? plan.sources : ['body'];
    for (const w of ways) {
      const c = w === 'theme' ? themeColor() : w === 'header' ? headerColor() : w === 'body' ? pageColor()
        : w === 'shot' ? shotColor() : w === 'fixed' ? (plan && plan.color) : null;
      if (c) return c;
    }
    return 'rgb(255, 255, 255)';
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
      'height:' + (top / k) + 'px;z-index:2147483647;pointer-events:none;display:block;contain:size layout style';
    // Never past the status bar. With a bar pinned right under it (what scrolls passes behind that
    // bar): solid to its edge, nothing can show above the bar. Without one: its last 8px fade, so
    // what scrolls up fades into it.
    pinnedBelow = pinnedUnder();
    const c = barColor();
    // Its shape (外观 → 状态栏 → 形状): the ways in the app's order, the first that applies —
    // 跟顶栏 (solid while the site's bar is pinned under it), 渐隐 (its last px fade), 实色.
    const shapes = plan && Array.isArray(plan.shapes) ? plan.shapes : ['header', 'fade'];
    const fadePx = plan && plan.fade > 0 ? plan.fade : 8;
    let full = false;
    for (const w of shapes) {
      if (w === 'header') { if (pinnedBelow) { full = true; break; } continue; }
      if (w === 'fade') { full = false; break; }
      if (w === 'solid') { full = true; break; }
    }
    const solid = full ? top / k : Math.max(0, top - fadePx) / k;
    veilInner.style.cssText = 'position:absolute;top:0;bottom:0;left:' + (-20 / k) + 'px;right:' + (-20 / k) + 'px;pointer-events:none;' +
      'background:linear-gradient(to bottom,' + c + ' 0,' + c + ' ' + solid + 'px,' + (full ? c : 'transparent') + ' 100%)';
    veilTint.style.cssText = 'display:none';
  };
  // Is something fixed or sticky right under the status bar (a site's own bar pinned there)?
  let pinnedBelow = null;
  let pinnedEl = null;
  const pinnedUnder = () => {
    pinnedEl = null;
    const y = room() + 1;
    for (const x of [innerWidth * 0.25, innerWidth * 0.5, innerWidth * 0.75]) {
      for (const el of document.elementsFromPoint(x, y)) {
        if (el === veil) continue;
        for (let e = el; e && e !== document.documentElement; e = e.parentElement) {
          const pos = getComputedStyle(e).position;
          if (pos === 'fixed' || pos === 'sticky') {
            const r = e.getBoundingClientRect();
            if (Math.abs(r.top - room()) < 2 && r.width > innerWidth * 0.6) { pinnedEl = e; return true; }
          }
        }
        break;
      }
    }
    return false;
  };
  // A bar may stick only after some scrolling: look again as the page scrolls.
  let rechecking = 0;
  addEventListener('scroll', () => {
    if (rechecking || !veil) return;
    rechecking = requestAnimationFrame(() => { rechecking = 0; if (pinnedUnder() !== pinnedBelow) place(); });
  }, { passive: true });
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
  const later = () => { if (!pending) pending = setTimeout(() => { pending = 0; fix(); if (veil && !veil.isConnected) frost(); }, 200); };

  // No top safe area for the page: GeckoView passes the status bar on as
  // env(safe-area-inset-top) (in tabs opened after the first; it cannot be told not to), and a
  // page padding its header by it got the room twice, Iris leaving it too. Every rule (and inline
  // style) using it gets an overriding copy with it as 0 — the page's own sheets, and those from
  // other sites (read by the extension: the page itself may not). Pages not using it: nothing.
  let noSafe = null;
  let noSafeBusy = false;
  const SAFE = /env\(\s*safe-area-inset-top\s*(?:,(?:[^()]|\([^()]*\))*)?\)/g;
  const zeroed = (v) => v.replace(SAFE, '0px');
  const rulesOf = (list, out, wrap) => {
    for (const r of list || []) {
      if (r.cssRules && r.conditionText !== undefined) {
        const at = r.constructor && /Media/.test(r.constructor.name) ? '@media ' : '@supports ';
        rulesOf(r.cssRules, out, (t) => wrap(at + r.conditionText + '{' + t + '}'));
      } else if (r.style && r.selectorText && r.style.cssText.includes('safe-area-inset-top')) {
        const decl = [];
        for (let i = 0; i < r.style.length; i++) {
          const k = r.style[i];
          const v = r.style.getPropertyValue(k);
          if (v.includes('safe-area-inset-top')) decl.push(k + ':' + zeroed(v) + '!important');
        }
        // Shorthands (padding: env(...) 0) are kept whole by the browser in cssText.
        const m = r.style.cssText.match(/(^|;)\s*(padding|margin|inset|top)\s*:\s*([^;]*safe-area-inset-top[^;]*)/g) || [];
        for (const d of m) { const [k, ...v] = d.replace(/^;?\s*/, '').split(':'); decl.push(k.trim() + ':' + zeroed(v.join(':')).replace(/!important/g, '') + '!important'); }
        if (decl.length) out.push(wrap(r.selectorText + '{' + decl.join(';') + '}'));
      }
    }
  };
  const noSafeArea = async () => {
    if (!top || noSafeBusy) return;
    noSafeBusy = true;
    try {
      const out = [];
      for (const sh of [...document.styleSheets]) {
        if (sh.ownerNode && sh.ownerNode === noSafe) continue;
        let rules = null;
        try { rules = sh.cssRules; } catch (e) { rules = null; }
        if (!rules && sh.href) {
          // Another site's sheet: fetched by the extension and read apart.
          try {
            const text = await (await fetch(sh.href, { credentials: 'omit' })).text();
            if (text.includes('safe-area-inset-top')) { const c = new CSSStyleSheet(); c.replaceSync(text); rules = c.cssRules; }
          } catch (e) { rules = null; }
        }
        if (rules) rulesOf(rules, out, (t) => t);
      }
      for (const el of document.querySelectorAll('[style*="safe-area-inset-top"]')) {
        for (let i = 0; i < el.style.length; i++) {
          const k = el.style[i];
          const v = el.style.getPropertyValue(k);
          if (v.includes('safe-area-inset-top')) el.style.setProperty(k, zeroed(v), 'important');
        }
      }
      if (!out.length) { if (noSafe) { noSafe.remove(); noSafe = null; } return; }
      if (!noSafe) { noSafe = document.createElement('style'); noSafe.id = 'iris-no-safe-top'; }
      noSafe.textContent = out.join('\n');
      // Last, so it wins over the page's own (also its !important ones of the same weight).
      (document.head || document.documentElement).appendChild(noSafe);
    } finally { noSafeBusy = false; }
  };
  let noSafeSoon = 0;
  const noSafeLater = () => { if (!noSafeSoon) noSafeSoon = setTimeout(() => { noSafeSoon = 0; noSafeArea(); }, 300); };
  // Sheets the page adds later (pages built by scripts).
  new MutationObserver((ms) => {
    if (!top) return;
    for (const m of ms) for (const n of m.addedNodes) {
      if (n !== noSafe && (n.nodeName === 'STYLE' || n.nodeName === 'LINK')) { noSafeLater(); return; }
    }
  }).observe(document.documentElement, { childList: true, subtree: true });

  const apply = (on, px) => {
    const next = on ? Math.round(px / (window.devicePixelRatio || 1)) : 0;
    if (next !== top) { restore(); top = next; }
    css();
    fix();
    if (top) noSafeLater(); else if (noSafe) { noSafe.remove(); noSafe = null; }
  };

  try {
    nativePort = browser.runtime.connectNative('iris');
    nativePort.onMessage.addListener((m) => {
      if (m && 'app' in m) { plan = m.bar || plan; apply(!!m.app, m.top || 0); if (veil) place(); }
      if (m && m.shot) { shot = m.shot; if (veil) place(); }
      if (m && m.needIcon) iconSoon();
      if (m && m.read && reader) reader(m);
    });
  } catch (e) { nativePort = null; }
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

  // <head> may not exist yet at the very start: put the style back once it does.
  // The zoom is known once the page is laid out, and again after a turn of the phone.
  const refit = () => { if (measure()) { restore(); css(); fix(); } };
  document.addEventListener('DOMContentLoaded', () => { refit(); css(); fix(); }, { once: true });
  addEventListener('load', () => { refit(); fix(); frost(); noSafeLater(); }, { once: true });
  // The site changing its theme colour (a night mode): the status bar follows.
  new MutationObserver((ms) => {
    if (!veil) return;
    for (const m of ms) {
      if ((m.target && m.target.nodeName === 'META') || [...m.addedNodes].some((n) => n.nodeName === 'META')) { placeSoon(); return; }
    }
  }).observe(document.documentElement, { subtree: true, childList: true, attributes: true, attributeFilter: ['content', 'media'] });
  document.addEventListener('DOMContentLoaded', noSafeLater, { once: true });
  addEventListener('orientationchange', () => setTimeout(refit, 300));
  // The phone zooms a page made for computers out once it is laid out, maybe again as wider parts
  // load (often long before 'load' fires): follow that, until the user zooms by hand (two fingers,
  // or a double tap). A one-finger swipe changes no zoom, so it changes nothing here.
  let handZoomed = false;
  let lastTap = 0;
  addEventListener('touchstart', (e) => {
    if (e.touches.length > 1) handZoomed = true;
    else if (e.touches.length === 1) {
      const now = Date.now();
      if (now - lastTap < 350) handZoomed = true;
      lastTap = now;
    }
  }, { capture: true, passive: true });
  if (window.visualViewport) {
    visualViewport.addEventListener('resize', () => { if (!handZoomed) refit(); });
  }
  addEventListener('scroll', later, { passive: true });
  addEventListener('resize', later);

  }
  let bg = null;
  try { bg = browser.runtime.connect({ name: 'iris' }); } catch (e) { bg = null; }
  if (bg) globalThis.__irisEngine(bg, nativePort, false);
})();
