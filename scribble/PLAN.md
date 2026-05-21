# Plan: Scribble (Racket)

**Verdict on fit:** Conceptually the *closest* to your stated goal ("a library in which I can program a text") — Scribble is exactly that, designed by the Racket team for the Racket docs. Documents are Racket programs. Multi-output (HTML, LaTeX, Markdown, text) is first-class. **Caveat:** Racket is not on your stated language list (Scala/TypeScript/Java). If you can accept Racket, this approach has the least "build-from-scratch" cost for the *programmability* dimension.

## Tech stack

- **Language:** Racket (latest, ≥ 8.10)
- **Library:** Scribble (ships with Racket)
- **Document files:** `.scrbl` (Scribble's `@` reader, basically S-exprs with text mode)
- **Built-in renderers:** `scribble/html-render`, `scribble/latex-render`, `scribble/markdown-render`, `scribble/text-render`
- **PDF:** Scribble can run `pdflatex` itself; we wrap with `latexmk` for bib/index passes
- **Live preview:** Racket-side file watcher + HTTP server (`web-server/insta`) + WebSocket reload, rebuilding on change
- **Extension:** plain Racket modules (functions producing `part`/`block`/`element` structs)

## Project layout

```
scribble/
  info.rkt                       # Racket package metadata
  mdpub/
    main.rkt                     # re-exports public API
    core.rkt                     # custom elements (when, include, m, etc.)
    formula.rkt                  # formula function
    math-macros.rkt              # macro registry
    text-macros.rkt
    symbol-index.rkt
    render/
      latex.rkt                  # configurable LaTeX renderer (wraps scribble/latex-render)
      html.rkt                   # html wrapper (wraps scribble/html-render)
      pdf.rkt                    # latexmk subprocess
    preview/
      server.rkt
      watcher.rkt
      jump.rkt                   # editor adapter, IntelliJ default
      overlay.rkt                # injected JS
    cli/
      mdpub.rkt                  # command-line entry
  examples/
    paper/
      main.scrbl
      math-macros.rkt
      sections/
        intro.scrbl
        method.scrbl
      mdpub-config.rkt
```

## How requirements map to Scribble

### Pretty, configurable LaTeX

Scribble *has* a LaTeX renderer — and it's used to build the entire Racket reference manual, so it's mature.

Configuration via:
- A custom LaTeX **prefix file** (`#:prefix-file`): the preamble (documentclass, packages, macros)
- A custom LaTeX **style file** (`#:style-file`): override Scribble's macros
- Per-element styles via Racket `style` structs on Scribble elements
- Optional own `latex-renderer%` subclass for deeper customisation (it's class-based, override `render-paragraph` etc.)

Output quality is already strong (Scribble produces idiomatic LaTeX for the Racket docs).

`mdpub-config.rkt`:

```racket
(mdpub-config
  #:document-class "scrartcl"
  #:class-options '("a4paper" "11pt")
  #:packages '(("amsmath") ("hyperref" "hidelinks"))
  #:preamble  "\\setlength{\\parskip}{0.5em}"
  #:line-width 100)
```

The config is consumed when building the prefix file.

### PDF via generated LaTeX

Scribble renders to `.tex`; we run `latexmk -pdf -synctex=1` ourselves rather than using Scribble's built-in PDF target (gives bib/glossary support).

### HTML

`scribble/html-render` for the HTML output. MathJax macros injected via a custom prefix in the HTML head (Scribble allows `#:extra-files` and head-element customisation).

### `formula` function

Just a Racket function that produces an element:

```racket
(define (formula src #:display? [display? #f] #:label [lbl #f])
  ; register symbols
  (record-symbols! src)
  ; emit an inline math element (Scribble has element styles 'tt etc.; for math we use a custom style)
  (element (style 'tt (list (math-style src #:display? display? #:label lbl)))
           '()))
```

Usage in `.scrbl`:

```
We define @formula["T"] acting on @formula["\\norm{v}"].
```

`formula` records symbols + required packages. The element carries the raw LaTeX as a property; our custom HTML/LaTeX rendering hooks dispatch to MathJax in HTML and to raw `\(...\)` in LaTeX.

### Math macros — shared LaTeX + MathJax

`math-macros.rkt`:

```racket
(define-math-macro norm
  #:arity 1
  #:latex "\\lVert#1\\rVert")
```

`define-math-macro` registers in a global parameter and provides a Racket function `norm` so docs can write `@formula[(norm "v")]` to *interpolate* (Racket-side stringification).

At render time:
- LaTeX prefix appends `\newcommand{\norm}[1]{\lVert#1\rVert}`
- HTML head appends MathJax config

### Conditionals

```racket
(when-flag 'full
  (paragraph (default-plain-style) "Full version content."))
```

Or via a Scribble form:

```
@when[#:flag 'full]{The full version contains the proof.}
```

Flags read from a parameter set at the top of the doc or via CLI: `mdpub build --flag full --flag draft`.

Because docs are Racket programs, conditionals are *just `if` and `when`*. No special syntax required — `when-flag` is sugar.

### Multi-file include

Native: `(require "sections/intro.scrbl")` or `(include-section "sections/intro.scrbl")`. Scribble has `include-section` which inlines a sub-document.

### Text macros

Just Racket functions:

```racket
(define (disclaimer)
  (paragraph (default-plain-style)
    (list (italic "Draft.") " Do not circulate.")))
```

Use `@disclaimer[]` in `.scrbl`. Already first-class — no DSL needed.

### Symbol index

`record-symbols!` accumulates into a parameter; at the end of the doc, a `@symbol-index[]` form emits a table.

### Live preview

- Racket HTTP server (`web-server`) on a port; serves the rendered HTML.
- File watcher: Racket has no first-party `chokidar`-equivalent; use `racket/file` polling, `inotify-rkt`, or `(filesystem-change-evt)`.
- On change: re-run the document, render to a temp dir, push reload via WebSocket (`net/rfc6455`).
- Rebuild is in-process (no subprocess startup); typically <500 ms for medium docs.

### Jump-to-source

This is where Scribble shines and where it requires care:
- Scribble preserves source positions on syntax via Racket's syntax objects (`syntax-source`, `syntax-line`, `syntax-column`).
- We extend Scribble's element constructor to attach source position to each `element`/`block`.
- In the HTML renderer, render-time hook wraps each element with `<span data-pos="file:line:col">`.

Editor adapters in Racket:

```racket
(struct editor-adapter (open))
(define intellij
  (editor-adapter
    (λ (file line col)
      (http-get (format "http://localhost:63342/api/file/~a?line=~a&column=~a" file line col)))))
```

Selected via config; extensible.

PDF synctex: `latexmk -synctex=1` produces `.synctex.gz`; we ship a small synctex parser in Racket (or shell out to `synctex view`). IntelliJ doesn't read synctex natively — our server bridges.

## Authoring example (target shape)

`main.scrbl`:

```scribble
#lang scribble/base

@(require "mdpub-config.rkt"
          "math-macros.rkt"
          mdpub)

@title{My Paper}

@section{Introduction}

We define the operator @formula["T"] acting on @formula[(norm "v")].

@when-flag[#:flag 'full]{
  The full version contains the proof.
  @include-section["sections/proof.scrbl"]
}

@section{Notation}

@symbol-index[]
```

## Implementation phases

1. **Skeleton (½ day)** — Racket package, hello-world Scribble that renders to HTML + LaTeX.
2. **`mdpub` core API: element wrappers, source-pos capture (1 day).**
3. **`formula` function + symbol collection (½ day).**
4. **Math macros registry, dual output (1 day).**
5. **`when-flag`, `unless-flag` (½ day).**
6. **`include-section` wrapper composing with flags (½ day).**
7. **Text macro patterns (½ day; mostly examples).**
8. **Symbol index (½ day).**
9. **Configurable LaTeX preamble/prefix/style file (1 day).**
10. **PDF runner (½ day).**
11. **Live preview (HTTP + WS + watcher, 2 days).**
12. **IntelliJ adapter + synctex bridge (1–2 days).**
13. **Example doc (½ day).**

**Total estimate: ~2 weeks** — Scribble does so much that most pieces are wiring, not implementation.

## Open questions / risks

- **Racket adoption**: not on your stated language list. The user must accept Racket as a dependency. Racket is a small install (~150 MB) but uncommon in industrial settings.
- **IDE story**: IntelliJ has no Racket plugin worth using. You'd author in DrRacket or Emacs/VS Code + Racket Language Server. Still, jump-to-source from preview *into* IntelliJ is fine if you keep `.scrbl` editing elsewhere — but combining both editors is awkward. Reconsider whether your editor-of-choice for `.scrbl` matters.
- **Scribble customisation depth**: the LaTeX renderer is class-based (`latex-renderer%`); deep overrides are possible but require reading Scribble internals.
- **Live preview file watcher**: `inotify-rkt` is third-party and Linux-only; cross-platform polling is the safer default.
- **Performance**: Scribble's renderer is fine for hundreds of pages; very large multi-thousand-page books may be slower. Not a concern for typical use.
- **MathJax macros**: same as other targets — emit shared YAML/Racket → MathJax config + LaTeX `\newcommand`.
