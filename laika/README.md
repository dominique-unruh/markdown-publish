# mdpub (Laika)

Programmable, multi-output document toolkit built on **Laika** (Scala 3).

A single `.md` source renders to:

- **HTML** (with MathJax)
- **LaTeX** (`.tex`) via a custom Laika `RenderFormat`
- **PDF** via `latexmk` over the generated `.tex`

Author documents as Markdown with:
- `$ ... $` / `$$ ... $$` math (custom span/block parsers)
- `@:formula(…)`, `@:when(flag=…)`, `@:include(path=…)`, `@:symbolIndex`, `@:pos(line=…)` directives
- shared math macros (`math-macros.conf`) emitted to **both** `\newcommand` and MathJax

The full pipeline (parsers, parser hooks for `@:include` expansion, line-id
attachment, math symbol collection, symbol-index expansion, HTML render
overrides) lives in **one** `ExtensionBundle` (`MdpubBundle`). That bundle drives
both the standalone `build` command (`Transformer.from(Markdown).to(HTML).using(bundle)`)
and the `preview` command (laika-preview's `ServerBuilder` registers the same bundle).
No custom Pipeline orchestrator.

The PLAN.md called for a full custom `RenderFormat[LaTeXFormatter]`; this
implementation uses the simpler `RenderFormat[Formatter]` with a single
`(Formatter, Element) => String` pattern-match (~190 LoC covering ~30 AST nodes).
That's enough for typical papers; uncommon nodes fall through to a comment.

## Install / build

```bash
# Compile (one-time, ~1m first run; subsequent builds use scala-cli's incremental cache)
scala-cli compile .

# Build the example
scala-cli run . -- build --entry examples/paper/main.md --out examples/paper/out

# Optional: include PDF
scala-cli run . -- build --entry examples/paper/main.md --out examples/paper/out --pdf

# Live preview at http://localhost:5173/
scala-cli run . -- preview --entry examples/paper/main.md
```

You need Scala 3.3+ and `scala-cli` on `PATH`. PDF output requires `latexmk`
(or `pdflatex`) and `amssymb`/`amsmath` available in your TeX distribution.

## Preview architecture (two servers, one browser)

The preview command starts **two** HTTP servers:

1. **laika-preview** on `--port` (default `5173`) serves the rendered HTML +
   the live-reload SSE stream at `/laika/events`. Helium is configured to
   `inlineJS` our overlay script + the MathJax config into every page's head.
   File watching is Laika's own (polls the entry's parent directory every 1s).
2. **OpenServer** on `--open-port` (default `port+1`) is a tiny 70-line JDK
   `HttpServer` that accepts `POST /open` and dispatches to an `EditorAdapter`.
   It runs on a separate port because laika-preview's route table
   (`private[preview] class RouteBuilder`) can't be extended. The overlay JS
   posts cross-origin to it; the sidecar sets `Access-Control-Allow-Origin: *`.

Architecturally this means: we use Laika's mature HTTP server, watcher, theme
machinery, and SSE topic for everything they're good at, and reserve our own
~70 LoC for the one thing Laika can't do (custom routes).

## Jump-to-source (Ctrl+Shift+click)

In the preview window, **Ctrl+Shift+click** any element with a position id
opens the source line in Emacs (`emacsclient --no-wait +LINE:COL <file>`).
Start the Emacs server first (`M-x server-start`).

- Trigger is **Ctrl+Shift+click**, *not* Alt+click — Alt+click is intercepted
  by most Linux window managers (window-move) before the browser sees it.
- A status badge in the bottom-right reports state (idle / opening / error).
- Hover outlines the clickable element with a dashed-blue border.
- Editor adapter is pluggable (`src/main/scala/mdpub/preview/Editor.scala`).
  Set `mdpub.preview.editor = "emacs"` (default) or `"vscode"` in `mdpub.conf`.

### How click → source position works

During parsing, `MdpubBundle`'s `parserHooks.preProcessInput` does two things:
expands `@:include { path = … }` textually, and runs `SourceScan.scan` on the
expanded source, storing the per-block start lines in an `AtomicReference`.

Then `parserHooks.postProcessDocument` reads that AtomicReference and walks
the parsed AST in document order, attaching `id="mdpub-line-NNN"` to every
"anchorable" top-level block (Header, Paragraph, BulletList, EnumList,
CodeBlock, MathBlock, Table, QuotedBlock, …). Laika's HTML renderer emits
these as plain `id` attributes.

In the browser, the overlay walks up from the click target to the nearest
`[id^="mdpub-line-"]` ancestor and POSTs `{line, col}` cross-origin to the
sidecar OpenServer.

The block→line mapping is heuristic: a side-scan of the *expanded* markdown
(`SourceScan.scan`) lists each blank-separated block's start line, then the
post-processor (`PostProcess.attachLineIds`) walks the parsed AST in document
order and zips. Includes are expanded **textually** before parsing so line
numbers stay coherent across files (`Includes.expand`).

When directives produce 0 or N blocks instead of 1, the two sequences drift.
Drift is small and the worst case is "you clicked on paragraph X but jumped
to paragraph X±1". Inline-level positions fall back to the nearest ancestor.
For a tighter fit, wrap an inline span with `@:pos(line=42){ … }`.

## Author surface

### Lean (preferred for prose)

Plain Markdown plus three additions: `$…$` math, `$$…$$` display math,
`@:` directives for control flow.

```markdown
# Title
## Introduction

We define an operator $T$ acting on $\norm{v}$ in $\R$.

$$
\sigma = \sqrt{\frac{1}{n} \sum_{i=1}^{n} (x_i - \mu)^2}
$$

@:when { flag = full }
Long-version-only content.
@:@

@:unless { flag = draft }
Hidden when --flag draft is set.
@:@

@:include { path = "sections/proof.md" }

@:symbolIndex
```

- `# / ## / ###` map to LaTeX `\section / \subsection / …` and HTML `<h1>` etc.
- `$…$` / `$$…$$` are added by [`MathParsers`](src/main/scala/mdpub/MathParsers.scala),
  registered as a `SpanParserBuilder` / `BlockParserBuilder` in
  [`MdpubDirectives.parsers`](src/main/scala/mdpub/directives/MdpubDirectives.scala).
- `@:when` / `@:unless` read `mdpub.flags` from config and rewrite to a
  `BlockSequence` containing or omitting the body.
- `@:include { path = "…" }` is expanded **before** parsing (a string
  preprocessor in [`Includes`](src/main/scala/mdpub/Includes.scala)) so source
  line numbers across files stay coherent.
- Math macros declared in `math-macros.conf` are auto-emitted to both the
  LaTeX preamble (`\newcommand`) and MathJax (`tex.macros`).

### Verbose (when you need explicit control)

```markdown
We define @:formula(`T`) acting on @:formula(`\norm{v}`).

@:formula { label = "eq:gaussian" }
\sigma = \sqrt{\frac{1}{n} \sum_{i=1}^{n} (x_i - \mu)^2}
@:@
```

The inline `@:formula(...)` directive accepts a HOCON positional string;
backticks around the argument are stripped for readability. For text with
`{`, `}`, or backslashes you can use HOCON triple-quotes:
`@:formula("""\norm{v}""")` — but the `$\norm{v}$` syntax is usually nicer.

## Math macros — single source, both targets

`math-macros.conf` (HOCON):

```hocon
math.macros = [
  { name = "norm", arity = 1, latex = "\\lVert#1\\rVert" }
  { name = "R",    arity = 0, latex = "\\mathbb{R}" }
  { name = "E",    arity = 1, latex = "\\mathbb{E}\\!\\left[#1\\right]" }
]
```

Then use `$\norm{v}$` and `$\R$` and `$\E{X^2}$` from prose. The macro registry
([`MathMacros`](src/main/scala/mdpub/macros/MathMacros.scala)):

- emits `\newcommand{\norm}[1]{\lVert#1\rVert}` etc. into the LaTeX preamble
- emits a `window.MathJax = { tex: { macros: { norm: ["...",1], … } } }`
  block into the HTML `<head>` (consumed by the MathJax script)

## Configuration

`mdpub.conf` (HOCON) next to your entry. Defaults in
[`MdpubConfig`](src/main/scala/mdpub/MdpubConfig.scala).

```hocon
mdpub {
  latex {
    documentClass = "scrartcl"
    classOptions  = ["a4paper", "11pt"]
    packages = [
      { name = "amsmath" }
      { name = "amssymb" }
      { name = "hyperref", options = ["hidelinks"] }
    ]
    preamble  = """\setlength{\parskip}{0.5em}"""
  }
  html {
    title = "My Paper"
    mathjaxUrl = "https://cdn.jsdelivr.net/npm/mathjax@3/es5/tex-mml-chtml.js"
  }
  preview {
    port   = 5173
    editor = "emacs"          # or "vscode"
  }
  flags = []                  # add to via --flag NAME on the CLI
}
```

## Architecture

```
                                ┌─────────────────────────────────────┐
                                │             MdpubBundle             │
                                │   (one Laika ExtensionBundle)       │
                                ├─────────────────────────────────────┤
                                │ parsers:                            │
                                │   spanParsers  = $…$  → MathSpan    │
                                │   blockParsers = $$…$$ → MathBlock  │
                                │ directives:                         │
                                │   @:formula  @:when  @:unless       │
                                │   @:symbolIndex  @:pos              │
                                │ parserHooks:                        │
                                │   preProcessInput =                 │
                                │     Includes.expand(src, baseDir)   │
                                │     ┊ SourceScan.scan(…)            │
                                │     ┊ atomic.set(lineList)          │
                                │   postProcessDocument =             │
                                │     attachLineIds(doc, atomic.get)  │
                                │ rewriteRules (Resolve phase):       │
                                │   walk for math symbols + packages  │
                                │   replace SymbolIndexPlaceholder    │
                                │     with a Table                    │
                                │ renderOverrides (HTML format):      │
                                │   MathSpan / MathBlock /            │
                                │   SymbolIndexPlaceholder /          │
                                │   Positioned                        │
                                └────────┬──────────────────┬─────────┘
                                         │                  │
              ┌──────────────────────────┘                  └──────────────────┐
              │                                                                │
       build  command                                            preview  command
       (pure / synchronous)                                      (cats-effect / IO)
              │                                                                │
   ┌──────────┴──────────┐                                  ┌──────────────────┴──────┐
   │                     │                                  │                         │
   ▼                     ▼                                  ▼                         ▼
 HTML out               LaTeX out                    laika-preview              OpenServer
   │                     │                           ServerBuilder[IO]          (sidecar)
 Transformer           MarkupParser.parse            ┌──────────────────┐       JDK HttpServer
 .from(Markdown)         │                           │ http4s (Ember)   │       on port+1
 .to(HTML)              Renderer.of(LaTeXFormat)     │ file watcher     │       POST /open
 .using(bundle)         .render(doc)                 │ /laika/events    │       → emacsclient
                         │                           │ (SSE 'refresh')  │
                        + Preamble.build             │ Helium theme +   │
                         │                           │  inlineJS:       │
                         ▼                           │   - Overlay.js   │
                       .tex                          │   - MathJax cfg  │
                         │                           │  externalJS:     │
                         ▼                           │   - MathJax CDN  │
                       latexmk                       └────────┬─────────┘
                         │                                    │
                         ▼                                    ▼
                       .pdf                            browser sees:
                                                       Ctrl+Shift+click → POST sidecar
                                                       file change       → SSE refresh
```

Key files:

- [`MdpubBundle.scala`](src/main/scala/mdpub/MdpubBundle.scala) — the single
  `ExtensionBundle` that drives both `build` and `preview`. Carries the
  per-build mutable state (line list + collected packages) in `AtomicReference`s.
- [`MdpubConfig.scala`](src/main/scala/mdpub/MdpubConfig.scala) — HOCON config loader
- [`MathAst.scala`](src/main/scala/mdpub/MathAst.scala) — `MathSpan`, `MathBlock`,
  `SymbolIndexPlaceholder`, `Positioned`
- [`MathParsers.scala`](src/main/scala/mdpub/MathParsers.scala) — `$…$` and `$$…$$`
- [`Includes.scala`](src/main/scala/mdpub/Includes.scala) — textual include expander
- [`SourceScan.scala`](src/main/scala/mdpub/SourceScan.scala) — block-start line scanner
- [`PostProcess.scala`](src/main/scala/mdpub/PostProcess.scala) — pure helpers
  used by the bundle: line-id attachment, math walker, symbol-index table builder
- [`macros/MathMacros.scala`](src/main/scala/mdpub/macros/MathMacros.scala) — HOCON
  loader; emits LaTeX `\newcommand` + MathJax `tex.macros`
- [`macros/SymbolIndex.scala`](src/main/scala/mdpub/macros/SymbolIndex.scala) —
  symbol accumulator
- [`latex/LaTeXRenderer.scala`](src/main/scala/mdpub/latex/LaTeXRenderer.scala) —
  `RenderFormat[Formatter]` + ~30 AST node rules
- [`latex/Preamble.scala`](src/main/scala/mdpub/latex/Preamble.scala) — preamble
  assembly from config + macros + extra packages
- [`latex/Escape.scala`](src/main/scala/mdpub/latex/Escape.scala) — text-mode escaping
- [`html/HtmlOverrides.scala`](src/main/scala/mdpub/html/HtmlOverrides.scala) —
  HTML render overrides for our custom AST nodes
- [`Pipeline.scala`](src/main/scala/mdpub/Pipeline.scala) — thin wrapper around
  Laika's `Transformer` / `MarkupParser` + `Renderer` for the `build` command
- [`preview/PreviewServer.scala`](src/main/scala/mdpub/preview/PreviewServer.scala)
  — wires `laika-preview`'s `ServerBuilder[IO]` with Helium configured to
  `inlineJS` the overlay + MathJax config into every rendered page
- [`preview/OpenServer.scala`](src/main/scala/mdpub/preview/OpenServer.scala)
  — sidecar JDK `HttpServer` for `POST /open` with CORS
- [`preview/Overlay.scala`](src/main/scala/mdpub/preview/Overlay.scala) — JS
  overlay (status badge, hover outline, Ctrl+Shift+click, listens to
  `/laika/events` for refresh)
- [`preview/Editor.scala`](src/main/scala/mdpub/preview/Editor.scala) —
  `EditorAdapter` interface + `EmacsclientAdapter` (default) + `VSCodeAdapter`
- [`Main.scala`](src/main/scala/mdpub/Main.scala) — CLI (`build`, `preview`);
  the preview command starts the sidecar HttpServer then runs the
  `Resource[IO, Server]` for laika-preview with `unsafeRunSync`

## Limitations / known sharp edges

- **Source-position fidelity is block-level.** Inline math/text inside a long
  paragraph resolves to the paragraph's start line. For finer resolution,
  wrap inline content with `@:pos(line=42) { … }`. (Compare the MDX version
  which reaches character precision via `data-start` on every element + a
  caret resolver — Laika's AST doesn't carry inline positions out of the box.)
- **`@:when` / `@:unless` only check membership in `mdpub.flags`.** No JS
  expression evaluator like the MDX `:::if[expr]` directive (Layer 1). Add
  one by writing a directive that takes `attribute("expr").as[String]` and
  evaluating via Java's ScriptEngine or a small expression parser.
- **LaTeX renderer covers common nodes only.** Unsupported AST nodes fall
  through to `% [unhandled block: …]` comments. Add cases to `LaTeXRenderer`
  as you hit them.
- **Symbol index display uses `\texttt{…}`** rather than the rendered macro,
  because rendering a macro-call with no args (e.g. `\norm`) would fail in
  TeX.
- **PDF preview reloads `.pdf` but no SyncTeX bridge yet.** Click-through
  from PDF to source is HTML-only.
- **`@:include` is textual, not AST-level.** Cycles are detected at depth 16
  and abort. Includes can reach into subdirectories; relative paths are
  resolved against the including file's directory.
- **`scala-cli` package on first run** downloads Laika + cats-effect + fs2 +
  http4s + ember + ip4s (~100 MB). After that it's cached in `~/.cache/coursier/`.
- **The preview uses two ports** (default 5173 + 5174). `--port` sets the
  primary; `--open-port` overrides the sidecar (defaults to `port + 1`).
- **`MdpubBundle` keeps mutable state in `AtomicReference`s** (line list,
  collected packages). This is fine for the single-doc preview but the
  bundle is not safe for concurrent multi-document parsing — construct a
  fresh instance per build.
- **`laika-preview` watches the entry's parent directory** (via `addDirectory`).
  All `.md` files in the dir are rendered as separate pages; users open
  `<entry>.html` and ignore siblings. To restrict this, set a custom
  `docTypeMatcher` in `MdpubBundle`.
