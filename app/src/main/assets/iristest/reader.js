'use strict';
// 阅读 (实验功能): the page scrolls itself, slowly, until its end. Iris's toolbar is its control
// (play/pause, progress, speed, ✕); this is the page's side, the top page only. Its core (finding
// the part of the page that really scrolls, finding it again as a page rebuilds itself, telling
// the real end from a pause in loading, stopping at a hand on the page) is Universal Auto Reader
// 0.3.2's, by IF.
//
// Told by the app: {read:'start'|'pause'|'resume'|'stop', speed} / {read:'speed', speed}.
// Tells the app: {kind:'read', state, pct} — state: running, paused, done, none (nothing on the
// page scrolls), off (the reader is gone: stopped, or the page became another one).
globalThis.__irisReader = (send) => {
  const C = {
    viewportPerSecond: 0.075, minSpeed: 36, maxSpeed: 90,
    bottomStableMs: 1500, tolerance: 3, reDetectAfterMs: 1200,
    recoveryGraceMs: 2000, recoveryScanMs: 180, dragThreshold: 8,
    rootFastPathMin: 180, internalMinVisible: 24, intentReleaseMs: 350,
  };
  let state = 'off';
  let speed = 1;
  let scroller = null;
  let cached = null;
  let raf = 0;
  let lastFrameAt = 0;
  let bottomStableSince = 0;
  let lastKnownMax = 0;
  let lastProgressAt = 0;
  let recoverySince = 0;
  let lastRecoveryScanAt = 0;
  let doneWatch = 0;
  let doneBaseline = 0;
  let pct = null;
  let told = '';

  const clamp = (v, a, b) => Math.min(b, Math.max(a, v));
  const tell = () => {
    const p = pct == null ? -1 : pct;
    const key = state + '|' + p;
    if (key === told) return;
    told = key;
    send({ kind: 'read', state, pct: p });
  };

  // ---- the part of the page that scrolls ----
  const rootEl = () => document.scrollingElement || document.documentElement || document.body;
  const isDoc = (t) => t === document.scrollingElement || t === document.documentElement || t === document.body;
  const topOf = (t) => isDoc(t) ? (window.scrollY || document.documentElement.scrollTop || document.body.scrollTop || 0) : t.scrollTop;
  const setTop = (t, v) => { if (isDoc(t)) window.scrollTo({ top: v, left: window.scrollX, behavior: 'auto' }); else t.scrollTop = v; };
  const maxOf = (t) => {
    if (isDoc(t)) {
      const d = document.documentElement, b = document.body;
      const h = Math.max(d ? d.scrollHeight : 0, d ? d.offsetHeight : 0, b ? b.scrollHeight : 0, b ? b.offsetHeight : 0);
      return Math.max(0, h - window.innerHeight);
    }
    return Math.max(0, t.scrollHeight - t.clientHeight);
  };
  const viewOf = (t) => isDoc(t) ? window.innerHeight : t.clientHeight;
  const visible = () => {
    const v = window.visualViewport;
    if (!v) return { left: 0, top: 0, right: innerWidth, bottom: innerHeight };
    return { left: v.offsetLeft, top: v.offsetTop, right: v.offsetLeft + v.width, bottom: v.offsetTop + v.height };
  };
  const seen = (r) => {
    const v = visible();
    return [Math.max(0, Math.min(r.right, v.right) - Math.max(r.left, v.left)), Math.max(0, Math.min(r.bottom, v.bottom) - Math.max(r.top, v.top))];
  };
  const scrolls = (s) => s.overflowY === 'auto' || s.overflowY === 'scroll' || s.overflowY === 'overlay';
  const usable = (t) => {
    if (!t || !t.isConnected) return false;
    if (maxOf(t) <= C.tolerance) return false;
    if (isDoc(t)) return true;
    const s = getComputedStyle(t);
    if (s.display === 'none' || s.visibility === 'hidden' || s.visibility === 'collapse' || !scrolls(s)) return false;
    const r = t.getBoundingClientRect();
    if (r.width <= 0 || r.height <= 0) return false;
    const [w, h] = seen(r);
    return w >= C.internalMinVisible && h >= C.internalMinVisible;
  };
  const valid = () => usable(scroller) ? scroller : null;
  const scanInner = (exclude) => {
    if (!document.body) return null;
    let best = null, bestScore = -Infinity;
    const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_ELEMENT);
    for (let n = walker.nextNode(); n; n = walker.nextNode()) {
      if (!(n instanceof HTMLElement) || n === exclude) continue;
      const range = n.scrollHeight - n.clientHeight;
      if (range < 180 || n.clientHeight < 120 || n.clientWidth < 120) continue;
      if (!scrolls(getComputedStyle(n))) continue;
      const [w, h] = seen(n.getBoundingClientRect());
      if (w < 100 || h < 100) continue;
      const score = w * h * Math.log2(range + 2);
      if (score > bestScore) { best = n; bestScore = score; }
    }
    return best;
  };
  const detect = ({ exclude = null, force = false } = {}) => {
    const root = rootEl();
    const range = root ? maxOf(root) : 0;
    if (root && root !== exclude && range >= C.rootFastPathMin) return root;
    if (!force && cached !== exclude && usable(cached)) return cached;
    const inner = scanInner(exclude);
    if (inner) { cached = inner; return inner; }
    if (!usable(cached)) cached = null;
    if (root && root !== exclude && range > C.tolerance) return root;
    return null;
  };
  const progressOf = (t) => {
    if (!t) return null;
    const m = maxOf(t);
    return m <= C.tolerance ? 100 : clamp(Math.round(topOf(t) / m * 100), 0, 100);
  };
  const adopt = (t, now) => {
    scroller = t;
    if (!isDoc(t)) cached = t;
    lastKnownMax = maxOf(t);
    lastProgressAt = now;
    bottomStableSince = 0;
    pct = progressOf(t);
    recoverySince = 0; lastRecoveryScanAt = 0;
    return t;
  };
  const recover = (now, force) => {
    const cur = valid();
    if (cur) { recoverySince = 0; lastRecoveryScanAt = 0; return cur; }
    if (!recoverySince) recoverySince = now;
    if (!force && now - lastRecoveryScanAt < C.recoveryScanMs) return null;
    lastRecoveryScanAt = now;
    if (cached && !usable(cached)) cached = null;
    const d = detect({ force: true });
    return d ? adopt(d, now) : null;
  };

  // ---- states ----
  const go = (next) => {
    if (state === 'done' && next !== 'done') stopDoneWatch();
    if (next !== 'running') { cancelAnimationFrame(raf); raf = 0; }
    state = next;
    watchNav(next === 'running' || next === 'paused' || next === 'done');
    tell();
  };
  const start = (fresh) => {
    stopDoneWatch();
    if (fresh || !valid()) scroller = detect();
    if (!scroller) { pct = null; go('none'); return; }
    lastFrameAt = 0;
    adopt(scroller, performance.now());
    go('running');
    raf = requestAnimationFrame(tick);
  };
  const pause = () => {
    if (state !== 'running') return;
    const p = progressOf(valid());
    if (p != null) pct = p;
    go('paused');
  };
  const finish = () => {
    if (state !== 'running') return;
    pct = 100;
    recoverySince = 0;
    go('done');
    startDoneWatch();
  };
  const stop = () => {
    stopDoneWatch();
    intent = null; pointer = null;
    scroller = null; cached = null; pct = null;
    go('off');
  };
  // Done: more of the page coming in (an endless page, the next chapter appended) makes it readable again.
  const startDoneWatch = () => {
    stopDoneWatch();
    const t = valid() || detect();
    if (!t) return;
    scroller = t;
    doneBaseline = maxOf(t);
    doneWatch = setInterval(() => {
      if (state !== 'done') { stopDoneWatch(); return; }
      const cur = valid() || detect();
      if (!cur) return;
      if (cur !== scroller) {
        adopt(cur, performance.now());
        if (topOf(cur) < maxOf(cur) - C.tolerance) { pct = progressOf(cur); go('paused'); return; }
        doneBaseline = maxOf(cur);
        return;
      }
      const m = maxOf(cur);
      if (m <= doneBaseline + C.tolerance) return;
      doneBaseline = m;
      pct = progressOf(cur);
      go('paused');
    }, 500);
  };
  function stopDoneWatch() { if (doneWatch) { clearInterval(doneWatch); doneWatch = 0; } doneBaseline = 0; }

  function tick(now) {
    if (state !== 'running') return;
    // A finger moving the page: the page goes first; only a real scroll from it pauses (below).
    if (intent) { lastFrameAt = now; raf = requestAnimationFrame(tick); return; }
    if (!valid()) {
      const first = !recoverySince;
      if (!recover(now, first)) {
        if (recoverySince && now - recoverySince >= C.recoveryGraceMs) { recoverySince = 0; pause(); return; }
        raf = requestAnimationFrame(tick);
        return;
      }
      lastFrameAt = now;
    }
    if (!lastFrameAt) lastFrameAt = now;
    const dt = Math.min((now - lastFrameAt) / 1000, 0.05);
    lastFrameAt = now;
    const base = clamp(viewOf(scroller) * C.viewportPerSecond, C.minSpeed, C.maxSpeed);
    const step = Math.max(0.1, base * speed * dt);
    const before = topOf(scroller);
    const maxBefore = maxOf(scroller);
    if (maxBefore <= C.tolerance) { finish(); return; }
    // Always try to go down: at the real bottom the browser holds it, and that is the end signal.
    setTop(scroller, before + step);
    const after = topOf(scroller);
    const maxAfter = maxOf(scroller);
    pct = maxAfter <= C.tolerance ? 100 : clamp(Math.round(after / maxAfter * 100), 0, 100);
    tell();
    const movedDown = after > before + 0.05;
    const atBottom = after >= maxAfter - C.tolerance;
    const grew = maxAfter > lastKnownMax + C.tolerance;
    if (movedDown) {
      recoverySince = 0; lastProgressAt = now; bottomStableSince = 0;
    } else if (now - lastProgressAt > C.reDetectAfterMs && !atBottom) {
      const prev = scroller;
      const d = detect({ exclude: prev, force: true });
      lastProgressAt = now;
      if (d && d !== prev) { adopt(d, now); tell(); raf = requestAnimationFrame(tick); return; }
    }
    if (grew) { lastKnownMax = maxAfter; bottomStableSince = 0; }
    // The end: down tried and not moved, at the bottom, nothing new for a while, and one last try.
    if (!movedDown && atBottom && !grew) {
      if (!bottomStableSince) bottomStableSince = now;
      else if (now - bottomStableSince >= C.bottomStableMs) {
        const pb = topOf(scroller), pmb = maxOf(scroller);
        setTop(scroller, pb + Math.max(2, step));
        const moved = topOf(scroller) > pb + 0.05;
        const pma = maxOf(scroller);
        if (!moved && !(pma > pmb + C.tolerance)) { finish(); return; }
        lastKnownMax = pma; lastProgressAt = now; bottomStableSince = 0;
      }
    } else if (!atBottom) bottomStableSince = 0;
    if (maxAfter !== lastKnownMax && !grew) lastKnownMax = maxAfter;
    raf = requestAnimationFrame(tick);
  }

  // ---- a hand on the page pauses ----
  let pointer = null;
  let intent = null;
  let intentTimer = 0;
  const clearIntent = () => { clearTimeout(intentTimer); intentTimer = 0; intent = null; };
  const active = () => state === 'running' || state === 'paused' || state === 'done';
  addEventListener('pointerdown', (e) => {
    if (!active()) return;
    clearIntent();
    pointer = { id: e.pointerId, x: e.clientX, y: e.clientY, armed: false };
  }, { passive: true, capture: true });
  addEventListener('pointermove', (e) => {
    if (!pointer || e.pointerId !== pointer.id || pointer.armed) return;
    const dx = Math.abs(e.clientX - pointer.x), dy = Math.abs(e.clientY - pointer.y);
    if (dy < C.dragThreshold || dy < dx * 0.75) return;
    pointer.armed = true;
    if (intent) return;
    const root = rootEl();
    const act = valid() || scroller || root;
    intent = { root, rootTop: root ? topOf(root) : 0, act, actTop: act ? topOf(act) : 0 };
  }, { passive: true, capture: true });
  const up = (e) => {
    if (!pointer || e.pointerId !== pointer.id) return;
    const armed = pointer.armed;
    pointer = null;
    if (armed && intent) { clearTimeout(intentTimer); intentTimer = setTimeout(clearIntent, C.intentReleaseMs); } else clearIntent();
  };
  addEventListener('pointerup', up, { passive: true, capture: true });
  addEventListener('pointercancel', up, { passive: true, capture: true });
  addEventListener('scroll', (e) => {
    if (!intent) return;
    const t0 = e.target;
    const root = rootEl();
    const t = (!t0 || t0 === document || t0 === window || t0 === document.documentElement || t0 === document.body) ? root : (t0 instanceof Element ? t0 : root);
    let moved;
    if (t === intent.root) moved = Math.abs(topOf(t) - intent.rootTop) > 0.5;
    else if (t === intent.act) moved = Math.abs(topOf(t) - intent.actTop) > 0.5;
    else moved = true;
    if (!moved) return;
    clearIntent();
    pause();
  }, { passive: true, capture: true });
  addEventListener('wheel', () => pause(), { passive: true, capture: true });
  addEventListener('keydown', (e) => {
    if (['ArrowDown', 'ArrowUp', 'PageDown', 'PageUp', 'Home', 'End', ' '].includes(e.key)) pause();
  }, true);
  document.addEventListener('visibilitychange', () => {
    if (document.hidden) { pointer = null; clearIntent(); pause(); } else if (state === 'done' && !doneWatch) startDoneWatch();
  });
  addEventListener('pagehide', () => { pointer = null; clearIntent(); pause(); stopDoneWatch(); });
  addEventListener('pageshow', () => { if (state === 'done') startDoneWatch(); });

  // ---- another page without a reload (a site that changes its address itself) ----
  // Reading sites that only add a page number to the address are the same page; a new heading,
  // a new title with a new address, or the reading part replaced, is another one: the reader goes.
  const norm = (v) => String(v || '').replace(/\s+/g, ' ').trim().slice(0, 180);
  const snap = () => {
    const root = document.querySelector('article, main, [role="main"]') || document.body;
    const sc = valid();
    const h = root && root.querySelector ? root.querySelector('h1') : null;
    return { href: location.href, path: location.pathname, search: location.search, title: norm(document.title),
      heading: norm(h && h.textContent), root, inner: sc && !isDoc(sc) ? sc : null };
  };
  const parts = (p) => p.split('/').filter(Boolean);
  const num = (v) => /^\d+$/.test(v || '');
  const pageNumberOnly = (a, b) => {
    const x = parts(a), y = parts(b);
    if (x.length === y.length) {
      let diff = 0;
      for (let i = 0; i < x.length; i++) {
        if (x[i] === y[i]) continue;
        diff++;
        if (i !== x.length - 1 || !num(x[i]) || !num(y[i])) return false;
      }
      return diff === 1;
    }
    if (Math.abs(x.length - y.length) !== 1) return false;
    const s = x.length < y.length ? x : y, l = x.length < y.length ? y : x;
    for (let i = 0; i < s.length; i++) if (s[i] !== l[i]) return false;
    return num(l[l.length - 1]);
  };
  const another = (a, b) => {
    if (a.inner && !a.inner.isConnected) return true;
    const rootGone = a.root && b.root && a.root !== b.root && !a.root.isConnected;
    if (rootGone) return true;
    const titleChanged = a.title && b.title && a.title !== b.title;
    if (a.heading && b.heading && a.heading !== b.heading) return true;
    const pathChanged = a.path !== b.path;
    if (titleChanged && (pathChanged || a.search !== b.search)) return true;
    if (!pathChanged) return false;
    if (pageNumberOnly(a.path, b.path) && !titleChanged) return false;
    return true;
  };
  let last = null;
  let lastHref = location.href;
  let navTimer = 0;
  // Watched only while reading (nothing runs on a page that is not being read).
  function watchNav(on) {
    if (on && !navTimer) { last = snap(); lastHref = location.href; navTimer = setInterval(checkNav, 400); }
    if (!on && navTimer) { clearInterval(navTimer); navTimer = 0; last = null; }
  }
  function checkNav() {
    if (location.href === lastHref) { last = snap(); return; }
    lastHref = location.href;
    const before = last || snap();
    setTimeout(() => { const now = snap(); if (another(before, now)) stop(); last = now; }, 320);
  }

  return (m) => {
    if (typeof m.speed === 'number' && m.speed > 0 && m.speed <= 4) speed = m.speed;
    if (m.read === 'start') start(true);
    else if (m.read === 'resume') start(false);
    else if (m.read === 'pause') pause();
    else if (m.read === 'stop') stop();
  };
};
