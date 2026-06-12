#!/usr/bin/env node
// mdpub CLI for the Quarto-based implementation.
//
//   mdpub build   --dir DIR [--to html|pdf|both]   ─ runs `quarto render` inside DIR
//   mdpub preview --dir DIR [--port P] [--open-port P]
//                                                    ─ starts a Node proxy in front of
//                                                      `quarto preview` that injects the
//                                                      overlay JS into every HTML response,
//                                                      and runs the OpenServer sidecar
//                                                      for the editor RPC.
//
// The proxy is needed because Quarto's preview server can't be configured to inject
// scripts into pages. Instead of fighting it, we sit in front: forward every request,
// rewrite HTML responses to add `<script>${OVERLAY}</script>` before `</body>`.

import { spawn } from "node:child_process";
import { createServer, request as httpRequest } from "node:http";
import { resolve, basename } from "node:path";
import { fileURLToPath } from "node:url";
import { existsSync } from "node:fs";
import { SCRIPT as OVERLAY } from "./overlay.mjs";
import { startOpenServer } from "./open-server.mjs";

const __dirname = fileURLToPath(new URL(".", import.meta.url));

function parseArgs(argv) {
  const out = { _: [] };
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a.startsWith("--")) {
      const k = a.slice(2);
      const v = argv[i + 1] && !argv[i + 1].startsWith("--") ? argv[++i] : true;
      out[k] = v;
    } else out._.push(a);
  }
  return out;
}

function runQuarto(args, opts = {}) {
  return new Promise((resolveP, rejectP) => {
    const p = spawn("quarto", args, { stdio: "inherit", ...opts });
    p.on("error", rejectP);
    p.on("exit", (code) => code === 0 ? resolveP() : rejectP(new Error("quarto exit " + code)));
  });
}

async function cmdBuild(args) {
  const dir = resolve(args.dir || ".");
  const to  = args.to || "html";
  if (!existsSync(resolve(dir, "_quarto.yml"))) {
    throw new Error("no _quarto.yml in " + dir);
  }
  const targets = to === "both" ? ["html", "pdf"] : [to];
  for (const t of targets) {
    await runQuarto(["render", "--to", t], { cwd: dir });
  }
}

// ─── preview proxy ─────────────────────────────────────────────────────────

async function cmdPreview(args) {
  const dir       = resolve(args.dir || ".");
  const port      = Number(args.port || 5173);
  const openPort  = Number(args["open-port"] || (port + 1));
  const entry     = findEntry(dir, args.entry);

  // start sidecar for the editor RPC
  startOpenServer(openPort, entry);
  console.error(`[mdpub] editor RPC at http://localhost:${openPort}/open`);

  // start `quarto preview --no-browser --port=<inner>` as a child; pick an inner
  // port (port + 2) so our proxy uses the user-facing one.
  const innerPort = port + 2;
  const child = spawn("quarto", [
    "preview", "--no-browser", "--port", String(innerPort), "--host", "127.0.0.1",
  ], { cwd: dir, stdio: ["ignore", "inherit", "inherit"] });
  child.on("exit", (c) => process.exit(c ?? 1));

  // wait briefly for quarto to bind
  await sleep(2500);

  // proxy server that injects our overlay script into HTML responses
  const overlayScript = `<script>${OVERLAY(openPort)}</script>`;
  const server = createServer((req, res) => {
    // Force upstream to send uncompressed responses — we rewrite HTML bodies
    // in-place and don't want to deal with gzip decoding here.
    const upHeaders = { ...req.headers, "accept-encoding": "identity" };
    delete upHeaders.host;
    const upstream = httpRequest(
      {
        hostname: "127.0.0.1",
        port: innerPort,
        path: req.url,
        method: req.method,
        headers: upHeaders,
      },
      (upRes) => {
        const ctype = (upRes.headers["content-type"] || "").toLowerCase();
        if (ctype.includes("text/html")) {
          // buffer + rewrite
          const chunks = [];
          upRes.on("data", (c) => chunks.push(c));
          upRes.on("end", () => {
            let body = Buffer.concat(chunks).toString("utf8");
            if (body.includes("</body>")) {
              body = body.replace("</body>", overlayScript + "\n</body>");
            } else {
              body += overlayScript;
            }
            const hdrs = { ...upRes.headers };
            delete hdrs["content-length"]; // length changed
            delete hdrs["content-encoding"]; // we have plain text now
            res.writeHead(upRes.statusCode || 200, hdrs);
            res.end(body);
          });
        } else {
          res.writeHead(upRes.statusCode || 200, upRes.headers);
          upRes.pipe(res);
        }
      }
    );
    upstream.on("error", (err) => {
      res.writeHead(502, { "content-type": "text/plain" });
      res.end("upstream error: " + err.message);
    });
    req.pipe(upstream);
  });

  server.listen(port, "127.0.0.1", () => {
    console.error(`[mdpub] preview proxy at http://127.0.0.1:${port}/  →  quarto on :${innerPort}`);
  });

  process.on("SIGINT", () => { child.kill("SIGTERM"); process.exit(0); });
}

function findEntry(dir, hint) {
  if (hint) return resolve(dir, hint);
  for (const cand of ["index.qmd", "main.qmd"]) {
    const p = resolve(dir, cand);
    if (existsSync(p)) return p;
  }
  // fall back to first .qmd
  const fs = require("node:fs");
  const files = fs.readdirSync(dir).filter((f) => f.endsWith(".qmd"));
  if (!files.length) throw new Error("no .qmd in " + dir);
  return resolve(dir, files[0]);
}

function sleep(ms) { return new Promise((r) => setTimeout(r, ms)); }

// ─── entry ────────────────────────────────────────────────────────────────

const [cmd, ...rest] = process.argv.slice(2);
const args = parseArgs(rest);

const handlers = { build: cmdBuild, preview: cmdPreview };
const h = handlers[cmd];
if (!h) {
  console.error("usage: mdpub <build|preview> [--dir DIR] [...]");
  process.exit(2);
}
try {
  await h(args);
} catch (e) {
  console.error("error:", e.message);
  process.exit(1);
}
