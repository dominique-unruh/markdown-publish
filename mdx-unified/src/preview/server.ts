import { createServer } from "node:http";
import { readFile } from "node:fs/promises";
import { WebSocketServer } from "ws";
import chokidar from "chokidar";
import type { MdpubConfig } from "../config/schema.js";
import { build } from "../pipeline.js";
import { openInEditor } from "./jump.js";

type Opts = {
  entry: string;
  baseDir: string;
  port: number;
  flags: string[];
  config: MdpubConfig;
};

export async function startPreviewServer(opts: Opts): Promise<void> {
  let lastHtml = "";

  async function rebuild(): Promise<void> {
    try {
      const r = await build({
        entry: opts.entry,
        target: "html",
        flags: opts.flags,
        config: opts.config,
        baseDir: opts.baseDir,
      });
      lastHtml = injectClient(r.output);
      console.log(`[rebuild] ok (${lastHtml.length} bytes)`);
    } catch (err) {
      lastHtml = errorPage((err as Error).message);
      console.error(`[rebuild] error: ${(err as Error).message}`);
    }
  }

  await rebuild();

  const server = createServer(async (req, res) => {
    const url = req.url ?? "/";
    if (url === "/" || url === "/index.html") {
      res.writeHead(200, { "content-type": "text/html; charset=utf-8" });
      res.end(lastHtml);
      return;
    }
    if (url === "/__mdpub/open" && req.method === "POST") {
      let body = "";
      req.on("data", (c) => (body += c.toString()));
      req.on("end", async () => {
        try {
          const data = JSON.parse(body) as { file: string; line: number; column: number };
          console.log(`[open] ${data.file}:${data.line}:${data.column}`);
          await openInEditor(data, opts.config.preview);
          res.writeHead(200);
          res.end("ok");
        } catch (e) {
          const msg = (e as Error).message;
          console.error(`[open] failed: ${msg}`);
          res.writeHead(500);
          res.end(msg);
        }
      });
      return;
    }
    res.writeHead(404);
    res.end("not found");
  });

  const wss = new WebSocketServer({ noServer: true });
  server.on("upgrade", (req, socket, head) => {
    if (req.url === "/__mdpub/ws") {
      wss.handleUpgrade(req, socket, head, (ws) => wss.emit("connection", ws, req));
    } else {
      socket.destroy();
    }
  });

  const watcher = chokidar.watch([opts.baseDir], {
    ignored: /(?:^|[\/\\])(?:node_modules|dist|\.git|out)(?:[\/\\]|$)/,
    ignoreInitial: true,
  });
  watcher.on("all", async (_event, path) => {
    if (!/\.(mdx|md|ts|tsx|js|mjs|json)$/.test(path)) return;
    await rebuild();
    for (const client of wss.clients) {
      try {
        client.send("reload");
      } catch {
        /* ignore */
      }
    }
  });

  server.listen(opts.port, () => {
    console.log(`[preview] http://localhost:${opts.port}`);
  });
}

const CLIENT_SCRIPT = `
<style>
  #mdpub-badge {
    position: fixed; bottom: 8px; right: 8px; z-index: 9999;
    background: #222; color: #ddd; font: 12px/1.4 system-ui, sans-serif;
    padding: 4px 8px; border-radius: 4px; opacity: 0.85; pointer-events: none;
  }
  [data-pos]:hover { outline: 1px dashed rgba(0,120,255,0.5); cursor: pointer; }
</style>
<div id="mdpub-badge">mdpub: Ctrl+Shift+click to edit</div>
<script>
(() => {
  const badge = document.getElementById("mdpub-badge");
  const flash = (msg, ok) => {
    if (!badge) return;
    badge.textContent = "mdpub: " + msg;
    badge.style.background = ok ? "#075" : "#a22";
    clearTimeout(window.__mdpubT);
    window.__mdpubT = setTimeout(() => {
      badge.textContent = "mdpub: Ctrl+Shift+click to edit";
      badge.style.background = "#222";
    }, 2000);
  };
  const ws = new WebSocket("ws://" + location.host + "/__mdpub/ws");
  ws.addEventListener("message", (e) => { if (e.data === "reload") location.reload(); });
  function caret(e) {
    if (document.caretPositionFromPoint) {
      const cp = document.caretPositionFromPoint(e.clientX, e.clientY);
      if (cp) return { node: cp.offsetNode, offset: cp.offset };
    }
    if (document.caretRangeFromPoint) {
      const r = document.caretRangeFromPoint(e.clientX, e.clientY);
      if (r) return { node: r.startContainer, offset: r.startOffset };
    }
    return { node: e.target, offset: 0 };
  }
  function parsePos(s) {
    const parts = s.split(":");
    const col = parseInt(parts.pop(), 10);
    const line = parseInt(parts.pop(), 10);
    return { file: parts.join(":"), line, column: col };
  }
  function advance(pos, text, count) {
    let { file, line, column } = pos;
    const n = Math.min(count, text.length);
    for (let i = 0; i < n; i++) {
      if (text.charCodeAt(i) === 10) { line++; column = 1; }
      else column++;
    }
    return { file, line, column };
  }
  function resolve(node, offset) {
    if (!node) return null;
    // Element click (e.g. on an image, or between children): just use its data-start
    if (node.nodeType !== 3) {
      let el = node;
      while (el && !(el.dataset && el.dataset.start)) el = el.parentElement;
      return el ? parsePos(el.dataset.start) : null;
    }
    // Text node: anchor = previous element sibling's data-end, or
    // ancestor's data-start if none.
    let anchor = null;
    let prev = node.previousSibling;
    while (prev && prev.nodeType !== 1) prev = prev.previousSibling;
    if (prev && prev.dataset && prev.dataset.end) {
      anchor = parsePos(prev.dataset.end);
    } else {
      let par = node.parentElement;
      while (par && !(par.dataset && par.dataset.start)) par = par.parentElement;
      if (!par) return null;
      anchor = parsePos(par.dataset.start);
    }
    return advance(anchor, node.data || "", offset);
  }
  document.addEventListener("click", async (e) => {
    if (!(e.ctrlKey && e.shiftKey)) return;
    const c = caret(e);
    const pos = resolve(c.node, c.offset);
    if (!pos) {
      console.log("[mdpub] no source position", c);
      flash("no source position here", false);
      return;
    }
    e.preventDefault();
    e.stopPropagation();
    console.log("[mdpub] open", pos);
    const tail = pos.file.split("/").pop();
    flash("opening " + tail + ":" + pos.line + ":" + pos.column, true);
    try {
      const r = await fetch("/__mdpub/open", {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify(pos),
      });
      if (!r.ok) {
        const t = await r.text();
        console.error("[mdpub] open failed:", t);
        flash("error: " + t, false);
      }
    } catch (err) {
      console.error("[mdpub] open threw:", err);
      flash("network error", false);
    }
  });
})();
</script>
`;

function injectClient(html: string): string {
  if (html.includes("</body>")) {
    return html.replace("</body>", `${CLIENT_SCRIPT}\n</body>`);
  }
  return html + CLIENT_SCRIPT;
}

function errorPage(message: string): string {
  return `<!doctype html><html><body style="font-family:system-ui;padding:2rem">
<h1 style="color:#c00">Build error</h1>
<pre style="background:#fdd;padding:1rem;white-space:pre-wrap">${escape(message)}</pre>
${CLIENT_SCRIPT}
</body></html>`;
}

function escape(s: string): string {
  return s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;");
}
