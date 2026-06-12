#!/usr/bin/env node
// Build a JSON file mapping `block-index → { file, line }` so the preview's
// Ctrl+Shift+click handler can resolve clicks back to the source location.
//
// Why this isn't done by Pandoc's `+sourcepos`: that extension is only available
// on the `commonmark_x` reader, but switching readers fragments Quarto's
// shortcode placeholders (each inline gets wrapped in `<span data-pos=…>`,
// chopping the shortcode UUID/hex marker across multiple spans so Quarto
// can't post-process them). Doing the scan in pre-render keeps us on Pandoc's
// `markdown` reader and shortcodes / includes / raw-tex keep working.
//
// We expand `{{< include FILE >}}` ourselves (string-level) so the resulting
// block-index list matches what Quarto/Pandoc will produce after its own
// include expansion. Each entry of the output JSON records the *original*
// source file and line — clicks on included-file content jump into that file,
// not into the parent.

import { readFileSync, writeFileSync, existsSync } from "node:fs";
import { resolve, dirname } from "node:path";

const projectRoot = process.argv[2] ?? process.cwd();
const entries     = process.argv.slice(3).length
  ? process.argv.slice(3)
  : ["index.qmd"];

const out = [];
const seen = new Set();

const includeLineRe = /^\s*\{\{<\s*include\s+([^\s>]+)\s*>\}\}\s*$/;

function scanFile(absPath, depth = 0) {
  if (depth > 16) throw new Error("include nesting too deep: " + absPath);
  if (!existsSync(absPath)) {
    throw new Error("missing file: " + absPath);
  }
  const lines = readFileSync(absPath, "utf8").split("\n");
  const baseDir = dirname(absPath);
  let inBlock = false;
  let inFence = false;
  for (let i = 0; i < lines.length; i++) {
    const raw  = lines[i];
    const text = raw.trim();
    // Toggle inside fenced code blocks — we don't index lines inside them.
    if (/^(```|~~~)/.test(text)) {
      inFence = !inFence;
      if (!inFence) inBlock = false;
      continue;
    }
    if (inFence) continue;

    const incMatch = raw.match(includeLineRe);
    if (incMatch) {
      // Recurse into the included file. Don't index the include line itself.
      inBlock = false;
      const included = resolve(baseDir, incMatch[1]);
      scanFile(included, depth + 1);
      continue;
    }
    if (text === "") {
      inBlock = false;
      continue;
    }
    if (!inBlock) {
      out.push({ file: absPath, line: i + 1 });
      inBlock = true;
    }
  }
}

for (const entry of entries) {
  const abs = resolve(projectRoot, entry);
  if (seen.has(abs)) continue;
  seen.add(abs);
  scanFile(abs);
}

const outPath = resolve(projectRoot, "_mdpub-lines.json");
writeFileSync(outPath, JSON.stringify(out, null, 0));
console.log(`[lines-codegen] wrote ${outPath} (${out.length} blocks)`);
