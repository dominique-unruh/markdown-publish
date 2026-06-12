package mdpub.preview

/** JS overlay injected into rendered HTML by Helium's `inlineJS`. Adds
  * Ctrl+Shift+click → POST to the [[OpenServer]], a status badge, hover outlines,
  * and listens for Laika's `/laika/events` SSE stream for live reload. */
object Overlay {

  /** The overlay script, parameterised by the sidecar [[OpenServer]] port (since the
    * RPC endpoint is on a different origin than the preview's). */
  def scriptFor(sidecarPort: Int): String = s"""
(function () {
  const SIDECAR = 'http://localhost:$sidecarPort/open';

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

  // Number every "anchorable" content element in document order. The bundle's
  // Render-phase rewrite computes a parallel lineMap (same set of element types,
  // same order), so the Nth anchorable in the DOM corresponds to entry N of
  // window.mdpubLineMap. We do this client-side because Laika's built-in
  // resolvers rebuild block instances between phases, making AST-level
  // identity-based tagging unreliable.
  const ANCHOR_SELECTOR = 'p, h1, h2, h3, h4, h5, h6, ul, ol, dl, blockquote, pre, table, div.mdpub-math-display';
  // Helium renders the main content inside <main class="content"> or similar;
  // walk a few candidates so the numbering doesn't pick up sidebar / nav blocks.
  function contentRoot() {
    return document.querySelector('main.content')
        || document.getElementById('container')
        || document.body;
  }
  function numberAnchorables() {
    const root = contentRoot();
    if (!root) return false;
    const els = root.querySelectorAll(ANCHOR_SELECTOR);
    if (!els.length) return false;
    els.forEach((el, i) => el.dataset.mdpubIdx = i);
    return true;
  }
  // The inline overlay JS may be evaluated before <main.content> exists. Try
  // on DOMContentLoaded, then on `load`, and if both miss, fall back to a
  // short poll. This is over-engineered for safety but the cost is one call
  // each event.
  document.addEventListener('DOMContentLoaded', () => {
    if (!numberAnchorables()) {
      let tries = 0;
      const iv = setInterval(() => {
        tries++;
        if (numberAnchorables() || tries > 20) clearInterval(iv);
      }, 100);
    }
  });
  window.addEventListener('load', numberAnchorables);

  function findIndex(target) {
    let el = target;
    while (el && el !== document.body) {
      if (el.id && el.id.startsWith('mdpub-line-')) {
        const n = parseInt(el.id.slice('mdpub-line-'.length), 10);
        if (!isNaN(n)) return n;
      }
      if (el.dataset && el.dataset.mdpubIdx != null) {
        const n = parseInt(el.dataset.mdpubIdx, 10);
        if (!isNaN(n)) return n;
      }
      el = el.parentNode;
    }
    return null;
  }

  // Walk up looking for a class like `mdpub-macro-<name>`, return that <name>.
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

  // --- macro click → popup ------------------------------------------------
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
    const pad = 8;
    const w = POPUP.offsetWidth, h = POPUP.offsetHeight;
    const vw = window.innerWidth, vh = window.innerHeight;
    POPUP.style.left = Math.min(x, vw - w - pad) + 'px';
    POPUP.style.top  = Math.min(y, vh - h - pad) + 'px';
  }
  document.addEventListener('keydown', (e) => { if (e.key === 'Escape') hidePopup(); });
  document.addEventListener('click', (e) => {
    // Click outside the popup → close. Click inside → keep open.
    if (POPUP.style.display === 'block' && !POPUP.contains(e.target)) hidePopup();
  });

  function escHtml(s) {
    return String(s)
      .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
  }

  document.addEventListener('click', (e) => {
    if (e.ctrlKey || e.shiftKey || e.altKey || e.metaKey) return; // reserved for source-jump
    const name = findMacroName(e.target);
    if (!name) return;
    const m = (window.mdpubMacros || {})[name];
    if (!m) return;
    e.preventDefault();
    e.stopPropagation();
    const args = m.arity > 0 ? '{...} '.repeat(m.arity).trim() : '';
    const head = '<b>' + escHtml(m.name) + (args ? ' ' + escHtml(args) : '') + '</b>';
    const def  = m.latex ? '<div style="margin-top:4px;color:#9ec">' + escHtml(m.latex) + '</div>' : '';
    const lab  = m.label ? '<div style="margin-top:4px;color:#aaa">' + escHtml(m.label) + '</div>' : '';
    showPopup(head + def + lab, e.clientX + 8, e.clientY + 8);
  }, true);

  // --- Ctrl+Shift+click → source jump -----------------------------------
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

  // ---- self-test hatch (visit page with #mdpub-test to verify popup works) ----
  // Writes the result into the document title so you can read it via `curl --dump-dom`.
  // Useful when something seems broken — confirms the click path independently of UI.
  if (location.hash === '#mdpub-test') {
    setTimeout(() => {
      const el = document.querySelector('[class*="mdpub-macro-"]');
      if (!el) { document.title = 'mdpub-test: no macro element in DOM'; return; }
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

  // Laika SSE reload — Laika emits 'refresh' on its own /laika/events endpoint
  try {
    const src = new EventSource('/laika/events');
    src.addEventListener('message', (e) => {
      if (e.data === 'refresh') location.reload();
    });
    src.addEventListener('error', () => setStatus('mdpub: disconnected', '#f99'));
    src.addEventListener('open', () => setStatus('mdpub: live'));
  } catch (e) {
    console.warn('mdpub: sse unavailable', e);
  }
})();
"""
}
