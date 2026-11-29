'use strict';
// Iris's script in every page (and frame): app mode's room under the status bar (top page only),
// and the userscript engine.
(() => {
  if (globalThis.__iris) return;
  globalThis.__iris = true;

// ---------------------------------------------------------------------------------------------
// The userscript engine's page half: asks the background which installed scripts run on this page
// (with their stored values), and runs each at its @run-at, with the GM_* functions it uses.
// Everything here lives in the extension's own view of the page (no page script can see it);
// unsafeWindow is the page's own window.
// ---------------------------------------------------------------------------------------------
const engine = (nativePort) => {
  const isTop = window.top === window;
  let bg;
  try { bg = browser.runtime.connect({ name: 'iris' }); } catch (e) { return; }
  let seq = 0;
  const waiting = new Map();
  const call = (msg) => new Promise((resolve) => { const cid = ++seq; waiting.set(cid, resolve); bg.postMessage({ ...msg, cid }); });
  const xhrs = new Map(); // rid → details (its callbacks)
  const handles = new Map(); // hid → GM_openInTab's handle
  const listeners = new Map(); // listener id → { sid, key, fn }
  const valuesOf = new Map(); // script id → its values (as the background sent them, kept in step)
  const menu = new Map(); // command id → { name, fn }
  let lid = 0; let rid = 0; let hid = 0; let mid = 0;

  const copy = (v) => (v && typeof v === 'object' ? JSON.parse(JSON.stringify(v)) : v);
  const changed = (sid, key, old, value, remote) => {
    for (const l of listeners.values()) {
      if (l.sid === sid && l.key === key) { try { l.fn(key, copy(old), copy(value), remote); } catch (e) { console.error(e); } }
    }
  };

  bg.onMessage.addListener((m) => {
    if (m.cid && waiting.has(m.cid)) { const f = waiting.get(m.cid); waiting.delete(m.cid); f(m.result); return; }
    if (m.kind === 'xhr') {
      const d = xhrs.get(m.rid);
      if (!d) return;
      const res = { ...m.res, context: d.context };
      const fire = (name) => { if (typeof d[name] === 'function') { try { d[name](res); } catch (e) { console.error(e); } } };
      fire('on' + m.type);
      fire('onreadystatechange');
      fire('onloadend');
      xhrs.delete(m.rid);
    } else if (m.kind === 'value') {
      const v = valuesOf.get(m.id);
      if (!v) return;
      if (m.value === undefined) delete v[m.key]; else v[m.key] = m.value;
      changed(m.id, m.key, m.old, m.value, true);
    } else if (m.kind === 'tab-closed') {
      const h = handles.get(m.hid);
      if (h) { h.closed = true; handles.delete(m.hid); if (typeof h.onclose === 'function') { try { h.onclose(); } catch (e) { console.error(e); } } }
    }
  });

  // Menu commands go to Iris's ••• menu (top page only); Iris says which one was tapped.
  const sendMenu = () => {
    if (!isTop || !nativePort) return;
    try { nativePort.postMessage({ kind: 'menu', items: [...menu].map(([id, c]) => ({ id: String(id), name: c.name })) }); } catch (e) { /* none */ }
  };
  if (nativePort) nativePort.onMessage.addListener((m) => {
    if (m && m.kind === 'menu-run') { const c = menu.get(Number(m.id)); if (c) { try { c.fn(); } catch (e) { console.error(e); } } }
  });

  // window.close() closes the tab (as Tampermonkey lets a script with @grant window.close).
  try { window.close = () => bg.postMessage({ kind: 'close-me' }); } catch (e) { /* keep the page's */ }

  const api = (s) => {
    const v = s.values || {};
    valuesOf.set(s.id, v);
    const info = { script: { ...s.meta }, scriptHandler: 'Iris', version: '0.1' };
    const setValue = (key, value) => {
      const old = v[key];
      v[key] = copy(value);
      bg.postMessage({ kind: 'set', id: s.id, key, value: v[key] });
      changed(s.id, key, old, value, false);
    };
    const deleteValue = (key) => {
      const old = v[key];
      delete v[key];
      bg.postMessage({ kind: 'set', id: s.id, key, remove: true });
      changed(s.id, key, old, undefined, false);
    };
    const xhr = (d) => {
      const id = ++rid;
      let url = d.url;
      try { url = new URL(d.url, location.href).href; } catch (e) { /* as given */ }
      xhrs.set(id, d);
      let data = d.data;
      if (data instanceof URLSearchParams) data = data.toString();
      bg.postMessage({ kind: 'xhr', rid: id, id: s.id, d: {
        method: d.method, url, headers: d.headers, data, timeout: d.timeout, anonymous: !!d.anonymous,
        responseType: d.responseType, nocache: !!d.nocache } });
      return { abort: () => bg.postMessage({ kind: 'xhr-abort', rid: id }) };
    };
    const openInTab = (url, opts) => {
      const id = ++hid;
      const active = typeof opts === 'object' && opts ? !!opts.active : opts === false;
      const h = { closed: false, onclose: null, close: () => bg.postMessage({ kind: 'close-opened', hid: id }) };
      handles.set(id, h);
      let u = url;
      try { u = new URL(url, location.href).href; } catch (e) { /* as given */ }
      call({ kind: 'open', url: u, active, hid: id });
      return h;
    };
    const register = (name, fn) => { const id = ++mid; menu.set(id, { name: String(name), fn }); sendMenu(); return id; };
    const unregister = (id) => { menu.delete(id); sendMenu(); };
    const g = {
      GM_info: info,
      GM_getValue: (key, def) => (key in v ? copy(v[key]) : def),
      GM_setValue: setValue,
      GM_deleteValue: deleteValue,
      GM_listValues: () => Object.keys(v),
      GM_addValueChangeListener: (key, fn) => { const id = ++lid; listeners.set(id, { sid: s.id, key, fn }); return id; },
      GM_removeValueChangeListener: (id) => { listeners.delete(id); },
      GM_xmlhttpRequest: xhr,
      GM_openInTab: openInTab,
      GM_getTab: (cb) => { call({ kind: 'get-tab' }).then((t) => { try { cb(t || {}); } catch (e) { console.error(e); } }); },
      GM_saveTab: (data) => { bg.postMessage({ kind: 'save-tab', data: copy(data) }); },
      GM_registerMenuCommand: register,
      GM_unregisterMenuCommand: unregister,
      GM_addStyle: (css) => { const st = document.createElement('style'); st.textContent = css; (document.head || document.documentElement).appendChild(st); return st; },
      unsafeWindow: window.wrappedJSObject || window,
    };
    g.GM = {
      info,
      getValue: async (k, d) => g.GM_getValue(k, d),
      setValue: async (k, val) => setValue(k, val),
      deleteValue: async (k) => deleteValue(k),
      listValues: async () => g.GM_listValues(),
      xmlHttpRequest: xhr,
      openInTab: openInTab,
      registerMenuCommand: register,
      addStyle: g.GM_addStyle,
    };
    return g;
  };

  const run = (s) => {
    const g = api(s);
    const names = Object.keys(g);
    try {
      const fn = new Function(...names, s.code + '\n//# sourceURL=' + encodeURIComponent(s.meta.name) + '.user.js');
      fn.apply(window, names.map((n) => g[n]));
    } catch (e) { console.error('[Iris] ' + s.meta.name + ':', e); }
  };

  const whenReady = (s) => {
    const at = s.meta.runAt;
    if (at === 'document-start' || document.readyState === 'complete') return run(s);
    if (at === 'document-body' || at === 'document-end') {
      if (document.readyState !== 'loading') return run(s);
      document.addEventListener('DOMContentLoaded', () => run(s), { once: true });
      return;
    }
    // document-idle: after the page is parsed and its own first work done.
    if (document.readyState !== 'loading') return setTimeout(() => run(s), 0);
    document.addEventListener('DOMContentLoaded', () => setTimeout(() => run(s), 0), { once: true });
  };

  call({ kind: 'boot', url: location.href, top: isTop }).then((list) => { (list || []).forEach(whenReady); });
};

  let nativePort = null;
  if (window.top === window) {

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
    nativePort = browser.runtime.connectNative('iris');
    nativePort.onMessage.addListener((m) => { if (m && 'app' in m) apply(!!m.app, m.top || 0); });
  } catch (e) { nativePort = null; }

  // <head> may not exist yet at the very start: put the style back once it does.
  document.addEventListener('DOMContentLoaded', () => { css(); fix(); }, { once: true });
  addEventListener('load', fix, { once: true });
  addEventListener('scroll', later, { passive: true });
  addEventListener('resize', later);

  }
  engine(nativePort);
})();
