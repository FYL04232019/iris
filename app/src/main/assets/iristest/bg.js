'use strict';
// The background page: what Tampermonkey's GM_xmlhttpRequest and GM_openInTab do today.
browser.runtime.onMessage.addListener(async (msg, sender) => {
  if (msg.kind === 'fetch') {
    // SiteFlow asks a site with the login it has (anonymous: false). Here: the same address the
    // page has, with its cookies, from the extension (not from the page).
    try {
      const r = await fetch(msg.url, { credentials: 'include', cache: 'no-store', redirect: 'follow' });
      const text = await r.text();
      const title = (text.match(/<title[^>]*>([\s\S]*?)<\/title>/i) || [])[1] || '';
      return { ok: true, status: r.status, length: text.length, title: title.trim().slice(0, 80),
        found: msg.word ? text.includes(msg.word) : null, finalUrl: r.url };
    } catch (e) {
      return { ok: false, error: String(e && e.message || e) };
    }
  }
  if (msg.kind === 'tab') {
    // Consora opens a tab for a task and closes it when done.
    try {
      const timeout = (ms, what) => new Promise((_, no) => setTimeout(() => no(new Error(what + ' 超过 ' + ms / 1000 + ' 秒没回应')), ms));
      const tab = await Promise.race([browser.tabs.create({ url: msg.url, active: true }), timeout(8000, 'tabs.create')]);
      await new Promise((r) => setTimeout(r, 2500));
      await Promise.race([browser.tabs.remove(tab.id), timeout(5000, 'tabs.remove')]);
      return { ok: true, id: tab.id };
    } catch (e) {
      return { ok: false, error: String(e && e.message || e) };
    }
  }
  return null;
});

// ---------------------------------------------------------------------------------------------
// The userscript engine's background half. Iris (the app) keeps the installed scripts and gives
// them here; each page's iris.js asks which scripts run on it (with their stored values) and runs
// them; what they ask of the browser comes here:
//   values   GM_setValue & co: one set per script, in this extension's storage (no page can read
//            it), changes passed on to the other pages running the same script
//   requests GM_xmlhttpRequest: only to the addresses the script's @connect lets it reach;
//            with the site's cookies unless anonymous
//   tabs     GM_openInTab (and onclose), window.close, GM_getTab / GM_saveTab
// ---------------------------------------------------------------------------------------------
let scripts = [];
const cache = new Map(); // script id → its values (loaded once, written through)
const pages = new Map(); // ports of the pages' iris.js → the ids of the scripts running there
const tabData = new Map(); // tab id → GM_saveTab's object
const opened = new Map(); // tab id → { port, hid } (GM_openInTab's handle in the page that opened it)

// The background starts with the extension, before Iris has set up its side: the first asks can
// fail. Until a list has come, every page asking (boot) tries again; the port is reopened until it holds.
let loaded = false;
let lastError = '';
async function loadScripts() {
  try {
    const late = (ms, what) => new Promise((_, no) => setTimeout(() => no(new Error(what)), ms));
    // A short ping first: tells a message that never arrives from a list too big to come back.
    const pong = await Promise.race([browser.runtime.sendNativeMessage('iris', { kind: 'ping' }), late(5000, '试通消息 5 秒没回应')]);
    if (pong !== 'pong' && !(pong && pong.pong)) throw new Error('试通消息回的是 ' + JSON.stringify(pong));
    const r = await Promise.race([browser.runtime.sendNativeMessage('iris', { kind: 'scripts' }), late(10000, '试通了，但脚本列表 10 秒没回应')]);
    if (!r || !Array.isArray(r.scripts)) throw new Error('Iris 回的不是脚本列表：' + JSON.stringify(r).slice(0, 80));
    scripts = r.scripts;
    loaded = true;
  } catch (e) {
    console.error('[Iris] scripts not loaded yet', e);
    lastError = String((e && e.message) || e);
    return;
  }
  // The values of scripts that were removed go with them.
  const ids = new Set(scripts.map((s) => s.id));
  const all = await browser.storage.local.get(null);
  const gone = Object.keys(all).filter((k) => k.startsWith('v:') && !ids.has(k.slice(2)));
  if (gone.length) await browser.storage.local.remove(gone);
  for (const id of [...cache.keys()]) if (!ids.has(id)) cache.delete(id);
}
let ready = loadScripts();
const fresh = async () => { await ready; if (!loaded) { ready = loadScripts(); await ready; } };
function listenToIris() {
  let port;
  try { port = browser.runtime.connectNative('iris'); } catch (e) { setTimeout(listenToIris, 1000); return; }
  port.onMessage.addListener((m) => { if (m && m.kind === 'changed') ready = loadScripts(); });
  port.onDisconnect.addListener(() => setTimeout(listenToIris, 1000));
  // Connected (again): the list may have changed meanwhile.
  ready = loadScripts();
}
listenToIris();

async function values(id) {
  if (!cache.has(id)) {
    const k = 'v:' + id;
    cache.set(id, (await browser.storage.local.get(k))[k] || {});
  }
  return cache.get(id);
}

// --- Where a script runs: @match patterns, @include / @exclude globs (or /regex/).
function escapeRe(s) { return s.replace(/[.+?^${}()|[\]\\]/g, '\\$&'); }
function matchPattern(p, url) {
  if (p === '<all_urls>') return /^(https?|file|ftp):/.test(url);
  const m = /^(\*|https?|file|ftp):\/\/([^/]*)(\/.*)?$/.exec(p);
  if (!m) return false;
  let u;
  try { u = new URL(url); } catch (e) { return false; }
  const scheme = u.protocol.slice(0, -1);
  if (m[1] === '*' ? !/^https?$/.test(scheme) : m[1] !== scheme) return false;
  const host = m[2].replace(/:\d+$/, '');
  if (host !== '*') {
    if (host.startsWith('*.')) {
      const base = host.slice(2);
      if (u.hostname !== base && !u.hostname.endsWith('.' + base)) return false;
    } else if (u.hostname !== host) return false;
  }
  const path = m[3] || '/';
  return new RegExp('^' + path.split('*').map(escapeRe).join('.*') + '$').test(u.pathname + u.search);
}
function glob(g, url) {
  if (g.length > 2 && g.startsWith('/') && g.endsWith('/')) {
    try { return new RegExp(g.slice(1, -1)).test(url); } catch (e) { return false; }
  }
  if (g === '*') return true;
  return new RegExp('^' + g.split('*').map(escapeRe).join('.*') + '$').test(url);
}
function runsOn(s, url) {
  const m = s.meta;
  const yes = m.match.some((p) => matchPattern(p, url)) || m.include.some((g) => glob(g, url));
  if (!yes) return false;
  return !(m.excludeMatch.some((p) => matchPattern(p, url)) || m.exclude.some((g) => glob(g, url)));
}

// --- @connect: the host itself, or one under it; * for any; self for the page's own host.
function mayConnect(s, url, pageUrl) {
  let host;
  try { host = new URL(url).hostname; } catch (e) { return false; }
  let page = '';
  try { page = new URL(pageUrl).hostname; } catch (e) { /* none */ }
  return s.meta.connect.some((c) => {
    c = c.trim().toLowerCase();
    if (c === '*') return true;
    if (c === 'self') return host === page;
    if (c === 'localhost') return host === 'localhost' || host === '127.0.0.1';
    return host === c || host.endsWith('.' + c);
  });
}

async function request(port, m) {
  const s = scripts.find((x) => x.id === m.id);
  const d = m.d || {};
  const send = (type, res) => { try { port.postMessage({ kind: 'xhr', rid: m.rid, type, res }); } catch (e) { /* page gone */ } };
  if (!s) return send('error', { status: 0, statusText: '', error: 'script not installed' });
  const pageUrl = (port.sender && port.sender.url) || '';
  if (!mayConnect(s, d.url, pageUrl)) {
    let host = d.url;
    try { host = new URL(d.url).hostname; } catch (e) { /* as is */ }
    return send('error', { status: 0, statusText: '', finalUrl: d.url,
      error: 'Refused to connect to "' + host + '": not permitted by @connect' });
  }
  const ctl = new AbortController();
  requests.set(m.rid, ctl);
  let timedOut = false;
  const timer = d.timeout > 0 ? setTimeout(() => { timedOut = true; ctl.abort(); }, d.timeout) : 0;
  try {
    const headers = new Headers();
    for (const [k, v] of Object.entries(d.headers || {})) { try { headers.set(k, String(v)); } catch (e) { /* not allowed */ } }
    const r = await fetch(d.url, {
      method: (d.method || 'GET').toUpperCase(),
      headers,
      body: d.data == null || /^(GET|HEAD)$/i.test(d.method || 'GET') ? undefined : d.data,
      credentials: d.anonymous ? 'omit' : 'include',
      cache: d.nocache ? 'no-store' : 'default',
      redirect: 'follow',
      signal: ctl.signal,
    });
    let responseText = '';
    let response;
    const type = (d.responseType || '').toLowerCase();
    if (type === 'arraybuffer') response = await r.arrayBuffer();
    else if (type === 'blob') response = await r.blob();
    else {
      responseText = await r.text();
      if (type === 'json') { try { response = JSON.parse(responseText); } catch (e) { response = undefined; } }
      else response = responseText;
    }
    const responseHeaders = [...r.headers].map(([k, v]) => k + ': ' + v).join('\r\n');
    send('load', { status: r.status, statusText: r.statusText, readyState: 4, finalUrl: r.url,
      responseHeaders, responseText, response });
  } catch (e) {
    if (timedOut) send('timeout', { status: 0, statusText: '', readyState: 4, finalUrl: d.url });
    else if (ctl.signal.aborted) send('abort', { status: 0, statusText: '', readyState: 4, finalUrl: d.url });
    else send('error', { status: 0, statusText: '', readyState: 4, finalUrl: d.url, error: String(e && e.message || e) });
  } finally {
    clearTimeout(timer);
    requests.delete(m.rid);
  }
}
const requests = new Map(); // rid → AbortController

browser.tabs.onRemoved.addListener((tabId) => {
  tabData.delete(tabId);
  const o = opened.get(tabId);
  if (o) {
    opened.delete(tabId);
    try { o.port.postMessage({ kind: 'tab-closed', hid: o.hid }); } catch (e) { /* opener gone */ }
  }
});

browser.runtime.onConnect.addListener((port) => {
  if (port.name !== 'iris') return;
  pages.set(port, new Set());
  port.onDisconnect.addListener(() => pages.delete(port));
  const tabId = port.sender && port.sender.tab ? port.sender.tab.id : -1;
  port.onMessage.addListener(async (m) => {
    const reply = (result) => { try { port.postMessage({ cid: m.cid, result }); } catch (e) { /* gone */ } };
    switch (m.kind) {
      case 'boot': {
        await fresh();
        const list = [];
        for (const s of scripts) {
          if (!s.enabled || !runsOn(s, m.url) || (!m.top && s.meta.noframes)) continue;
          list.push({ id: s.id, meta: s.meta, code: s.code, values: await values(s.id) });
          pages.get(port).add(s.id);
        }
        reply(list);
        break;
      }
      case 'boot-home': {
        // A script's own page (home.js asks, for the one script it is for).
        await fresh();
        if (!loaded) { reply({ error: '拿不到脚本列表：' + lastError }); break; }
        const s = scripts.find((x) => x.id === m.id && x.enabled);
        if (!s) { reply({ error: '列表里有 ' + scripts.length + ' 个脚本，没有这一个（' + m.id + '），或者它停用了' }); break; }
        pages.get(port).add(s.id);
        reply([{ id: s.id, meta: { ...s.meta, runAt: 'document-end' }, code: s.code, values: await values(s.id) }]);
        break;
      }
      case 'set': {
        if (!pages.get(port).has(m.id)) break;
        const v = await values(m.id);
        const old = v[m.key];
        if (m.remove) delete v[m.key]; else v[m.key] = m.value;
        await browser.storage.local.set({ ['v:' + m.id]: v });
        for (const [p, ids] of pages) {
          if (p === port || !ids.has(m.id)) continue;
          try { p.postMessage({ kind: 'value', id: m.id, key: m.key, old, value: m.remove ? undefined : m.value }); } catch (e) { /* gone */ }
        }
        break;
      }
      case 'xhr': if (pages.get(port).has(m.id)) request(port, m); break;
      case 'xhr-abort': { const c = requests.get(m.rid); if (c) c.abort(); break; }
      case 'open': {
        try {
          const tab = await browser.tabs.create({ url: m.url, active: m.active !== false });
          opened.set(tab.id, { port, hid: m.hid });
          reply({ ok: true, tabId: tab.id });
        } catch (e) { reply({ ok: false, error: String(e && e.message || e) }); }
        break;
      }
      case 'close-opened': {
        for (const [id, o] of opened) if (o.port === port && o.hid === m.hid) { try { await browser.tabs.remove(id); } catch (e) { /* gone */ } }
        break;
      }
      case 'close-me': if (tabId >= 0) { try { await browser.tabs.remove(tabId); } catch (e) { /* gone */ } } break;
      case 'get-tab': reply(tabData.get(tabId) || {}); break;
      case 'save-tab': if (tabId >= 0) tabData.set(tabId, m.data || {}); break;
    }
  });
});
