# @mdpub/core (mdx-unified)

Programmable, multi-output document toolkit built on MDX + unified.

A single `.mdx` source renders to:

- **HTML** (with MathJax-rendered formulas)
- **LaTeX** (`.tex`) with configurable document class, packages, preamble
- **PDF** via `latexmk` over the generated `.tex`

Author documents as code: real TypeScript imports, JS expressions inside the
prose, conditional sections, reusable components, shared math macros — plus
markdown-friendly shortcuts (`$...$`, `## Heading`, `:::if[expr]`) so most
documents don't need to touch JSX at all.

## Install / build

```bash
npm install
npm run build
```

`latexmk` (or `pdflatex`) needs to be installed for PDF output.

## Run the example

```bash
node dist/cli.js build examples/paper/lean.mdx --out examples/paper/out --flag full --pdf
```

That writes `lean.html`, `lean.tex`, `lean.pdf`. There's also `main.mdx`
showing the verbose authoring style.

Live preview with HMR (chokidar watches the entry's directory, WebSocket
pushes reloads, math re-renders on every save):

```bash
node dist/cli.js preview examples/paper/lean.mdx --port 5173 --flag full
```

## Jump-to-source (Ctrl+Shift+click)

In the preview window, **Ctrl+Shift+click** any element opens that exact
source position in Emacs (via `emacsclient --no-wait +line:col file`).
Start the Emacs server first (`M-x server-start` or `(server-start)` in
your init).

- The trigger is **Ctrl+Shift+click**, *not* Alt+click — Alt+click is
  intercepted by most Linux window managers (window-move shortcut) before
  the browser sees it.
- A small status badge in the bottom-right of the preview shows what's
  happening (idle / opening file:line / error).
- Hovering any positioned element shows a dashed-blue outline + pointer
  cursor so you can see what will be opened.
- The editor adapter is pluggable (`src/preview/jump.ts`,
  `EmacsclientAdapter` / `VSCodeAdapter`). Choose via `preview.editor`
  in `mdpub.config.ts`.

### How click → source position works

Every emitted HTML element carries `data-start="file:line:col"` and
`data-end="file:line:col"` attributes (added by a rehype plugin walking the
unified hast tree). On click:

1. `caretPositionFromPoint(x, y)` resolves the click to the actual text
   node and offset within it (so the position is character-accurate, not
   just element-accurate).
2. The script picks an *anchor*: the previous element sibling's `data-end`
   if there is one, otherwise the nearest ancestor's `data-start`.
3. It advances character-by-character through the click's text from that
   anchor (counting newlines as line breaks), yielding the exact source
   `(line, column)`.

Math and JS expressions need extra plumbing: `rehype-mathjax` replaces the
source `<code class="language-math">` with `<mjx-container>` (losing
attributes), and `{js}` expressions aren't elements at all in mdast. Two
small plugins handle this:

- `src/core/wrap-expressions.ts` wraps every `mdxTextExpression` /
  `mdxFlowExpression` in `<span class="mdpub-expr" data-start data-end>`
  so positions survive any downstream replacement.
- `src/core/math-transform.ts` does the same wrap around math nodes from
  `$...$` / `$$...$$`.

Result: clicks inside long paragraphs, inside math, after `{...}`
expressions, and inside `:::if[...]` directive bodies all resolve to the
right line and column.

## Author surface

Two equivalent styles. Both compile to the same Doc tree.

**Lean (preferred for prose).** Markdown headings, `$...$` math, directive
blocks for conditionals:

```mdx
import { When, SymbolIndex, Include } from "@mdpub/core";
import { norm, Real } from "./math-macros.js";

export const audience = { role: "admin", level: 3 };

# Title
## Introduction

We define $T$ acting on $\norm{v}$ in $\R$.

$$
\sigma = \sqrt{\frac{1}{n} \sum_{i=1}^{n} (x_i - \mu)^2}
$$

:::if[audience.role === "admin"]
**Admin-only paragraph.** Body is normal markdown — `$\sigma^2$`, **bold**,
[links](https://example), nested directives, everything.
:::

:::unless[audience.level > 5]
*Casual* note for non-experts.
:::

<When flag="full">Long-version-only content.</When>

<Include src="./sections/proof.mdx" />
<SymbolIndex />
```

- `# / ## / ###` headings map to LaTeX `\section / \subsection / …` and
  HTML `<h1>` etc. The old `<Section>` wrapper is still available but
  rarely needed.
- `$...$` and `$$...$$` are routed through `remark-math` into our `MathNode`
  type. Inline math becomes `\(...\)`; display math becomes
  `\begin{equation}...\end{equation}`. MathJax renders the HTML side.
- Math macros declared with `mathMacro()` (see below) are auto-detected
  when used inside `$...$` and emitted to both the LaTeX preamble
  (`\newcommand`) and MathJax (`tex.macros`).
- `:::if[expr]` / `:::unless[expr]` parse the bracketed text as a real JS
  expression (via acorn) — not a string `eval`. The expression has access
  to the file's imports/exports, just like a JSX attribute would.
  Inside is normal markdown.

**Verbose (when you need explicit programmatic control).**

```mdx
import { Section, formula as f } from "@mdpub/core";
import { norm } from "./math-macros.js";

<Section title="Introduction" level={2}>
  We define {f("T")} acting on {f(norm.call("v"))} with explicit symbol labels:
  {f("\\sigma", { symbols: { "\\sigma": "stddev" } })}.
</Section>
```

Use the verbose form when you need to attach metadata (e.g. symbol labels)
or programmatically build the formula source.

**Math macros — single source, both targets.** Declare each macro once:

```js
import { mathMacro } from "@mdpub/core";

export const norm = mathMacro({
  name: "norm",
  arity: 1,
  latex: String.raw`\lVert#1\rVert`,
});
```

Then use either `{f(norm.call("v"))}` (JS call) or `$\norm{v}$` (markdown
math). Both register the macro for LaTeX `\newcommand` and MathJax
`tex.macros` automatically.

## Configuration

`mdpub.config.ts` (or `.js`/`.mjs`) next to your entry MDX. See
`src/config/schema.ts` for the full type.

```ts
import type { MdpubConfig } from "@mdpub/core";

const config: Partial<MdpubConfig> = {
  latex: {
    documentClass: "scrartcl",
    classOptions: ["a4paper", "11pt"],
    packages: [["amsmath"], ["amssymb"], ["hyperref", "hidelinks"]],
    preamble: String.raw`\setlength{\parskip}{0.5em}`,
    indent: "  ",
    lineWidth: 100,
  },
  html: { mathjax: { input: "tex", output: "chtml" }, css: [], title: "Doc", lang: "en" },
  preview: { port: 5173, editor: "emacs" },
};

export default config;
```

## Architecture

```
.mdx  ──remark-parse──▶  mdast
                          │
                          ├─ remark-math               $...$ → inlineMath nodes
                          ├─ remark-directive          :::if[expr]… → containerDirective
                          ├─ remark-conditionals       containerDirective → mdxJsxFlowElement<If cond={…}>
                          │                            (cond parsed by acorn into estree)
                          └─ remark-wrap-expressions   {expr} → <mdpub-expr data-start data-end>
                          ▼
                         hast
                          │
                          └─ rehype-positions          add data-start/data-end to every element
                          ▼
                       JSX calls   (recma-mdx)
                          ▼
                evaluate() + custom jsx-runtime  →  DocNode tree
                          │
                          ├─ resolveIncludes
                          ├─ wrapMathNodes       <code class="language-math"> → MathNode
                          └─ collectMath        scan latex for symbols + known macros
                          ▼
                      DocNode tree
                       /        \
              HTML renderer    LaTeX renderer
                  │                 │
        ┌──────── ▼ ─────────┐      ▼
        │ Doc → hast         │   .tex string  ──latexmk──▶  .pdf
        │ rehype-mathjax     │
        │ rehype-stringify   │
        └──────── ▼ ─────────┘
              HTML string
```

Key files:

- `src/core/jsx-runtime.ts` — custom JSX factory; every JSX call returns
  a `DocNode` (not a React element).
- `src/core/doc.ts` — `DocNode` discriminated union.
- `src/core/context.ts` — `AsyncLocalStorage`-backed render context
  (flags, macros, symbols, required packages).
- `src/core/components.ts` — built-in components: `Section`, `When`,
  `Unless`, `If`, `Raw`, `Include`, `SymbolIndex`.
- `src/core/formula.ts` — `formula(src, opts)`; regex-based symbol
  extraction.
- `src/core/macros/registry.ts` — `mathMacro()`, module-level registry
  (`macroByName`), and per-context registration.
- `src/core/wrap-expressions.ts` — remark plugin: wrap each `{expr}` in
  a positioned `<mdpub-expr>` JSX element so positions survive downstream.
- `src/core/rehype-positions.ts` — rehype plugin: add `data-start` /
  `data-end` attributes to every element in the hast tree.
- `src/core/remark-conditionals.ts` — remark plugin: rewrite
  `:::if[expr]` / `:::unless[expr]` directives into
  `<If cond={…}>` with the condition acorn-parsed into a real JS
  expression (mdxJsxAttributeValueExpression).
- `src/core/math-transform.ts` — post-processing: turn
  `<code class="language-math">` into `MathNode`; walk math nodes for
  symbol extraction + auto-registration of used macros.
- `src/pipeline.ts` — wraps `@mdx-js/mdx` `evaluate()` with our runtime,
  injects all the plugins, applies post-processing, dispatches to a
  renderer. Provides `If` via MDX's `components` map so users don't have
  to import it.
- `src/render/html/` — DocNode → hast → rehype-mathjax → HTML string.
  Math and expressions get wrapped in `<span class="mdpub-expr">` so
  attributes survive MathJax's element replacement.
- `src/render/latex/` — DocNode → .tex string. Configurable preamble,
  context-aware escaping, soft wrap that respects `\(...\)` and
  environments.
- `src/render/pdf.ts` — `latexmk` / `pdflatex` subprocess wrapper.
- `src/preview/server.ts` — HTTP + WebSocket preview server with the
  Ctrl+Shift+click overlay.
- `src/preview/jump.ts` — `EditorAdapter` interface;
  `EmacsclientAdapter` (default) and `VSCodeAdapter`.

## Tests

```bash
npm run build && node --test dist/test/*.test.js
```

## Limitations / known sharp edges

- Symbol extraction from latex is heuristic (regex). Pass `symbols:` to
  `formula()` to override per-formula.
- The `mdpub.config.ts` resolver walks up from the entry file's directory
  looking for the config; if you keep config elsewhere, point at it
  explicitly.
- PDF preview reloads the `.pdf` file but doesn't yet bridge SyncTeX —
  click-through from PDF to source is limited to the HTML preview.
- `@mdpub/core` self-resolves inside this repo via a `node_modules`
  symlink (`node_modules/@mdpub/core -> ..`). `npm install` deletes this
  symlink, so recreate it after installs:
  `mkdir -p node_modules/@mdpub && ln -s ../.. node_modules/@mdpub/core`.
  Downstream users would just `npm install @mdpub/core` from a registry.
- `:::if[…]` evaluates the bracket text as a JS expression at the file's
  module scope (the file's `import`s and top-level `export const …` are
  in scope). TS *types* in the bracket aren't parsed (acorn is JS-only);
  if you write TS-only syntax there it'll throw a parse error at build
  time.
