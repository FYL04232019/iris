'use strict';
// Inside a script's own page (a sandboxed frame: no extension powers): the engine, talking to the
// background through the page above (home.js), runs the one script this page is for.
(() => {
  const listeners = [];
  addEventListener('message', (e) => {
    if (e.source !== parent) return;
    listeners.forEach((f) => f(e.data));
  });
  const bg = {
    postMessage: (m) => parent.postMessage(m, '*'),
    onMessage: { addListener: (f) => listeners.push(f) },
  };
  // On this page nobody can open the developer tools: what went wrong is written on the page.
  const said = [];
  globalThis.__irisSay = (text) => {
    said.push(String(text));
    let box = document.getElementById('iris-said');
    if (!box) {
      box = document.createElement('pre');
      box.id = 'iris-said';
      box.style.cssText = 'position:fixed;left:16px;right:16px;bottom:16px;margin:0;padding:12px;border-radius:12px;' +
        'background:#fff3f2;color:#8c1d18;font:13px/1.5 system-ui,sans-serif;white-space:pre-wrap;word-break:break-all;z-index:2147483647';
      (document.body || document.documentElement).appendChild(box);
    }
    box.textContent = said.join('\n');
  };
  addEventListener('error', (e) => globalThis.__irisSay('出错：' + e.message + (e.filename ? '（' + e.filename.split('/').pop() + ':' + e.lineno + '）' : '')));
  addEventListener('unhandledrejection', (e) => globalThis.__irisSay('出错：' + (e.reason && e.reason.message || e.reason)));
  try { new Function('return 1')(); } catch (e) { globalThis.__irisSay('这个页面不许执行脚本代码（' + e.message + '）'); }
  // What the script itself reports as an error shows too.
  const origError = console.error.bind(console);
  console.error = (...args) => {
    origError(...args);
    globalThis.__irisSay('脚本报错：' + args.map((a) => (a && a.stack) || (a && a.message) || String(a)).join(' ').slice(0, 400));
  };
  // After 5 s: is anything of the script's on the page, and how big (a screen that stays blank).
  setTimeout(() => {
    const els = [...document.documentElement.children].filter((el) => el.tagName !== 'HEAD' && el.id !== 'iris-said')
      .flatMap((el) => (el.tagName === 'BODY' ? [...el.children].filter((c) => c.id !== 'iris-said') : [el]));
    if (!els.length) { globalThis.__irisSay('脚本跑了 5 秒，页面上还什么都没有。'); return; }
    const r = els[0].getBoundingClientRect();
    const inner = els[0].shadowRoot ? els[0].shadowRoot.childElementCount : els[0].childElementCount;
    if (r.width < 2 || r.height < 2 || !inner) {
      globalThis.__irisSay('脚本放了东西，但看不见：' + els.map((el) => el.tagName.toLowerCase() + (el.id ? '#' + el.id : '')).join('、') +
        '，大小 ' + Math.round(r.width) + '×' + Math.round(r.height) + '，里面 ' + inner + ' 个元素，标题「' + document.title + '」');
    }
  }, 5000);
  // Leave no <script> behind: a script may check its page has none (Consora's console does).
  for (const s of [...document.scripts]) s.remove();
  globalThis.__irisEngine(bg, null, true);
  // Tell the page above the colour of this page, for the strip under the status bar.
  const tell = () => {
    const c = getComputedStyle(document.body).backgroundColor;
    const h = getComputedStyle(document.documentElement).backgroundColor;
    const color = c && c !== 'rgba(0, 0, 0, 0)' ? c : h && h !== 'rgba(0, 0, 0, 0)' ? h : '#ffffff';
    parent.postMessage({ kind: 'iris-bg', color }, '*');
  };
  addEventListener('load', () => { tell(); setTimeout(tell, 800); setTimeout(tell, 3000); });
})();
