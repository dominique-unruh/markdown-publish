// JS overlay injected into every preview page. Adds:
//   - macro-click popup (plain click on a `[class*="mdpub-macro-"]` element) reads
//     window.mdpubMacros[name] (defined in macros.mathjax.html) and shows a popup
//   - Ctrl+Shift+click → POST {line} to the sidecar OpenServer
//
// MathJax reload + status-badge updates are handled by Quarto's own preview loop.
// We listen for `quarto-preview-reload` events to keep the badge in sync if available.

export const SCRIPT = (sidecarPort) => `
(function () {
  const SIDECAR = 'http://localhost:${sidecarPort}/open';

  // ---- status badge ------------------------------------------------------
  const STATUS = document.createElement('div');
  STATUS.id = 'mdpub-status';
  Object.assign(STATUS.style, {
    position: 'fixed', right: '8px', bottom: '8px',
    background: '#222', color: '#9f9', font: '12px monospace',
    padding: '4px 8px', borderRadius: '4px', zIndex: 99999,
    opacity: '0.85', pointerEvents: 'none'
  });
  STATUS.textContent = 'mdpub idle';
  document.addEventListener('DOMContentLoaded', () => document.body.appendChild(STATUS));
  function setStatus(text, color) {
    STATUS.textContent = text;
    STATUS.style.color = color || '#9f9';
  }

  // ---- popup div ---------------------------------------------------------
  const POPUP = document.createElement('div');
  POPUP.id = 'mdpub-popup';
  Object.assign(POPUP.style, {
    position: 'fixed', display: 'none', zIndex: 99998,
    background: '#222', color: '#eee',
    font: '13px/1.4 ui-monospace, monospace',
    padding: '8px 10px', borderRadius: '6px',
    boxShadow: '0 2px 12px rgba(0,0,0,.35)',
    maxWidth: '360px', whiteSpace: 'pre-wrap', wordBreak: 'break-word'
  });
  document.addEventListener('DOMContentLoaded', () => document.body.appendChild(POPUP));
  function hidePopup() { POPUP.style.display = 'none'; }
  function showPopup(html, x, y) {
    POPUP.innerHTML = html;
    POPUP.style.display = 'block';
    const pad = 8, vw = innerWidth, vh = innerHeight;
    POPUP.style.left = Math.min(x, vw - POPUP.offsetWidth - pad) + 'px';
    POPUP.style.top  = Math.min(y, vh - POPUP.offsetHeight - pad) + 'px';
  }
  document.addEventListener('keydown', (e) => { if (e.key === 'Escape') hidePopup(); });
  document.addEventListener('click', (e) => {
    if (POPUP.style.display === 'block' && !POPUP.contains(e.target)) hidePopup();
  });
  function escHtml(s) {
    return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
  }

  // ---- macro click → popup ---------------------------------------------
  function findMacroName(target) {
    let el = target;
    while (el && el !== document.body) {
      if (el.classList) {
        for (const c of el.classList) {
          if (c.startsWith('mdpub-macro-')) return c.slice('mdpub-macro-'.length);
        }
      }
      el = el.parentNode;
    }
    return null;
  }
  document.addEventListener('click', (e) => {
    if (e.ctrlKey || e.shiftKey || e.altKey || e.metaKey) return;
    const name = findMacroName(e.target);
    if (!name) return;
    const m = (window.mdpubMacros || {})[name];
    if (!m) return;
    e.preventDefault(); e.stopPropagation();
    const args = m.arity > 0 ? '{...} '.repeat(m.arity).trim() : '';
    const head = '<b>' + escHtml(m.name) + (args ? ' ' + escHtml(args) : '') + '</b>';
    const def  = m.latex ? '<div style="margin-top:4px;color:#9ec">' + escHtml(m.latex) + '</div>' : '';
    const lab  = m.label ? '<div style="margin-top:4px;color:#aaa">' + escHtml(m.label) + '</div>' : '';
    showPopup(head + def + lab, e.clientX + 8, e.clientY + 8);
  }, true);

  // ---- Ctrl+Shift+click → source jump ----------------------------------
  // The id on each block is mdpub-line-INDEX where INDEX is the position in
  // document order (assigned by sourcepos.lua). Translate INDEX -> {file,line}
  // via the map injected by macros-codegen / lines-codegen.
  function findIndex(target) {
    let el = target;
    while (el && el !== document.body) {
      if (el.id && el.id.startsWith('mdpub-line-')) {
        const n = parseInt(el.id.slice('mdpub-line-'.length), 10);
        if (!isNaN(n)) return n;
      }
      if (el.dataset && el.dataset['mdpubLine']) {
        const n = parseInt(el.dataset['mdpubLine'], 10);
        if (!isNaN(n)) return n;
      }
      el = el.parentNode;
    }
    return null;
  }
  document.addEventListener('click', (e) => {
    if (!(e.ctrlKey && e.shiftKey)) return;
    const idx = findIndex(e.target);
    const map = window.mdpubLineMap || [];
    const entry = (idx != null && idx >= 0) ? map[idx] : null;
    if (!entry) { setStatus('mdpub: no position here', '#f99'); return; }
    e.preventDefault();
    setStatus('mdpub: opening ' + entry.file + ':' + entry.line, '#9f9');
    fetch(SIDECAR, {
      method: 'POST',
      headers: {'content-type': 'application/json'},
      body: JSON.stringify({file: entry.file, line: entry.line, col: 1})
    }).then(r => r.json()).then(j => {
      setStatus(j.ok ? ('mdpub: opened ' + j.file + ':' + j.line) : ('mdpub: ' + j.error),
                j.ok ? '#9f9' : '#f99');
    }).catch(err => setStatus('mdpub: ' + err, '#f99'));
  }, true);

  // hover outlines
  const style = document.createElement('style');
  style.textContent =
    '[id^="mdpub-line-"]:hover{outline:1px dashed #88a;cursor:zoom-in}' +
    '[class*="mdpub-macro-"]{cursor:help}' +
    '[class*="mdpub-macro-"]:hover{outline:1px dotted #fc9}';
  document.head.appendChild(style);

  // self-test hatch — visit page with #mdpub-test, check document.title for result
  if (location.hash === '#mdpub-test') {
    setTimeout(() => {
      const el = document.querySelector('[class*="mdpub-macro-"]');
      if (!el) { document.title = 'mdpub-test: no macro element'; return; }
      const r = el.getBoundingClientRect();
      el.dispatchEvent(new MouseEvent('click', { bubbles:true, cancelable:true,
        clientX: r.left + 5, clientY: r.top + 5, view: window }));
      setTimeout(() => {
        const pop = document.getElementById('mdpub-popup');
        document.title = 'mdpub-test: display=' + (pop && pop.style.display) +
                         ' htmlLen=' + (pop && pop.innerHTML.length);
      }, 200);
    }, 3500);
  }
})();
`;
