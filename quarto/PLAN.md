# Plan: Quarto (Pandoc + Quarto extensions)

**Verdict on fit:** Strong on batteries — Quarto already has live preview, conditional content, includes, multi-format. Weakest point is "program your document in a host language" (extensions are Lua filters + Jinja-like shortcodes). Best choice if you accept Quarto's conventions and want the most pre-built features.

## Tech stack

- **Tool:** Quarto ≥ 1.5 (depends on Pandoc internally)
- **Document format:** `.qmd` (Quarto Markdown — Pandoc Markdown + Quarto shortcodes + computational code blocks)
- **Extension language:** Lua filters + Quarto shortcodes (Lua-implemented) + optional Jupyter/Knitr engines (we won't need them)
- **Live preview:** `quarto preview` (built-in)
- **HTML math:** MathJax (configurable in `_quarto.yml`)
- **LaTeX math:** native
- **PDF:** Quarto's PDF pipeline; force `pdflatex` (via `pdf-engine: pdflatex`)
- **Build orchestration:** Node CLI wrapper for our own niceties (config validation, jump-to-source server, IntelliJ adapter), Quarto invoked as subprocess for the actual build

## Project layout

```
quarto/
  _quarto.yml                # project-level config
  package.json               # node wrapper (CLI, preview augmentation)
  src/                       # node wrapper code
    cli.ts
    preview-augment.ts       # sits in front of `quarto preview` to add jump-to-source
    jump.ts
    macros-codegen.ts        # math-macros.yaml -> two files: macros.tex + macros.mathjax.js
  _extensions/
    mdpub/                   # our Quarto extension bundle
      _extension.yml
      formula.lua            # shortcode `{{< formula `…` >}}`
      symbol-index.lua       # collects + emits index
      text-macros.lua        # {{< m disclaimer >}}
      sourcepos.lua          # adds data-pos to HTML
  templates/
    custom.tex               # template-partials override (optional)
  math-macros.yaml
  text-macros.yaml
  examples/
    paper/
      _quarto.yml
      index.qmd
      sections/
        intro.qmd
        method.qmd
```

## How requirements map to Quarto

### Pretty, configurable LaTeX

`_quarto.yml`:

```yaml
project:
  type: default
format:
  pdf:
    documentclass: scrartcl
    classoption: [a4paper, 11pt]
    pdf-engine: pdflatex
    keep-tex: true                   # so we have the .tex artifact
    include-in-header:
      - macros.tex                   # generated from math-macros.yaml
    template-partials:
      - templates/before-body.tex    # if we need custom preamble
  html:
    mathjax: true
    include-in-header:
      - macros.mathjax.html          # generated from math-macros.yaml
```

Quarto's LaTeX output is Pandoc's — already idiomatic.

### PDF via generated LaTeX

`quarto render … --to pdf` runs Pandoc to `.tex`, then `pdflatex` (or `xelatex` / `lualatex`; we force `pdflatex`). `keep-tex: true` keeps the `.tex` for inspection or for our own `latexmk` re-run if Quarto's invocation is insufficient (e.g. for bib + glossary).

### HTML

`quarto render … --to html`. Quarto handles MathJax inclusion and our macros via `include-in-header`.

### `formula` shortcode

Quarto shortcodes are the natural fit:

```
The norm is {{< formula `\norm{v}` >}}.

::: {.formula label=eq:main display=true}
\int_0^1 f(x)\,dx
:::
```

Implemented in `_extensions/mdpub/formula.lua`:
- Inline shortcode produces an inline Math node
- Block form (`.formula` Div) produces a labelled display equation
- Registers symbols with `symbol-index.lua` via shared meta

### Math macros — shared LaTeX + MathJax

Single YAML, two generated files. A pre-render hook (`pre-render` script in `_quarto.yml`) runs `node src/macros-codegen.ts`, producing:
- `macros.tex` with `\newcommand{…}` lines
- `macros.mathjax.html` with `<script>window.MathJax = { tex: { macros: { … } } };</script>`

Both are picked up via `include-in-header`. The MathJax block must appear *before* MathJax loads — Quarto's default inserts MathJax late, so we add it via `include-in-header` which lands in `<head>` ahead.

### Conditionals

Quarto has built-in **conditional content**:

```markdown
::: {.content-visible when-meta="flags.full"}
Full version only.
:::

::: {.content-hidden when-meta="flags.draft"}
This is hidden in drafts.
:::
```

Flags set via `--metadata-file flags.yaml` or `--metadata flag=full` on the CLI.

For format-specific conditionals Quarto already provides `when-format="latex"` / `when-format="html"`.

### Multi-file include

Quarto has `{{< include _intro.qmd >}}` shortcode. Files prefixed with `_` are not built standalone, only included. Includes compose with conditionals naturally.

### Text macros

Quarto doesn't have a first-class text-macro mechanism, so we add one via `text-macros.lua`:

```
{{< m disclaimer >}}
```

The Lua filter loads `text-macros.yaml` from project root and substitutes (Markdown content, parsed via `pandoc.read`).

### Symbol index

`symbol-index.lua` accumulates symbols seen by `formula.lua`. A placeholder shortcode `{{< symbol-index >}}` in the source becomes a table in HTML / `longtable` in LaTeX.

### Live preview

`quarto preview` already provides:
- HTML preview with auto-reload
- Multi-format support — switch via Quarto's project sidebar
- Watches source files
- Updates on save in ~0.5–1 s for HTML

Our `node src/preview-augment.ts` wraps `quarto preview`:
- Starts `quarto preview --no-browser`
- Starts our own small HTTP server on a different port that **proxies** Quarto and **injects** the jump-to-source overlay script
- Watches the same files to know when to push overlay updates

### Jump-to-source

Quarto/Pandoc supports `+sourcepos`. Enable in `_quarto.yml`:

```yaml
filters:
  - mdpub/sourcepos.lua
```

Our `sourcepos.lua`:
- copies block-level `data-pos` down to inline children
- normalises format

Client overlay (injected by `preview-augment.ts`):
- `Alt+Click` → POST to our endpoint with `{file, line, column}`
- Server's `EditorAdapter` interface, default `IntelliJAdapter`:
  - `GET http://localhost:63342/api/file/<abs>?line=<n>&column=<c>`
- Extensible for VSCode, Neovim, Emacs

For PDF: Quarto with `keep-tex: true` lets us run `latexmk -synctex=1` ourselves. We post-process synctex to bridge into our editor adapter (IntelliJ doesn't read synctex; our server does and calls the adapter).

## Authoring example (target shape)

`index.qmd`:

```markdown
---
title: My Paper
flags:
  full: true
---

# Introduction

We define the operator {{< formula `T` >}} acting on {{< formula `\norm{v}` >}}.

::: {.content-visible when-meta="flags.full"}
The full version contains the proof.

{{< include sections/proof.qmd >}}
:::

# Notation

{{< symbol-index >}}
```

## Implementation phases

1. **Project skeleton (½ day)** — `_quarto.yml`, format defaults, build hello-world.
2. **Math macros codegen (½ day)** — yaml → tex + mathjax html, hook into `pre-render`.
3. **`formula` shortcode + symbols (1 day).**
4. **Symbol index shortcode (½ day).**
5. **Text macros filter (½ day).**
6. **`sourcepos.lua` (½ day).**
7. **Preview augmentation: proxy + overlay (1–2 days).**
8. **IntelliJ adapter (½ day).**
9. **Synctex bridge for PDF (1 day).**
10. **Example doc (½ day).**

Notably shorter than the others — Quarto subsumes much of the work.

## Open questions / risks

- **Vendoring Quarto**: Quarto must be installed separately (it's a CLI bundling Pandoc + chromium for previews). We document install but cannot npm-install it. Acceptable.
- **Stuck inside Quarto conventions**: customising output sometimes requires fighting Quarto defaults (e.g. its title page, TOC). Mitigation: `template-partials` and Lua filters give escape hatches.
- **"Program your text" is weak**: real logic lives in Lua filters, not in the document. If the user later wants `for (item of list) <Item …/>` style authoring, Quarto's not it.
- **Preview proxy fragility**: injecting overlay into Quarto's live preview means watching its WebSocket protocol. Mitigation: simple HTML rewrite middleware adds `<script src="/__mdpub/overlay.js">` to every served page; no need to touch Quarto's WS.
- **MathJax macros load order**: documented Quarto behaviour around `include-in-header` is "head-first"; verify with snapshot tests, otherwise inject via a `_quarto.yml` `header-includes:` block.
