// Tiny single-purpose HTTP server: POST /open  →  emacsclient.
// Lives on a separate port from the proxy because the overlay JS calls it
// cross-origin; we set Access-Control-Allow-Origin: * accordingly.

import { createServer } from "node:http";
import { spawnSync } from "node:child_process";
import { resolve as resolvePath, sep as pathSep } from "node:path";

// `defaultEntry` is the fallback when the request body doesn't specify a file.
// Clicks on top-level blocks include the actual file (potentially an include
// target), so we honour that — but only if the path is inside the project root.
export function startOpenServer(port, defaultEntry, adapter = emacsclient,
                                projectRoot = resolvePath(defaultEntry, "..")) {
  const server = createServer((req, res) => {
    res.setHeader("Access-Control-Allow-Origin", "*");
    res.setHeader("Access-Control-Allow-Methods", "POST, OPTIONS");
    res.setHeader("Access-Control-Allow-Headers", "content-type");
    if (req.method === "OPTIONS") { res.writeHead(204); res.end(); return; }
    if (req.url !== "/open" || req.method !== "POST") {
      res.writeHead(404); res.end("not found"); return;
    }
    const chunks = [];
    req.on("data", (c) => chunks.push(c));
    req.on("end", () => {
      let body;
      try { body = JSON.parse(Buffer.concat(chunks).toString("utf8")); }
      catch { res.writeHead(400); res.end("bad json"); return; }
      const line = Number(body.line) || 1;
      const col  = Number(body.col)  || 1;
      let file = body.file ? resolvePath(body.file) : defaultEntry;
      // refuse to open files outside the project root (defence in depth: a hostile
      // page on the same machine could otherwise abuse this to open arbitrary files)
      if (!file.startsWith(projectRoot + pathSep) && file !== defaultEntry) {
        res.writeHead(403, { "content-type": "application/json" });
        res.end(JSON.stringify({ ok: false, error: "file outside project root: " + file }));
        return;
      }
      const r = adapter(file, line, col);
      if (r.ok) {
        res.writeHead(200, { "content-type": "application/json" });
        res.end(JSON.stringify({ ok: true, file, line, col }));
      } else {
        res.writeHead(500, { "content-type": "application/json" });
        res.end(JSON.stringify({ ok: false, error: r.error }));
      }
    });
  });
  server.listen(port, "127.0.0.1");
  return server;
}

export function emacsclient(file, line, col) {
  const r = spawnSync("emacsclient", ["--no-wait", `+${line}:${col}`, file],
    { encoding: "utf8" });
  if (r.status === 0) return { ok: true };
  return { ok: false, error: (r.stderr || r.stdout || "emacsclient failed").trim() };
}

export function vscode(file, line, col) {
  const r = spawnSync("code", ["--goto", `${file}:${line}:${col}`], { encoding: "utf8" });
  if (r.status === 0) return { ok: true };
  return { ok: false, error: (r.stderr || r.stdout || "code failed").trim() };
}
