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
  if (msg.kind === 'home-of') {
    // sandbox.html come up as a tab of its own (see there): the script page this tab left, if any.
    if (!sender.tab || !String(sender.url || '').startsWith(browser.runtime.getURL('sandbox.html'))) return null;
    const h = homeOf.get(sender.tab.id) || null;
    D(h ? 'info' : 'warn', sender.tab.id, sender.url, h ? '脚本回自己的页面：回到 ' + h : '脚本回自己的页面，但这个标签不是从脚本页面出去的：留在空白页');
    return h;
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

// The list comes from Iris over a port the background opens (connectNative): Iris sends it as soon
// as the port opens and again whenever it changes. (Asking with sendNativeMessage did reach Iris,
// but its reply never came back.) The port is reopened until it holds.
let loaded = false;
let lastError = 'Iris 还没发来脚本列表';
let gotList;
let ready = new Promise((resolve) => { gotList = resolve; });
async function useList(list) {
  scripts = list;
  loaded = true;
  gotList();
  // The values of scripts that were removed go with them.
  const ids = new Set(scripts.map((s) => s.id));
  const all = await browser.storage.local.get(null);
  const gone = Object.keys(all).filter((k) => k.startsWith('v:') && !ids.has(k.slice(2)));
  if (gone.length) await browser.storage.local.remove(gone);
  for (const id of [...cache.keys()]) if (!ids.has(id)) cache.delete(id);
}
const fresh = async () => {
  if (loaded) return;
  await Promise.race([ready, new Promise((r) => setTimeout(r, 8000))]);
};
// 诊断 (实验功能): what the engine does, sent to Iris for its log (only while Iris says it is on).
// A few at a time (a short wait gathers them); what came before the port: kept until it opens.
let iris = null;
let diagOn = false;
let diagQ = [];
let diagTimer = 0;
const nameOf = (id) => { const s = scripts.find((x) => x.id === id); return s ? s.meta.name : String(id); };
function D(lv, tab, url, text, src) {
  if (!diagOn && iris) return;
  diagQ.push({ s: src || '引擎', l: lv, tab: tab >= 0 ? 'E' + tab : '', u: String(url || '').slice(0, 300), x: String(text).slice(0, 1000) });
  if (diagQ.length > 500) diagQ.splice(0, diagQ.length - 500);
  if (!diagTimer) diagTimer = setTimeout(flushDiag, 150);
}
function flushDiag() {
  diagTimer = 0;
  if (!iris || !diagOn || !diagQ.length) { if (iris && !diagOn) diagQ = []; return; }
  try { iris.postMessage({ kind: 'diag', items: diagQ }); diagQ = []; } catch (e) { /* next time */ }
}
self.addEventListener('error', (e) => D('error', -1, '', '后台报错：' + e.message + ' (' + e.filename + ':' + e.lineno + ')'));
self.addEventListener('unhandledrejection', (e) => D('error', -1, '', '后台未处理的错误：' + (e.reason && e.reason.message || e.reason)));

function listenToIris() {
  let port;
  try { port = browser.runtime.connectNative('iris'); } catch (e) { lastError = String(e && e.message || e); setTimeout(listenToIris, 1000); return; }
  iris = port;
  port.onMessage.addListener((m) => {
    if (m && m.kind === 'scripts' && Array.isArray(m.scripts)) { useList(m.scripts); D('info', -1, '', '收到脚本列表：' + m.scripts.length + ' 个（' + m.scripts.filter((x) => x.enabled).map((x) => x.meta.name).join('、') + '）'); }
    if (m && m.kind === 'diag') {
      diagOn = !!m.on;
      flushDiag();
      for (const p of pages.keys()) { try { p.postMessage({ kind: 'diag', on: diagOn }); } catch (e) { /* gone */ } }
    }
  });
  port.onDisconnect.addListener(() => {
    if (iris === port) iris = null;
    lastError = '和 Iris 的连接断了' + (port.error ? '：' + port.error.message : '');
    setTimeout(listenToIris, 1000);
  });
}
listenToIris();

// A script's values: read from storage once, then kept here (one object for everyone).
const loading = new Map();
function values(id) {
  if (cache.has(id)) return Promise.resolve(cache.get(id));
  if (!loading.has(id)) {
    const k = 'v:' + id;
    loading.set(id, browser.storage.local.get(k).then((r) => {
      if (!cache.has(id)) cache.set(id, r[k] || {});
      loading.delete(id);
      return cache.get(id);
    }));
  }
  return loading.get(id);
}
// Written to storage behind the pages' backs: one write at a time, each of a script's values as
// they are by then (many writes in a row make one). Nothing waits for it: pages are told at once.
const dirty = new Set();
let writing = false;
function persist(id) {
  dirty.add(id);
  if (!writing) writeValues();
}
async function writeValues() {
  writing = true;
  while (dirty.size) {
    const id = dirty.values().next().value;
    dirty.delete(id);
    try { await browser.storage.local.set({ ['v:' + id]: cache.get(id) }); } catch (e) { D('error', -1, '', '存值写入存储失败：' + nameOf(id) + '：' + (e && e.message || e)); }
  }
  writing = false;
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

// A script on its own page (home.html, in the sandboxed frame) going to another address: in
// Tampermonkey its page is a tab of its own and the whole tab goes there (the script ends with it,
// and when it is done there it comes back: its page loads again and carries on). The same here: the
// frame's request is dropped and the tab itself goes (home.js), its script page noted for the way
// back. The script, coming back, goes to where it was, which here is the frame's address
// (sandbox.html): that page, finding itself a tab, asks for the noted script page ('home-of').
// A POST (or a page that cannot be reached) still goes to a new tab, the script's page staying.
const homeOf = new Map(); // tab id → the script page (home.html#…) it went out from
try {
  const home = browser.runtime.getURL('home.html');
  const own = browser.runtime.getURL('');
  const homePort = (tabId) => {
    for (const p of pages.keys()) {
      const s = p.sender || {};
      if (s.tab && s.tab.id === tabId && !s.frameId && String(s.url || '').startsWith(home)) return p;
    }
    return null;
  };
  browser.webRequest.onBeforeRequest.addListener((d) => {
    if (d.parentFrameId !== 0 || !String(d.documentUrl || '').startsWith(home) || d.url.startsWith(own)) return {};
    const method = d.method || 'GET';
    const port = method === 'GET' ? homePort(d.tabId) : null;
    if (port) {
      try {
        port.postMessage({ kind: 'home-go', url: d.url });
        homeOf.set(d.tabId, port.sender.url);
        D('info', d.tabId, d.documentUrl, '主页里的脚本要跳到 ' + d.url + '（GET）：整个标签跳过去，回来时回到这个主页');
        return { cancel: true };
      } catch (e) { /* its page is gone: a new tab, as below */ }
    }
    D('info', d.tabId, d.documentUrl, '主页里的脚本要跳到 ' + d.url + '（' + method + '）：改成开新标签');
    browser.tabs.create({ url: d.url, active: true }).then(
      (t) => D('info', d.tabId, d.documentUrl, '新标签开好了：E' + t.id),
      (e) => D('error', d.tabId, d.documentUrl, '开新标签失败：' + (e && e.message || e)));
    return { cancel: true };
  }, { urls: ['<all_urls>'], types: ['sub_frame'] }, ['blocking']);
  D('info', -1, '', '已在看主页框里的跳转');
} catch (e) { D('error', -1, '', '看不了主页框里的跳转：' + (e && e.message || e)); }

// 诊断: the requests pages make that do things (page loads, frames, XHR/fetch, beacons, form
// posts), one line each when it ends: method, address, what it was, and how it ended (status, or the
// error, e.g. NS_BINDING_ABORTED when the page went before it finished). No bodies, no headers.
const netStart = new Map();
const NET_TYPES = ['main_frame', 'sub_frame', 'xmlhttprequest', 'beacon', 'ping', 'other'];
try {
  const watched = (d) => d.tabId >= 0 && !(iris && !diagOn);
  browser.webRequest.onBeforeRequest.addListener((d) => {
    if (watched(d)) netStart.set(d.requestId, Date.now());
  }, { urls: ['<all_urls>'], types: NET_TYPES });
  // For a page or a frame: what it asked as (the browser it said it was, the languages) and what came
  // back (how much, what kind, from which server, how many cookies it set). No cookie, no body.
  const asked = new Map(); // request id → its line
  const got = new Map();
  const H = (hs, n) => { const h = (hs || []).find((x) => x.name.toLowerCase() === n); return h ? String(h.value || '') : ''; };
  const PAGES = ['main_frame', 'sub_frame'];
  browser.webRequest.onSendHeaders.addListener((d) => {
    if (!netStart.has(d.requestId)) return;
    const hs = d.requestHeaders;
    asked.set(d.requestId, '发出：UA ' + H(hs, 'user-agent') + '；语言 ' + (H(hs, 'accept-language') || '无') + '；带 cookie ' + (H(hs, 'cookie') ? H(hs, 'cookie').split(';').length + ' 个' : '无') +
      '；其它头 ' + hs.map((x) => x.name).filter((n) => !/^(user-agent|accept-language|cookie)$/i.test(n)).join(','));
  }, { urls: ['<all_urls>'], types: PAGES }, ['requestHeaders']);
  browser.webRequest.onHeadersReceived.addListener((d) => {
    if (!netStart.has(d.requestId)) return;
    const hs = d.responseHeaders;
    const sc = hs.filter((x) => x.name.toLowerCase() === 'set-cookie').length;
    got.set(d.requestId, '回来：' + (H(hs, 'content-type') || '没说类型') + (H(hs, 'content-length') ? '，长 ' + H(hs, 'content-length') : '') +
      (H(hs, 'content-encoding') ? '，' + H(hs, 'content-encoding') : '') + (H(hs, 'server') ? '，server ' + H(hs, 'server').slice(0, 40) : '') +
      (H(hs, 'location') ? '，转到 ' + H(hs, 'location').slice(0, 200) : '') + (H(hs, 'refresh') ? '，refresh ' + H(hs, 'refresh').slice(0, 120) : '') +
      (sc ? '，设了 ' + sc + ' 个 cookie' : ''));
  }, { urls: ['<all_urls>'], types: PAGES }, ['responseHeaders']);
  const end = (d, how, lv) => {
    const t0 = netStart.get(d.requestId);
    netStart.delete(d.requestId);
    const a = asked.get(d.requestId); asked.delete(d.requestId);
    const g = got.get(d.requestId); got.delete(d.requestId);
    if (t0 == null) return;
    const size = typeof d.responseSize === 'number' && d.responseSize > 0 ? '，收到 ' + d.responseSize + ' 字节' : '';
    D(lv, d.tabId, d.documentUrl || d.originUrl || '', d.method + ' ' + d.url + '（' + d.type + (d.frameId ? '，子框架' : '') + '）→ ' + how + '，' + (Date.now() - t0) + ' ms' + size +
      (g ? '｜' + g : '') + (a ? '｜' + a : ''), '网络');
  };
  browser.webRequest.onCompleted.addListener((d) => end(d, String(d.statusCode), d.statusCode >= 400 ? 'warn' : 'info'), { urls: ['<all_urls>'], types: NET_TYPES });
  browser.webRequest.onBeforeRedirect.addListener((d) => end(d, d.statusCode + ' 转到 ' + d.redirectUrl, 'info'), { urls: ['<all_urls>'], types: NET_TYPES });
  browser.webRequest.onErrorOccurred.addListener((d) => end(d, '没完成：' + d.error, 'error'), { urls: ['<all_urls>'], types: NET_TYPES });
} catch (e) { D('error', -1, '', '看不了网络请求：' + (e && e.message || e)); }
// 诊断, the rest of what a page loads (its scripts, styles, images, fonts, media): only those that
// failed or took 3 seconds or more, so a page stuck on one of them shows which.
try {
  const SUB_TYPES = ['script', 'stylesheet', 'image', 'font', 'media', 'websocket', 'object'];
  const subStart = new Map();
  const watched = (d) => d.tabId >= 0 && !(iris && !diagOn);
  browser.webRequest.onBeforeRequest.addListener((d) => {
    if (watched(d)) subStart.set(d.requestId, Date.now());
  }, { urls: ['<all_urls>'], types: SUB_TYPES });
  const end = (d, how, bad) => {
    const t0 = subStart.get(d.requestId);
    subStart.delete(d.requestId);
    if (t0 == null) return;
    const ms = Date.now() - t0;
    if (!bad && ms < 3000) return;
    D(bad ? 'warn' : 'info', d.tabId, d.documentUrl || d.originUrl || '', d.method + ' ' + d.url + '（' + d.type + (d.frameId ? '，子框架' : '') + '）→ ' + how + '，' + ms + ' ms', '网络');
  };
  browser.webRequest.onCompleted.addListener((d) => end(d, String(d.statusCode), d.statusCode >= 400), { urls: ['<all_urls>'], types: SUB_TYPES });
  browser.webRequest.onErrorOccurred.addListener((d) => end(d, '没完成：' + d.error, true), { urls: ['<all_urls>'], types: SUB_TYPES });
} catch (e) { D('error', -1, '', '看不了页面资源：' + (e && e.message || e)); }

browser.tabs.onRemoved.addListener((tabId) => {
  tabData.delete(tabId);
  homeOf.delete(tabId);
  const o = opened.get(tabId);
  if (o) {
    opened.delete(tabId);
    try { o.port.postMessage({ kind: 'tab-closed', hid: o.hid }); } catch (e) { /* opener gone */ }
  }
});

browser.runtime.onConnect.addListener((port) => {
  if (port.name !== 'iris') return;
  pages.set(port, new Set());
  const tabId = port.sender && port.sender.tab ? port.sender.tab.id : -1;
  const purl = (port.sender && port.sender.url) || '';
  const frame = port.sender && port.sender.frameId ? '（子框架 ' + port.sender.frameId + '）' : '';
  D('info', tabId, purl, '页面连上后台' + frame + (tabId < 0 ? '；拿不到标签编号（GM_getTab/GM_saveTab 用不了）' : ''));
  // Which tab the extension calls this one (the page passes it on to Iris for the log).
  try { port.postMessage({ kind: 'you', tabId, diag: diagOn }); } catch (e) { /* gone */ }
  port.onDisconnect.addListener(() => {
    const ids = [...(pages.get(port) || [])].map(nameOf);
    pages.delete(port);
    D('info', tabId, purl, '页面和后台断开' + frame + (ids.length ? '（它跑着 ' + ids.join('、') + '）' : ''));
  });
  port.onMessage.addListener(async (m) => {
    const reply = (result) => { try { port.postMessage({ cid: m.cid, result }); } catch (e) { /* gone */ } };
    switch (m.kind) {
      case 'boot': {
        const t0 = Date.now();
        D('info', tabId, purl, '页面要脚本' + frame + '：页面状态 ' + (m.rs || '?') + '，引擎起来后 ' + (m.ms == null ? '?' : m.ms) + ' ms' + (loaded ? '' : '；脚本列表还没到，等它'));
        await fresh();
        if (!loaded) D('error', tabId, purl, '等了 ' + (Date.now() - t0) + ' ms 还没有脚本列表：' + lastError);
        const list = [];
        for (const s of scripts) {
          if (!s.enabled || !runsOn(s, m.url) || (!m.top && s.meta.noframes)) continue;
          list.push({ id: s.id, meta: s.meta, code: s.code, values: await values(s.id) });
          pages.get(port).add(s.id);
        }
        reply(list);
        D('info', tabId, purl, '给了 ' + list.length + ' 个脚本' + (list.length ? '：' + list.map((x) => x.meta.name + '（' + (x.meta.runAt || 'document-idle') + '，' + Object.keys(x.values || {}).length + ' 个存值）').join('、') : '') + '，用时 ' + (Date.now() - t0) + ' ms');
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
        if (!pages.get(port).has(m.id)) { D('warn', tabId, purl, '丢弃了一次存值：' + nameOf(m.id) + ' 的「' + m.key + '」（这页没登记这个脚本）'); break; }
        D('info', tabId, purl, '存值：' + nameOf(m.id) + ' 的「' + m.key + '」' + (m.remove ? '删除' : '，' + (JSON.stringify(m.value) || '').length + ' 字节') + (m.at ? '，页面发出后 ' + (Date.now() - m.at) + ' ms 收到' : ''));
        // In the order the page sent them, and the other pages told at once, in that order: a page
        // never gets a value older than one it already has (as in Tampermonkey).
        const v = cache.has(m.id) ? cache.get(m.id) : await values(m.id);
        const old = v[m.key];
        if (m.remove) delete v[m.key]; else v[m.key] = m.value;
        persist(m.id);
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
          D('info', tabId, purl, '脚本要开新标签（GM_openInTab）' + (m.active !== false ? '，切过去' : '，后台打开') + '：' + m.url);
          const tab = await browser.tabs.create({ url: m.url, active: m.active !== false });
          opened.set(tab.id, { port, hid: m.hid });
          D('info', tabId, purl, '新标签开好了：E' + tab.id);
          reply({ ok: true, tabId: tab.id });
        } catch (e) { D('error', tabId, purl, '开新标签失败：' + (e && e.message || e)); reply({ ok: false, error: String(e && e.message || e) }); }
        break;
      }
      case 'close-opened': {
        for (const [id, o] of opened) if (o.port === port && o.hid === m.hid) { try { await browser.tabs.remove(id); } catch (e) { /* gone */ } }
        break;
      }
      case 'close-me': D('info', tabId, purl, '脚本关掉自己的标签（window.close）'); if (tabId >= 0) { try { await browser.tabs.remove(tabId); } catch (e) { /* gone */ } } break;
      case 'get-tab': { const d = tabData.get(tabId) || {}; D('info', tabId, purl, 'GM_getTab：' + (tabId < 0 ? '没有标签编号，给了空的' : (Object.keys(d).length ? '有 ' + Object.keys(d).join('、') : '空的'))); reply(d); break; }
      case 'save-tab': D(tabId < 0 ? 'warn' : 'info', tabId, purl, 'GM_saveTab：' + (tabId < 0 ? '没有标签编号，没存上' : '存 ' + (Object.keys(m.data || {}).join('、') || '（空）'))); if (tabId >= 0) tabData.set(tabId, m.data || {}); break;
      case 'diag-log': D(m.l || 'info', tabId, purl, m.x || '', m.s); break;
    }
  });
});
