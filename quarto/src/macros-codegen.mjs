#!/usr/bin/env node
// Read math-macros.yaml from the project root (cwd or argv[2]) and emit:
//   - macros.tex                  ─ \newcommand lines for LaTeX preamble
//   - macros.mathjax.html         ─ <script>window.MathJax = { ... }</script>
//                                    + window.mdpubMacros lookup for click-popup
// Both files are picked up by _quarto.yml via `include-in-header`. The MathJax
// macro bodies are wrapped in `\class{mdpub-macro-NAME}{…}` (requires the
// MathJax `[tex]/html` extension, which we also enable here) so the rendered
// HTML elements carry the macro name as a CSS class for the click-popup.

import { readFile, writeFile } from "node:fs/promises";
import { existsSync, readFileSync } from "node:fs";
import { resolve, join } from "node:path";
import YAML from "yaml";

const projectRoot = process.argv[2] ?? process.cwd();
const yamlPath    = resolve(projectRoot, "math-macros.yaml");
const texOut      = resolve(projectRoot, "macros.tex");
const htmlOut     = resolve(projectRoot, "macros.mathjax.html");

// Read the block-index → {file,line} map produced by lines-codegen.mjs (if any)
// and inline it into the same script tag so the overlay can find it on the
// page synchronously, with no extra fetch.
const linesJsonPath = resolve(projectRoot, "_mdpub-lines.json");
const linesJson = existsSync(linesJsonPath)
  ? readFileSync(linesJsonPath, "utf8")
  : "[]";

if (!existsSync(yamlPath)) {
  await writeFile(texOut, "");
  await writeFile(htmlOut, "");
  console.log(`[macros-codegen] no ${yamlPath}; wrote empty files`);
  process.exit(0);
}

const doc = YAML.parse(await readFile(yamlPath, "utf8")) ?? {};
const macros = doc.macros ?? [];

const tex = macros.map(m => {
  if (!m.name || !m.latex) throw new Error(`bad macro: ${JSON.stringify(m)}`);
  const arity = m.arity ?? 0;
  return arity === 0
    ? `\\newcommand{\\${m.name}}{${m.latex}}`
    : `\\newcommand{\\${m.name}}[${arity}]{${m.latex}}`;
}).join("\n") + (macros.length ? "\n" : "");
await writeFile(texOut, tex);

const mjMacros = macros.map(m => {
  const arity = m.arity ?? 0;
  const wrapped = `\\class{mdpub-macro-${m.name}}{${m.latex}}`;
  return arity === 0
    ? `    "${m.name}": ${JSON.stringify(wrapped)}`
    : `    "${m.name}": [${JSON.stringify(wrapped)}, ${arity}]`;
}).join(",\n");

const mdpubMacros = macros.map(m => {
  const arity = m.arity ?? 0;
  return `  "${m.name}": { "name": ${JSON.stringify("\\" + m.name)}, "latex": ${JSON.stringify(m.latex)}, "arity": ${arity}, "label": ${JSON.stringify("macro \\" + m.name)} }`;
}).join(",\n");

// We don't load MathJax ourselves — Quarto's default html-math-method:mathjax
// injects a `<script defer src="…tex-chtml-full.js">` tag in <head>. Because
// `defer` scripts execute after document parsing, this inline `<script>` block
// (included via Quarto's `include-in-header`, which lands before everything else)
// runs first and sets `window.MathJax`. When MathJax's own script then executes,
// it picks up our config, including the `\class{…}`-wrapped macros and the
// `[tex]/html` package needed for `\class` to work.
const html =
`<script>
window.MathJax = {
  loader: { load: ["[tex]/html"] },
  tex: {
    packages: { "[+]": ["html"] },
    inlineMath: [["\\\\(", "\\\\)"]],
    displayMath: [["\\\\[", "\\\\]"]],
    macros: {
${mjMacros}
    }
  },
  chtml: { fontURL: "https://cdn.jsdelivr.net/npm/mathjax@3/es5/output/chtml/fonts/woff-v2" }
};
window.mdpubMacros = {
${mdpubMacros}
};
window.mdpubLineMap = ${linesJson};
</script>
`;
await writeFile(htmlOut, html);

console.log(`[macros-codegen] wrote ${texOut} and ${htmlOut} (${macros.length} macros)`);
