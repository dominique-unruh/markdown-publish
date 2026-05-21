# Plan: MDX + unified + custom LaTeX renderer

**Verdict on fit:** Strong. Best balance of "program your document in a real language" with mature multi-output tooling.

## Tech stack

- **Language:** TypeScript (strict, ESM, Node ≥ 20)
- **Authoring format:** `.mdx` (Markdown + JSX-like syntax with imports/expressions)
- **MDX compiler:** `@mdx-js/mdx` configured with a *custom JSX runtime* (no React)
- **AST:** mdast (input) → custom `Doc` tree (output of MDX evaluation) → hast (for HTML) / custom LaTeX-tree (for LaTeX)
- **HTML pipeline:** `remark` + `remark-rehype` + `rehype-mathjax` (chtml or svg)
- **LaTeX pipeline:** custom serializer over our `Doc` tree → `.tex` string → `pdflatex` subprocess
- **Live preview:** Vite dev server with MDX plugin and an in-process WebSocket for source-position updates
- **CLI:** custom (`mdpub build|preview|export`) using `commander` or `cac`

## Why a custom JSX runtime (not React)

MDX compiles `# Title` and `<Section>` into JSX calls. If we set `jsxImportSource` to our own package, every JSX call goes through *our* `jsx(tag, props, children)` factory, which builds a `Doc` node (not a React element). The same evaluated module then renders to HTML and to LaTeX by walking the `Doc` tree with two different visitors. This avoids React entirely and avoids "render twice" semantics.

## Project layout

```
mdx-unified/
  package.json
  tsconfig.json
  vite.config.ts
  src/
    core/
      doc.ts                # Doc node type + jsx factory
      builtin.ts            # built-in elements: Section, Paragraph, Emph, ...
      formula.ts            # formula() — emits MathNode
      macros/
        registry.ts         # MathMacro registry (LaTeX \newcommand + MathJax cfg)
        text.ts             # defineTextMacro() — reusable text blocks
      conditional.ts        # <When flag="full">...</When>, when() helper
      include.ts            # include resolution (uses MDX's own import + a build helper)
      symbol-index.ts       # collects symbols from formulas
      source-pos.ts         # carries MDX __source__ down to render
    render/
      html/
        index.ts            # Doc → hast → HTML string (rehype-mathjax)
        elements.ts         # mapping per Doc node type
      latex/
        index.ts            # Doc → LaTeX string
        elements.ts         # mapping per Doc node type
        preamble.ts         # document class, packages, macros assembly
        escape.ts           # text → safe LaTeX
      pdf.ts                # pdflatex subprocess (latexmk preferred)
    preview/
      server.ts             # Vite middleware server, watch, HMR for HTML preview
      jump.ts               # editor-open endpoint: IntelliJ adapter (default) + extensible
      overlay.ts            # injected client JS: alt-click → open in editor
    config/
      schema.ts             # mdpub.config.ts type
      load.ts               # cosmiconfig-style loader
    cli.ts
  examples/
    paper/
      mdpub.config.ts
      math-macros.ts
      main.mdx
      sections/
        intro.mdx
        method.mdx
      figures/...
  test/
    snapshots/
      ...
```

## Authoring example (target shape)

```mdx
import { Section, When, formula as f, defineMacro } from "@mdpub/core";
import { mac } from "../math-macros";

defineMacro(mac.norm);  // \newcommand{\norm}[1]{\lVert#1\rVert}, plus MathJax entry

<Section title="Introduction">
  We define the operator {f("T")} acting on {f(mac.norm("v"))}.

  <When flag="full">
    The full version contains the proof below.
    {include("./proofs/long.mdx")}
  </When>
</Section>
```

## Core abstractions

### `Doc` node

```ts
export type DocNode =
  | { type: "text"; value: string; pos?: SourcePos }
  | { type: "element"; tag: string; props: Record<string, unknown>; children: DocNode[]; pos?: SourcePos }
  | { type: "math"; latex: string; display: boolean; symbols: string[]; pos?: SourcePos }
  | { type: "include"; ref: string; resolved?: DocNode[]; pos?: SourcePos }
  | { type: "raw"; target: "latex" | "html"; value: string; pos?: SourcePos };

export type SourcePos = { file: string; line: number; column: number };
```

`pos` comes from MDX's `_jsxDEV(..., source)` arg (enabled with `development: true` in `@mdx-js/mdx`).

### Renderer interface

```ts
export interface Renderer<Ctx> {
  begin(): Ctx;
  visit(node: DocNode, ctx: Ctx): void;
  finish(ctx: Ctx): string;
}
```

### Math macro registry

A `MathMacro` is declared once and yields:
- a LaTeX `\newcommand` (added to preamble)
- a MathJax `tex.macros` entry (injected into HTML page config)
- optionally a JS-side helper to inline-call from `formula()`

```ts
export const norm = mathMacro({
  name: "norm",
  arity: 1,
  latex: String.raw`\lVert#1\rVert`,
});
// usage in text: f(norm("v"))  -> "\norm{v}"
```

The registry is collected during evaluation (a per-render context). Renderers consult it when assembling output.

## Per-requirement design

### Pretty, configurable LaTeX output

`mdpub.config.ts` shape:

```ts
export default {
  latex: {
    documentClass: "scrartcl",
    classOptions: ["a4paper", "11pt"],
    packages: [["amsmath"], ["amssymb"], ["hyperref", "hidelinks"]],
    preamble: String.raw`\setlength{\parskip}{0.5em}`,
    indent: "  ",
    lineWidth: 100,         // soft wrap
  },
  html: {
    mathjax: { input: "tex", output: "chtml" },
    css: ["./style.css"],
  },
  preview: { port: 5173, editor: "idea" },
} satisfies MdpubConfig;
```

LaTeX renderer responsibilities:
- Pretty-print: real newlines around blocks, soft-wrap paragraphs at `lineWidth`, normalised whitespace, no stray escapes
- Escape rules per context (text vs math vs URL)
- Packages auto-added by elements (e.g. `\includegraphics` → `graphicx`); dedup
- Preamble layout: docclass → user packages → math macros → user preamble
- Roundtrip diff: small snapshot test suite ensures stability of generated `.tex`

### PDF

`latexmk -pdf -interaction=nonstopmode` over the generated `.tex` in a temp dir.
Re-run on errors: parse `.log` for `! Undefined control sequence` → surface in CLI / preview overlay.

### HTML

`Doc` → hast nodes; pass math nodes through `rehype-mathjax`. Inject MathJax config block with the same macros as LaTeX.

### `formula(...)`

```ts
formula(src: string, opts?: { display?: boolean, label?: string }): DocNode
```

Parses LaTeX math with `unified-latex-util-parse` *only* to extract used symbols for the index — the body is otherwise passed through verbatim to LaTeX (preserving exact source) and to MathJax (which is a TeX renderer). No round-trip rewrite, so we don't fight LaTeX semantics.

### Conditionals

`<When flag="full">...</When>` and `<Unless flag="...">`. Flags are passed at build time:

```bash
mdpub build --flag full --flag draft
```

Internally: the `When` component checks `ctx.flags` at *render* time, not at evaluation time, so the same compiled `Doc` tree can be rendered with different flag sets without recompiling MDX.

### Multi-file include

Two mechanisms:
1. Native MDX `import Chapter from "./chapter1.mdx"` then `<Chapter />` — fully static, source positions preserved.
2. `include("./chapter1.mdx")` runtime helper for dynamic cases (e.g. inside a loop). Resolved by a build-time pre-pass that scans `Doc` for `{type: "include"}` and inlines.

### Text macros

Just functions:

```ts
export const disclaimer = () => (
  <Paragraph><Emph>Draft.</Emph> Do not circulate.</Paragraph>
);
```

For parameterised reusable blocks: same — functions returning JSX.

### Symbol index

Per-render context collects every symbol seen by `formula()` and emits:
- LaTeX: an appendix table generated as `\begin{longtable}{...}` (configurable)
- HTML: a `<section id="symbols">` with sortable table

Symbol metadata can be attached:

```ts
formula("\\sigma", { symbols: { "\\sigma": "standard deviation" } });
```

### Live preview

`mdpub preview`:
1. Vite serves a single HTML page rendered from the current `Doc`.
2. `chokidar` watches `.mdx`, `.ts`, config.
3. On change: re-evaluate MDX, diff `Doc` tree, push the new HTML over Vite's HMR channel.
4. Reload time target: <200 ms for typical edit.

A separate `mdpub preview --pdf` mode rebuilds `pdflatex` on save and reloads a PDF iframe; slower (1–5 s).

### Jump-to-source

- Renderer wraps every leaf with `<span data-pos="file:line:col">` in dev mode.
- Injected client script: `Alt+Click` → `POST /__mdpub/open` with the position.
- Server-side `EditorAdapter` interface:
  ```ts
  interface EditorAdapter {
    name: string;
    open(pos: SourcePos): Promise<void>;
  }
  ```
- `IntelliJAdapter` (default): GET `http://localhost:63342/api/file/<abs-path>?line=<n>&column=<c>` (IntelliJ's built-in HTTP server; enabled by default since 2017). Falls back to `idea://open?file=...&line=...` URL handler.
- Future adapters: `VSCodeAdapter` (`vscode://file/...`), `NeovimAdapter` (Neovim remote socket), `EmacsAdapter` (`emacsclient`).
- Editor selected via `preview.editor` in config.

For PDF preview, generate a `synctex.gz`-free fallback: a small JSON sidecar mapping PDF page+position → source pos, written by the LaTeX renderer alongside the `.tex`. Actual synctex is awkward without `\input`-level coordination; the JSON map is good enough for paragraph-granularity jumps.

## Implementation phases

1. **Skeleton (1–2 days)** — package, tsconfig, Vite, MDX with custom JSX runtime, "hello world" renders as HTML and LaTeX.
2. **Core elements (2–3 days)** — Section, Paragraph, Emph, Strong, List, Link, Code, CodeBlock, Image. HTML+LaTeX renderers, escape rules, snapshot tests.
3. **Math & macros (2 days)** — `formula()`, math macro registry, preamble assembly, MathJax config injection.
4. **Conditionals + flags (½ day).**
5. **Include & multi-file (1 day).**
6. **Symbol index (1 day).**
7. **PDF pipeline (1 day)** — latexmk wrapper, error parsing.
8. **Live preview (2–3 days)** — Vite integration, HMR for `Doc`, file watcher, source-pos overlay.
9. **Jump-to-source: IntelliJ adapter (½ day)** — endpoint, client overlay, config flag.
10. **Example doc (1 day)** — populate `examples/paper/`, exercising every feature.
11. **Docs + CI (1 day).**

## Open questions / risks

- **MDX custom JSX runtime**: `@mdx-js/mdx` supports `jsxImportSource`; minor friction with TypeScript types for our `jsx` factory. Mitigation: ship `.d.ts` shim package.
- **Pretty LaTeX wrapping**: paragraph-level word wrap that respects inline math and protected groups needs care. Mitigation: a simple line-breaker that treats `$…$` and `\macro{…}` as unbreakable atoms.
- **Source positions through MDX expressions**: MDX preserves positions for elements but `{expr}` expansions may lose them. Acceptable trade-off; jump-to-source for plain text is the priority.
- **Symbol detection in math**: `unified-latex-util-parse` is heuristic. Acceptable: symbol extraction is best-effort with manual override via `symbols:` option.
