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

  function findLine(target) {
    let el = target;
    while (el && el !== document.body) {
      if (el.id && el.id.startsWith('mdpub-line-')) {
        const line = parseInt(el.id.slice('mdpub-line-'.length), 10);
        if (!isNaN(line)) return line;
      }
      if (el.dataset && el.dataset.start) {
        const m = /^line:(\\d+)/.exec(el.dataset.start);
        if (m) return parseInt(m[1], 10);
      }
      el = el.parentNode;
    }
    return null;
  }

  document.addEventListener('click', (e) => {
    if (!(e.ctrlKey && e.shiftKey)) return;
    const line = findLine(e.target);
    if (!line) { setStatus('mdpub: no position here', '#f99'); return; }
    e.preventDefault();
    setStatus('mdpub: opening line ' + line, '#9f9');
    fetch(SIDECAR, {
      method: 'POST',
      headers: {'content-type': 'application/json'},
      body: JSON.stringify({line: line, col: 1})
    }).then(r => r.json()).then(j => {
      setStatus(j.ok ? ('mdpub: opened ' + j.file + ':' + line) : ('mdpub: ' + j.error), j.ok ? '#9f9' : '#f99');
    }).catch(err => setStatus('mdpub: ' + err, '#f99'));
  }, true);

  // hover outline
  const style = document.createElement('style');
  style.textContent = '[id^="mdpub-line-"]:hover{outline:1px dashed #88a;cursor:zoom-in}';
  document.head.appendChild(style);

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
