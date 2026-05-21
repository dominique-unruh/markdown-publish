# @mdpub/core (mdx-unified)

Programmable, multi-output document toolkit built on MDX + unified.

A single `.mdx` source renders to:

- **HTML** (with MathJax-rendered formulas)
- **LaTeX** (`.tex`) with configurable document class, packages, preamble
- **PDF** via `latexmk` over the generated `.tex`

Author documents as code: real TypeScript imports, JS expressions inside the
prose, conditional sections, reusable components, shared math macros.

## Install / build

```bash
npm install
npm run build
```

`latexmk` (or `pdflatex`) needs to be installed for PDF output.

## Run the example

```bash
node dist/cli.js build examples/paper/main.mdx --out examples/paper/out --flag full --pdf
```

That writes `main.html`, `main.tex`, and `main.pdf`.

Live preview with HMR:

```bash
node dist/cli.js preview examples/paper/main.mdx --port 5173 --flag full
```

**Ctrl+Shift+click** any element in the browser to open its source in Emacs
(via `emacsclient --no-wait +line:col file`). Start the Emacs server first
(`M-x server-start` or set `(server-start)` in your init).

Note: Alt+click is intercepted by most Linux window managers (window-move
shortcut), so it can't reach the browser; Ctrl+Shift+click avoids that.
A status badge in the bottom-right of the preview shows what's happening.

## Author surface

Two equivalent styles — pick what fits the section. Both compile to the same Doc tree.

**Lean (preferred for prose):** `$...$` / `$$...$$` for math, markdown headings for structure.

```mdx
import { When, SymbolIndex, Include } from "@mdpub/core";
import { norm, Real } from "./math-macros.js";

# Title
## Introduction

We define $T$ acting on $\norm{v}$ in $\R$.

$$
\sigma = \sqrt{\frac{1}{n} \sum_{i=1}^{n} (x_i - \mu)^2}
$$

<When flag="full">*Long-version-only content.*</When>

<Include src="./sections/proof.mdx" />
<SymbolIndex />
```

Math macros (defined via `mathMacro()`) used inside `$...$` are auto-detected
and added to the LaTeX preamble + MathJax config.

**Verbose (when you want explicit programmatic control):**

```mdx
import { Section, formula as f } from "@mdpub/core";
import { norm } from "./math-macros.js";

<Section title="Introduction" level={2}>
  We define {f("T")} acting on {f(norm.call("v"))} with explicit symbol labels:
  {f("\\sigma", { symbols: { "\\sigma": "stddev" } })}.
</Section>
```

Use the verbose form when you need to attach metadata (e.g. symbol labels)
or programmatically construct the formula source.

Math macros are declared once and emitted to both LaTeX (`\newcommand`) and
MathJax (`tex.macros`):

```js
import { mathMacro } from "@mdpub/core";
export const norm = mathMacro({
  name: "norm",
  arity: 1,
  latex: String.raw`\lVert#1\rVert`,
});
```

## Configuration

`mdpub.config.ts` (or `.js`/`.mjs`) next to your entry MDX. See
`src/config/schema.ts` for the full type.

## Architecture

- `src/core/jsx-runtime.ts` — custom JSX factory: every JSX call returns a
  `DocNode` (not a React element).
- `src/core/doc.ts` — `DocNode` discriminated union.
- `src/core/context.ts` — `AsyncLocalStorage`-backed render context (flags,
  macros, symbols, required packages).
- `src/pipeline.ts` — wraps `@mdx-js/mdx` `evaluate()` with our runtime,
  produces a `DocNode` tree, dispatches to a renderer.
- `src/render/html/` — `DocNode → hast → rehype-mathjax → HTML string`.
- `src/render/latex/` — `DocNode → .tex string`. Configurable preamble,
  context-aware escaping, soft wrap that respects `\(...\)` and environments.
- `src/render/pdf.ts` — `latexmk`/`pdflatex` subprocess.
- `src/preview/` — HTTP + WS preview server, jump-to-source via
  `IntelliJAdapter` (extensible `EditorAdapter` interface).

## Tests

```bash
npm run build && node --test dist/test/*.test.js
```

## Limitations

- The symbol extractor uses regex; manual override via the `symbols:` option
  on `formula()` is intended for cases where the heuristic is wrong.
- Jump-to-source covers MDX elements with source positions; positions are
  not preserved through JS expressions inside `{...}`.
- PDF previewer reload is via the `.pdf` file; no SyncTeX click-through yet.
- `@mdpub/core` self-resolves from within this repo via a `node_modules`
  symlink (`node_modules/@mdpub/core -> ..`); downstream users would consume
  this as a published package.
