'use strict';
// The userscript engine (shared by iris.js on sites and sandbox.js on a script's own page).
// ---------------------------------------------------------------------------------------------
// The userscript engine's page half: asks the background which installed scripts run on this page
// (with their stored values), and runs each at its @run-at, with the GM_* functions it uses.
// Everything here lives in the extension's own view of the page (no page script can see it);
// unsafeWindow is the page's own window.
// ---------------------------------------------------------------------------------------------
globalThis.__irisEngine = (bg, nativePort, home) => {
  const isTop = window.top === window;
  const t0 = Date.now();
  // 诊断: a line for Iris's log (the background drops it while 诊断 is off).
  const L = (lv, text, src) => { try { bg.postMessage({ kind: 'diag-log', l: lv, x: String(text).slice(0, 1000), s: src }); } catch (e) { /* gone */ } };
  // 诊断 on, as the background says (when the page connects, and as it changes).
  let diag = false;
  let sets = 0;
  let lastSet = 0;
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
    } else if (m.kind === 'diag') {
      diag = !!m.on;
    } else if (m.kind === 'you') {
      diag = !!m.diag;
      // Which tab the extension calls this one: told to Iris (top page), so the log ties them together.
      if (isTop && nativePort) { try { nativePort.postMessage({ kind: 'diag-tab', ext: m.tabId }); } catch (e) { /* none */ } }
    } else if (m.kind === 'tab-closed') {
      const h = handles.get(m.hid);
      if (h) { h.closed = true; handles.delete(m.hid); if (typeof h.onclose === 'function') { try { h.onclose(); } catch (e) { console.error(e); } } }
    }
  });

  // Menu commands go to Iris's ••• menu (top page only); Iris says which one was tapped.
  const sendMenu = () => {
    if (!isTop || !nativePort) return;
    try { nativePort.postMessage({ kind: 'menu', items: [...menu].map(([id, c]) => ({ id: String(id), name: c.name, script: c.sid })) }); } catch (e) { /* none */ }
  };
  if (nativePort) nativePort.onMessage.addListener((m) => {
    if (m && m.kind === 'menu-run') { const c = menu.get(Number(m.id)); if (c) { try { c.fn(); } catch (e) { console.error(e); } } }
  });

  // window.close() closes the tab (as Tampermonkey lets a script with @grant window.close).
  try { window.close = () => bg.postMessage({ kind: 'close-me' }); } catch (e) { /* keep the page's */ }

  const api = (s) => {
    const v = s.values || {};
    valuesOf.set(s.id, v);
    // iris.home: running on its own page in Iris (its tile on the home screen), not on a site.
    const info = { script: { ...s.meta }, scriptHandler: 'Iris', version: '0.1', iris: { home: !!home, top: (home && home.top) || 0, bottom: (home && home.bottom) || 0 } };
    const setValue = (key, value) => {
      const old = v[key];
      v[key] = copy(value);
      sets++; lastSet = Date.now();
      bg.postMessage({ kind: 'set', id: s.id, key, value: v[key], at: lastSet });
      changed(s.id, key, old, value, false);
    };
    const deleteValue = (key) => {
      const old = v[key];
      delete v[key];
      sets++; lastSet = Date.now();
      bg.postMessage({ kind: 'set', id: s.id, key, remove: true, at: lastSet });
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
    const register = (name, fn) => { const id = ++mid; menu.set(id, { name: String(name), fn, sid: s.id }); sendMenu(); return id; };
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
      unsafeWindow: home ? window : (window.wrappedJSObject || window),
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

  // A script's console: as ever, and into the log (诊断), marked with the script's name.
  const show = (a) => a.map((x) => {
    if (x instanceof Error) return x.message + (x.stack ? ' @ ' + String(x.stack).split('\n')[0] : '');
    if (typeof x === 'object') { try { return JSON.stringify(x); } catch (e) { return String(x); } }
    return String(x);
  }).join(' ');
  const consoleFor = (s) => {
    const c = Object.create(console);
    for (const [k, lv] of [['log', 'info'], ['info', 'info'], ['debug', 'info'], ['warn', 'warn'], ['error', 'error']]) {
      c[k] = (...a) => { try { console[k](...a); } catch (e) { /* none */ } L(lv, s.meta.name + '：' + show(a), '脚本'); };
    }
    return c;
  };
  const run = (s) => {
    const g = api(s);
    g.console = consoleFor(s);
    const names = Object.keys(g);
    L('info', '运行 ' + s.meta.name + '（' + (s.meta.runAt || 'document-idle') + '，页面状态 ' + document.readyState + '，引擎起来后 ' + (Date.now() - t0) + ' ms）');
    try {
      const fn = new Function(...names, s.code + '\n//# sourceURL=' + encodeURIComponent(s.meta.name) + '.user.js');
      fn.apply(window, names.map((n) => g[n]));
    } catch (e) {
      console.error('[Iris] ' + s.meta.name + ':', e);
      L('error', s.meta.name + ' 运行出错：' + (e && e.message || e) + (e && e.stack ? ' @ ' + String(e.stack).split('\n')[0] : ''), '脚本');
      if (home && globalThis.__irisSay) globalThis.__irisSay(s.meta.name + ' 没跑起来：' + (e && e.message || e));
    }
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

  const say = (t) => { if (home && globalThis.__irisSay) globalThis.__irisSay(t); };
  let answered = false;
  if (home) setTimeout(() => { if (!answered) say('后台 8 秒没回应（脚本没拿到）'); }, 8000);
  // Leaving: how many writes this page sent, and how long before (did the last ones get there?).
  const leaving = (how) => L('info', '页面要离开（' + how + '）：本页发出 ' + sets + ' 次存值' + (lastSet ? '，最后一次在 ' + (Date.now() - lastSet) + ' ms 前' : ''));
  addEventListener('beforeunload', () => leaving('beforeunload'));
  addEventListener('pagehide', (e) => leaving('pagehide' + (e.persisted ? '，进了往返缓存' : '')));
  addEventListener('pageshow', (e) => { if (e.persisted) L('info', '页面从往返缓存里回来了'); });
  addEventListener('unhandledrejection', (e) => L('error', '未处理的错误：' + (e.reason && e.reason.message || e.reason)));
  // 诊断: clicks and form posts on the page (what was clicked, not what it says), whether the page
  // stopped them, and the page's own script errors.
  const desc = (el) => {
    if (!el || !el.tagName) return '?';
    let d = el.tagName.toLowerCase();
    try {
      if (/^(button|input)$/i.test(el.tagName) && el.type) d += '[type=' + el.type + ']';
      if (el.id) d += '#' + el.id;
      if (typeof el.className === 'string' && el.className.trim()) d += '.' + el.className.trim().split(/\s+/).slice(0, 3).join('.');
      if (el.getAttribute('name')) d += '[name=' + el.getAttribute('name') + ']';
      if (el.getAttribute('onclick')) d += '（带 onclick）';
      if (el.disabled) d += '（禁用）';
    } catch (e) { /* as far as it got */ }
    return d;
  };
  const formOf = (f) => (f ? (f.getAttribute('method') || 'get').toUpperCase() + ' ' + (f.action || '') + (f.getAttribute('target') ? ' → ' + f.getAttribute('target') : '') + (f.getAttribute('onsubmit') ? '（带 onsubmit）' : '') : '');
  addEventListener('click', (e) => {
    const t = e.target;
    let f = null;
    try { f = t && t.closest ? t.closest('form') : null; } catch (err) { /* none */ }
    const line = '点击 ' + desc(t) + (e.isTrusted ? '（手点）' : '（脚本发出）') + (f ? '，在表单里：' + formOf(f) : '');
    setTimeout(() => L('info', line + (e.defaultPrevented ? '，网页拦下了它的默认动作' : '')), 0);
  }, true);
  addEventListener('submit', (e) => {
    const f = e.target;
    setTimeout(() => L('info', '提交表单 ' + formOf(f) + (e.defaultPrevented ? '，网页拦下了（改走后台请求，或不提交）' : '')), 0);
  }, true);
  addEventListener('error', (e) => {
    if (!e || !e.message) return; // a picture or a file that did not load: not a script error
    L('error', '网页脚本出错：' + e.message + (e.filename ? '（' + String(e.filename).split('?')[0].split('/').pop().slice(0, 80) + ':' + e.lineno + '）' : ''));
  });
  // 诊断: a page the browser blocked something on (its own security rules), and, for a page that
  // shows nothing, what it is made of: counts, its scripts' addresses, whether it hides itself.
  // No text of the page: only how many letters it shows.
  addEventListener('securitypolicyviolation', (e) => L('warn', '网页的安全规则挡下了：' + e.violatedDirective + ' ' + String(e.blockedURI || '').slice(0, 200)));
  if (isTop && !home) {
    // How the page itself came: over which protocol, how many bytes (on the wire, packed, unpacked),
    // how long (a page cut off on the way: few bytes, done early).
    const nav = () => {
      try {
        const n = performance.getEntriesByType('navigation')[0];
        if (!n) return '';
        return '｜页面本身：' + (n.nextHopProtocol || '?') + '，传输 ' + n.transferSize + ' 字节，正文压缩后 ' + n.encodedBodySize + '、解开 ' + n.decodedBodySize + ' 字节，' +
          '首字节 ' + Math.round(n.responseStart - n.requestStart) + ' ms，收完 ' + Math.round(n.responseEnd - n.requestStart) + ' ms' + (n.type && n.type !== 'navigate' ? '，' + n.type : '');
      } catch (e) { return ''; }
    };
    // (Only while 诊断 is on: counting the page's letters makes it lay itself out.)
    const shape = (when) => {
      if (!diag) return;
      try {
        const b = document.body;
        const all = document.getElementsByTagName('*').length;
        const text = b ? (b.innerText || '').replace(/\s+/g, '').length : 0;
        const scripts = [...document.scripts];
        const ext = scripts.filter((x) => x.src).map((x) => String(x.src).split('?')[0].slice(0, 120));
        const inl = scripts.filter((x) => !x.src);
        const inlBytes = inl.reduce((n, x) => n + (x.textContent || '').length, 0);
        const cs = b ? getComputedStyle(b) : null;
        const hidden = cs ? [cs.display === 'none' && 'display:none', cs.visibility === 'hidden' && 'visibility:hidden', Number(cs.opacity) === 0 && 'opacity:0'].filter(Boolean) : [];
        const cls = (el) => (el && typeof el.className === 'string' && el.className.trim() ? el.className.trim().split(/\s+/).slice(0, 4).join('.') : '');
        const refresh = document.querySelector('meta[http-equiv="refresh" i]');
        const frames = document.querySelectorAll('iframe').length;
        L(text ? 'info' : 'warn', '页面结构（' + when + '）：' + document.readyState + '，元素 ' + all + ' 个，body 下 ' + (b ? b.children.length : 0) + ' 个，看得见的字 ' + text + ' 个' +
          (hidden.length ? '，body 藏着（' + hidden.join('、') + '）' : '') +
          (cls(document.documentElement) ? '，html 类 ' + cls(document.documentElement) : '') + (cls(b) ? '，body 类 ' + cls(b) : '') +
          '，框架 ' + frames + ' 个' + (document.querySelector('noscript') ? '，有 noscript' : '') +
          (refresh ? '，meta 刷新 ' + String(refresh.content || '').slice(0, 120) : '') +
          '；内嵌脚本 ' + inl.length + ' 段共 ' + inlBytes + ' 字；外部脚本 ' + ext.length + ' 个' + (ext.length ? '：' + ext.slice(0, 12).join('，') : '') + nav());
      } catch (e) { L('warn', '页面结构看不了：' + (e && e.message || e)); }
    };
    const later = () => { setTimeout(() => shape('加载完 3 秒'), 3000); setTimeout(() => shape('加载完 10 秒'), 10000); };
    if (document.readyState === 'complete') later(); else addEventListener('load', later, { once: true });
  }
  // 诊断: is this page shown and focused, as the browser sees it, and do its timers come on time
  // (a page the browser takes for a background one gets its timers slowed).
  if (isTop || home) {
    const vis = () => { let f = ''; try { f = document.hasFocus() ? '，有焦点' : '，没焦点'; } catch (e) { /* none */ } return document.visibilityState + f; };
    L('info', '页面可见状态：' + vis());
    document.addEventListener('visibilitychange', () => L('info', '可见状态变了：' + vis()));
    addEventListener('focus', () => L('info', '页面拿到焦点'));
    addEventListener('blur', () => L('info', '页面失去焦点'));
    let tick = Date.now(), lateN = 0, lateMax = 0, told = 0;
    setInterval(() => {
      const n = Date.now();
      const late = n - tick - 1000;
      tick = n;
      if (late <= 1000) return;
      lateN++; lateMax = Math.max(lateMax, late);
      if (n - told < 5000) return;
      L('warn', '计时器晚到：' + lateN + ' 次晚了 1 秒以上，最多晚 ' + lateMax + ' ms（' + vis() + '）');
      lateN = 0; lateMax = 0; told = n;
    }, 1000);
  }
  call(home ? { kind: 'boot' } : { kind: 'boot', url: location.href, top: isTop, rs: document.readyState, ms: Date.now() - t0 }).then((list) => {
    answered = true;
    L('info', '拿到 ' + (Array.isArray(list) ? list.length : 0) + ' 个脚本，等了 ' + (Date.now() - t0) + ' ms，现在页面状态 ' + document.readyState);
    if (list && list.error) { say(list.error); return; }
    if (home && (!list || !list.length)) say('没找到这个脚本，或者它停用了');
    (Array.isArray(list) ? list : []).forEach(whenReady);
  });
};

