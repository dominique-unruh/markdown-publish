# Plan: Pandoc + Lua filters

**Verdict on fit:** Strong for output quality (Pandoc's LaTeX and HTML writers are battle-tested), moderate for "programmable text" (extension is via Lua filters, not a host language). Best choice if pretty LaTeX is the top priority.

## Tech stack

- **Converter:** Pandoc ≥ 3.1 (Markdown → LaTeX, HTML, PDF, etc.)
- **Extension language:** Lua 5.4 (Pandoc's embedded filter API)
- **Build orchestration:** TypeScript on Node (CLI, watcher, dev server) — Pandoc is invoked as a subprocess
- **Input format:** Pandoc Markdown with `+sourcepos`, fenced divs, custom shortcodes
- **HTML math:** `--mathjax` with a custom config snippet
- **LaTeX math:** native (Pandoc emits raw LaTeX math)
- **PDF:** `pandoc --pdf-engine=pdflatex` (or `latexmk` via a wrapper)
- **Live preview:** Node-side `chokidar` + Express/Vite + WebSocket
- **CLI:** custom (`mdpub`) wrapping Pandoc

## Project layout

```
pandoc/
  package.json
  tsconfig.json
  src/
    cli.ts
    build.ts                 # orchestrates pandoc invocations
    preview/
      server.ts              # HTTP + WS
      watcher.ts
      jump.ts                # editor open endpoint
      overlay.html           # client overlay JS injected into preview
    config/
      schema.ts
      load.ts
  filters/
    formula.lua              # custom formula shortcode + symbol collection
    macros.lua               # math macros: emit \newcommand / MathJax config
    conditionals.lua         # flag-based content visibility
    include.lua              # custom includes beyond Pandoc's built-in
    text-macros.lua          # named reusable blocks expanded from a registry
    symbol-index.lua         # builds the symbol index appendix
    sourcepos-html.lua       # propagate sourcepos to HTML data attrs
  templates/
    default.latex            # custom LaTeX template (configurable)
    default.html             # custom HTML template
  examples/
    paper/
      mdpub.config.yaml
      math-macros.yaml
      main.md
      sections/
        intro.md
        method.md
```

## How requirements map to Pandoc

### Pretty, configurable LaTeX

Pandoc's LaTeX writer is already idiomatic. Configuration goes via:
- Document class: `-V documentclass=scrartcl -V classoption=a4paper,11pt`
- Packages: `--include-in-header packages.tex` or via template
- Custom template (`--template templates/default.latex`) gives full control
- For per-element tweaks: a Lua filter that rewrites specific AST nodes (e.g. wrap code listings with `\begin{minted}{...}`)

Output stability: Pandoc's writer is deterministic; snapshot tests guard against drift across Pandoc versions.

### PDF via generated LaTeX

`pandoc … -o out.tex` then `latexmk -pdf out.tex` in a temp dir. Wrapping `latexmk` rather than letting Pandoc invoke `pdflatex` directly gives us bib/index/glossary passes and better error surfacing.

### HTML

`pandoc … --mathjax -o out.html` with a template that injects our MathJax config (loader + macros).

### `formula(...)` shortcode

Pandoc Markdown supports inline math `$…$` natively, but we want a *named* function so we can:
- collect symbols for the index
- attach metadata (label, kind)
- emit different HTML for SVG vs CHTML modes

Approach: a custom **inline shortcode** in Markdown, e.g.

```
The norm {@formula `\norm{v}`} is bounded.

::: formula display label=eq:main
\int_0^1 f(x)\,dx
:::
```

Implemented as a Lua filter on `Span` / `Div` with a class `formula`. The filter:
- emits the math node directly (Pandoc handles it natively in both writers)
- adds package requirements to a per-doc accumulator (then injected into header via template variable)
- registers symbols with `symbol-index.lua`

### Math macros (shared LaTeX + MathJax)

Single source file `math-macros.yaml`:

```yaml
macros:
  - name: norm
    arity: 1
    latex: \lVert#1\rVert
  - name: R
    latex: \mathbb{R}
```

A Lua filter (`macros.lua`) reads it via `pandoc.mediabag` or via a metadata block. It emits:
- in LaTeX: a header block with `\newcommand{\norm}[1]{\lVert#1\rVert}` … etc.
- in HTML: a `<script>` block with MathJax config `tex: { macros: { norm: ["\\lVert#1\\rVert", 1] } }`

Both branches read the same YAML.

### Conditionals

Use Pandoc's native fenced divs with a class, gated by metadata:

```markdown
::: {.when flag="full"}
The full proof goes here.
:::
```

`conditionals.lua` runs over `Div` nodes: if `flag` attribute isn't in `meta.flags`, the div is removed. Flags set via `--metadata flag=full` on CLI.

Supports `.when`, `.unless`, and combined: `flag="full,!draft"`.

### Multi-file include

Pandoc's `--file-scope` plus a custom `include.lua` filter for inline includes:

```markdown
{@include sections/intro.md}
```

The filter resolves the path, parses the included file with `pandoc.read`, and splices its blocks in. Plays nicely with conditionals: includes are resolved *before* conditionals so flags can govern inclusion.

For multi-file builds with shared meta (math macros, flags), keep them in `mdpub.config.yaml` and merge into Pandoc invocation via `--metadata-file`.

### Text macros

Defined in YAML:

```yaml
text_macros:
  disclaimer: |
    *Draft.* Do not circulate.
```

`text-macros.lua` rewrites `{@m disclaimer}` to the corresponding text (parsed as Markdown so it preserves formatting).

### Symbol index

`formula.lua` adds each detected symbol to `meta.symbols`. A final pass (`symbol-index.lua`) inserts a generated section at a placeholder `{@symbol-index}` in the source — table in HTML, `longtable` in LaTeX.

Symbol detection: regex on common patterns `\\[A-Za-z]+`, with manual override:

```
{@formula `\sigma` symbols="sigma=standard deviation"}
```

### Live preview

Pandoc is fast (typically <500 ms for medium docs), so simple watch-and-rebuild works:

1. Express server serves `out.html` from a temp dir.
2. WS reload script injected into the HTML.
3. `chokidar` watches `*.md`, config, macros file.
4. On change: rebuild HTML, broadcast WS reload event.
5. For PDF: side-by-side rebuild on demand or on save (slower path).

Target reload time: <1 s for HTML.

### Jump-to-source

Pandoc supports `markdown+sourcepos`, which adds `data-pos="file@l:c-l:c"` to many block elements when emitting HTML. Use that for HTML preview.

- Custom Lua filter `sourcepos-html.lua` *normalises* the `data-pos` to our canonical form and adds it to inline elements too.
- Client overlay listens for `Alt+Click` on any element with `data-pos`; POSTs to `/__mdpub/open`.
- Server's `EditorAdapter`:
  - `IntelliJAdapter` (default): `GET http://localhost:63342/api/file/<abs>?line=<n>&column=<c>`
  - Other adapters pluggable via `preview.editor` in config

For PDF: synctex *does* work because we generate real LaTeX. After `pdflatex -synctex=1` we have a `.synctex.gz`. The PDF previewer (e.g. `zathura --synctex-forward`) can be wired up, or we ship a tiny synctex parser that maps PDF page+coord → source pos. IntelliJ doesn't read synctex natively, so we expose a server endpoint that resolves synctex queries and then calls the editor adapter.

## Authoring example (target shape)

`main.md`:

```markdown
---
title: My Paper
flags: [full]
documentclass: scrartcl
classoption: [a4paper, 11pt]
math_macros: math-macros.yaml
text_macros: text-macros.yaml
---

# Introduction

We define the operator {@formula `T`} acting on {@formula `\norm{v}`}.

::: {.when flag="full"}
The full version contains the proof.

{@include sections/proof.md}
:::

# Notation

{@symbol-index}
```

## Implementation phases

1. **Skeleton (½ day)** — package, CLI wrapper that runs Pandoc with our templates.
2. **Templates (1 day)** — `default.latex`, `default.html` with config variable points.
3. **Math macros filter (1 day).**
4. **`formula` shortcode + symbol collection (1 day).**
5. **Conditionals filter (½ day).**
6. **Include filter (½ day).**
7. **Text macros filter (½ day).**
8. **Symbol index filter (1 day).**
9. **Live preview (2 days)** — Express + WS + watcher + overlay client.
10. **Jump-to-source: IntelliJ adapter, both HTML preview and PDF/synctex path (1–2 days).**
11. **Example doc (1 day).**

## Open questions / risks

- **Lua-only extension language**: programming the document is constrained to filters; complex logic lives in YAML config or external preprocessing. Acceptable if user expects "configure with markup", less so if they expect "real code in the doc".
- **MDX-style imports not native**: includes happen at filter time, so static analysis (e.g. "find all formulas in chapter 3") needs to operate on the post-include AST.
- **Sourcepos for inline math**: Pandoc's `+sourcepos` is patchy on inline elements; mitigation is our `sourcepos-html.lua` filter walking parent positions.
- **Filter performance**: Lua filters add ~20-50 ms each on small docs; with 5–7 filters, rebuild time stays under 1 s. Larger docs may need profiling.
- **Pandoc version drift**: pin Pandoc version in CI; surface a clear "incompatible Pandoc" error in CLI.
