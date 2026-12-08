'use strict';
// A script's own page in Iris (its tile on the home screen):
// home.html#<script id>&top=<status bar>&bottom=<gesture bar> (CSS px).
// The script runs in a sandboxed frame (sandbox.html): no extension powers, no access to this page;
// it reaches the background only through here, and only as itself.
(() => {
  if (window.top !== window) return; // never inside another page
  const q = new URLSearchParams(location.hash.slice(1).replace(/^([^&=]+)(&|$)/, 'id=$1$2'));
  const id = q.get('id') || '';
  const top = Math.max(0, Number(q.get('top')) || 0);
  const bottom = Math.max(0, Number(q.get('bottom')) || 0);
  const frame = document.getElementById('f');
  // The frame fills the screen, under the status bar too; the script is told how tall that bar is
  // (GM_info.iris.top) and keeps its own content below it.
  frame.style.top = '0';
  frame.style.height = '100%';
  frame.src = 'sandbox.html#top=' + top + '&bottom=' + bottom;
  // 诊断: the frame got another page (the script went somewhere in it rather than in a tab).
  let loads = 0;
  frame.addEventListener('load', () => {
    loads++;
    if (loads > 1) { try { bg.postMessage({ kind: 'diag-log', l: 'warn', x: '主页框里换了一页（第 ' + loads + ' 次加载）' }); } catch (e) { /* none */ } }
  });

  const bg = browser.runtime.connect({ name: 'iris' });
  // To the frame: what the background sends, except other scripts' value changes.
  bg.onMessage.addListener((m) => {
    // The script went to another address: the whole tab goes (see bg.js).
    if (m && m.kind === 'home-go') { location.href = m.url; return; }
    if (m && m.kind === 'value' && m.id !== id) return;
    frame.contentWindow.postMessage(m, '*');
  });
  addEventListener('message', (e) => {
    if (e.source !== frame.contentWindow) return;
    const m = e.data;
    if (!m || typeof m !== 'object') return;
    // The frame's own colour fills the strip under the status bar.
    if (m.kind === 'iris-bg') { if (typeof m.color === 'string') document.body.style.background = m.color; return; }
    if (m.kind === 'boot') { bg.postMessage({ kind: 'boot-home', id, cid: m.cid }); return; }
    if ('id' in m) m.id = id; // acts only as its own script
    bg.postMessage(m);
  });
})();
