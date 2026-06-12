# mdpub (Quarto)

Programmable, multi-output document toolkit built on **Quarto** (Pandoc + Lua
filters + Quarto's preview server).

A single `.qmd` source renders to:

- **HTML** (with MathJax)
- **LaTeX** (`.tex`) — Pandoc emits it; with `keep-tex: true` it stays on disk
- **PDF** via `pdflatex` over Pandoc's generated `.tex`

Quarto already ships preview / file watching / shortcodes / conditional content /
multi-format. What this implementation adds:

- a **shared math-macros file** (`math-macros.yaml`) emitted to **both**
  `\newcommand` (LaTeX) **and** `tex.macros` (MathJax), so one macro definition
  drives both targets
- the rendered MathJax output of every macro is tagged with a CSS class
  (`mdpub-macro-NAME`), so the preview's **plain click → popup** shows the macro
  source verbatim
- a **`{{< symbol-index >}}`** shortcode that resolves to a Pandoc Table listing
  every backslash-symbol used in the doc, classified as `macro` or `symbol`
- a **`{{< m NAME >}}`** text-macro shortcode (substitutes from `text-macros.yaml`)
- a **`sourcepos.lua`** filter that tags every top-level anchorable block with
  `id="mdpub-line-INDEX"`, plus a **`lines-codegen.mjs`** pre-render script that
  scans the source (expanding `{{< include >}}` itself) to build a sidecar
  `_mdpub-lines.json` mapping `INDEX → {file, line}`. The overlay's
  **Ctrl+Shift+click → emacsclient** reads that map (inlined as
  `window.mdpubLineMap`) and posts the right file:line to the OpenServer.
  (Pandoc has a `+sourcepos` reader extension but it only works on
  `commonmark_x`, which breaks Quarto shortcodes — see "Limitations".)
- a **preview proxy** (`node src/cli.mjs preview`) that sits in front of
  `quarto preview`, injecting the overlay JS into every HTML response, and
  runs an **OpenServer** sidecar (`POST /open` → emacsclient) on a second port

## Install / build

Prereqs: **Quarto ≥ 1.5**, **Node ≥ 18**, a TeX installation (`pdflatex`).

```bash
cd quarto
npm install                                    # one-time
node src/cli.mjs build --dir examples/paper    # HTML by default
node src/cli.mjs build --dir examples/paper --to pdf
node src/cli.mjs build --dir examples/paper --to both
```

`build` is a thin wrapper around `quarto render`. You can use `quarto render`
directly too — the `pre-render:` hook in `_quarto.yml` regenerates
`macros.tex` and `macros.mathjax.html` from `math-macros.yaml` either way.

## Preview (Ctrl+Shift+click + macro-click popup)

```bash
cd quarto/examples/paper
node ../../src/cli.mjs preview --dir . --port 5173 --open-port 5174
```

The first port (5173) is the user-facing preview proxy; the second (5174)
runs the editor-RPC sidecar.

Open `http://127.0.0.1:5173/` in a browser:

- **Plain click on a rendered macro** (e.g. ‖v‖ from `$\norm{v}$`) → popup with
  `\norm`, `\lVert#1\rVert`, `macro \norm`
- **Hover** on a macro → dotted orange outline + help cursor
- **Esc** or click outside → close popup
- **Ctrl+Shift+click anywhere** → opens that source line in Emacs
  (`emacsclient --no-wait +LINE:1 <file>`). Trigger is *not* Alt+click — Alt is
  intercepted by Linux WMs before the browser sees it.
- The status badge in the bottom-right reports what's happening.
- File changes trigger Quarto's own reload over its WebSocket — works as-is
  through the proxy.

### Self-test

Visit `http://127.0.0.1:5173/#mdpub-test`. After ~3.5 s the tab title updates
to something like `mdpub-test: display=block htmlLen=133`. If you instead
see `display=none` or `no macro element`, see the laika/ README for a
diagnostic checklist (same overlay code).

## Why this is so much smaller than laika/ or mdx-unified/

Quarto/Pandoc gives us almost everything for free:

- **`$…$` / `$$…$$` math parsing** — built into Pandoc Markdown
- **`@:include`-style includes** — built into Quarto (`{{< include _file.qmd >}}`)
- **Conditional content** — built in (`::: {.content-visible when-meta="flags.X"}`)
- **HTML rendering** — Pandoc + Quarto theme
- **LaTeX rendering** — Pandoc emits `.tex` directly
- **MathJax integration** — Quarto injects `<script src="…mathjax…">` for us
- **Live preview + file watcher + WS reload** — `quarto preview`
- **Multi-format** — `quarto render --to {html,pdf,...}`

So the codebase here is just the **glue**:
- one Node script for the macro codegen (~60 LoC)
- one Node CLI + reverse-proxy + sidecar (~160 LoC, all in `src/`)
- four Lua filters/shortcodes in `_extensions/mdpub/` (~100 LoC total)
- two YAML config files in the example

Total custom code: ~400 LoC. Compare to the laika/ implementation (~1400 LoC)
and the mdx-unified/ one (~2000 LoC).

## File layout

```
quarto/
  package.json
  src/
    cli.mjs                 — `mdpub build` / `mdpub preview` CLI
    macros-codegen.mjs      — math-macros.yaml → macros.tex + macros.mathjax.html
                              (also inlines window.mdpubLineMap into the script)
    lines-codegen.mjs       — scan source + expand {{< include >}} →
                              _mdpub-lines.json (block-index → {file, line})
    open-server.mjs         — POST /open → emacsclient (sidecar)
    overlay.mjs             — JS overlay injected into every preview page
  _extensions/mdpub/
    _extension.yml          — registers shortcodes + filters
    formula.lua             — inline `{{< formula `\norm{v}` >}}` → Math node
    symbol-index.lua        — placeholder div for the symbol-index table
    text-macros.lua         — `{{< m disclaimer >}}` substitution
    sourcepos.lua           — copies +sourcepos `data-pos` to `id="mdpub-line-…"`
    resolve-symbol-index.lua
                            — walks Math nodes, collects symbols; rewrites
                              `::: {.formula} … :::` divs to DisplayMath; replaces
                              the symbol-index placeholder with a real Pandoc Table
                              (runs at `at: post-quarto` so it sees shortcode output)
  examples/paper/
    _quarto.yml             — pre-render hooks (lines + macros codegen) + format defaults
    math-macros.yaml        — macros shared between LaTeX + MathJax
    text-macros.yaml        — text shortcuts
    _mdpub-lines.json       — generated each build; INDEX → {file, line}
    index.qmd
    sections/_proof.qmd     — included from index.qmd
    _extensions → ../../_extensions   (symlink so Quarto finds the extension)
```

## Architecture

```
.qmd ──Quarto──▶ Pandoc Markdown
                  ├─ shortcodes (run first):
                  │    {{< formula `\X` >}}     → Math InlineMath
                  │    {{< symbol-index >}}     → Div [.mdpub-symbol-index-placeholder]
                  │    {{< m NAME >}}           → parsed-markdown inline content
                  │    {{< include FILE.qmd >}} → Quarto built-in
                  │
                  ├─ user filters (run before Quarto's, pre-shortcode):
                  │    sourcepos.lua            — Block.id = "mdpub-line-NNN"
                  │
                  ├─ Quarto's internal filters + crossref + conditionals
                  │
                  └─ user filters at:post-quarto (run after shortcodes):
                       resolve-symbol-index.lua — walk Math for symbols
                                                  rewrite `::: .formula` divs
                                                  expand symbol-index placeholder
                  ▼
                 AST
                /     \
              HTML     LaTeX
                │        │
        + macros.mathjax.html  + macros.tex
        + Quarto's MathJax     + Pandoc preamble template
        + overlay.mjs (injected by proxy, preview only)
                │        │
                ▼        ▼
              HTML file  .tex → pdflatex → .pdf
```

The preview command additionally runs:

- a JDK-style HTTP proxy on `--port` that forwards to `quarto preview` and
  rewrites HTML responses to inject `<script>${OVERLAY}</script>` before
  `</body>` (sends `Accept-Encoding: identity` upstream to avoid the
  gzip-rewrite mismatch)
- an **OpenServer** on `--open-port` for `POST /open` with CORS, that
  shells out to `emacsclient --no-wait +LINE:COL FILE`

## Author surface

```markdown
---
title: "Title"
flags: { full: true }
---

## Inline math
$\norm{v}$, $\R$, $\E{X^2}$ — `\norm` etc. defined in math-macros.yaml.

## Display math
$$
\sigma = \sqrt{\tfrac{1}{n}\sum (x_i-\mu)^2}
$$

## Labelled equations
::: {.formula label="eq:foo"}
\norm{x+y}^2 = \norm{x}^2 + 2\langle x,y\rangle + \norm{y}^2
:::

## Conditionals
::: {.content-visible when-meta="flags.full"}
Visible only when `--metadata flags.full=true`.
:::

::: {.content-hidden when-meta="flags.draft"}
Hidden when `--metadata flags.draft=true`.
:::

## Includes
{{< include sections/_proof.qmd >}}

## Text macros
{{< m disclaimer >}}

## Symbol index
{{< symbol-index >}}
```

## math-macros.yaml

```yaml
macros:
  - { name: "norm", arity: 1, latex: "\\lVert#1\\rVert" }
  - { name: "R",    arity: 0, latex: "\\mathbb{R}" }
  - { name: "E",    arity: 1, latex: "\\mathbb{E}\\!\\left[#1\\right]" }
```

The `pre-render:` hook in `_quarto.yml` runs `node src/macros-codegen.mjs .`
on every build, producing:

- **`macros.tex`** with `\newcommand{\norm}[1]{\lVert#1\rVert}` etc.
- **`macros.mathjax.html`** with a `<script>` block that sets
  `window.MathJax = { tex: { macros: { norm: ["\\class{mdpub-macro-norm}{\\lVert#1\\rVert}", 1], … } } }`
  plus the `window.mdpubMacros` lookup that the overlay's popup reads.

The `\class{mdpub-macro-NAME}{…}` wrapping is what makes the rendered MathJax
output carry the macro name as a CSS class — without it, the popup would have
no way to know which macro a given character came from.

## Limitations / known sharp edges

- **Two ports for preview** (proxy + sidecar). Default 5173 / 5174.
- **`html-math-method` must stay at the default `mathjax`** — `plain`
  short-circuits Pandoc's math parsing and the rest of the pipeline falls apart.
- **`sourcepos` requires `+sourcepos` in the Pandoc reader extension** —
  Quarto enables this for `.qmd` automatically. For some formats (e.g.
  `--from gfm`) you have to opt in.
- **MathJax loads asynchronously** via `<script defer>`. The macro-click popup
  works only after MathJax has rendered. On slow CDN connections the first
  click after page load may miss the popup; reload or wait a beat.
- **Symbol-index entries** display as `\texttt{\name}` rather than rendering
  the macro, because a 0-arg invocation of an n-arg macro errors in LaTeX
  (e.g. `\(\norm\)` without an argument).
- **The `formula` block syntax `::: {.formula label=eq:x} … :::`** needs the
  latex source to look like plain text to Pandoc — if you reference
  user-defined commands inside that block, make sure Pandoc's `raw_tex`
  extension is enabled (it is by default for `.qmd`).
- **The preview proxy strips `Content-Encoding`** by forcing
  `Accept-Encoding: identity` upstream, since rewriting compressed HTML in
  place would require decoding it first. This is fine for localhost; the proxy
  is never meant to be deployed.
