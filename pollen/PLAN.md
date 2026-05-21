# Plan: Pollen (Racket)

**Verdict on fit:** Pollen is Matthew Butterick's "publishing system for digital books," built on top of Racket. It is even *more* programmable than Scribble (everything is a Racket function — your tags are functions you define), but its output assumptions are HTML-centric (it powers `practicaltypography.com`). LaTeX output requires building a renderer from scratch. **Caveat:** Racket dependency, same as Scribble. Pick Pollen over Scribble if you prefer Pollen's tagging model (Pollen tags ≈ XML tags backed by Racket functions) and you're willing to write a LaTeX renderer.

## Tech stack

- **Language:** Racket (≥ 8.10) + Pollen (latest, 3.x)
- **Document files:** `.pm` (Pollen markup), or `.pmd` (Pollen markdown), or `.pp` (Pollen preprocessor for raw TeX/HTML).
- **Authoring approach:** `.pm` files for content (X-expressions, with tag functions); separate "templates" for each target.
- **HTML renderer:** Pollen's native, via your `template.html.p` (Pollen template language).
- **LaTeX renderer:** **build it.** A Pollen template `template.tex.p` that walks the X-expression tree and emits LaTeX, *plus* tag functions defined to be format-agnostic via dispatch on a current-target parameter.
- **PDF:** `latexmk -pdf -synctex=1` over generated `.tex`
- **Live preview:** Pollen's built-in project server (`raco pollen start`) handles HTML preview with auto-reload.

## Project layout

```
pollen/
  pollen.rkt                       # Racket "config": project-wide tag definitions
  template.html.p                  # HTML template
  template.tex.p                   # LaTeX template (we build this)
  math-macros.rkt
  text-macros.rkt
  mdpub-config.rkt
  src/
    formula.rkt
    conditionals.rkt
    includes.rkt
    symbol-index.rkt
    render/
      target.rkt                   # current-target parameter ('html or 'latex)
      latex-emit.rkt               # X-expr → LaTeX string
      escape.rkt
      preamble.rkt
      pdf.rkt
    preview/
      server.rkt                   # augments Pollen's project server with jump-to-source
      jump.rkt
      overlay.rkt
    cli/
      mdpub.rkt
  index.ptree                      # pagetree (Pollen's TOC)
  index.pm
  sections/
    intro.pm
    method.pm
  examples/
    paper/
      ...
```

## How requirements map to Pollen

### Pretty, configurable LaTeX

**No first-party LaTeX support.** Build a LaTeX template (`template.tex.p`) that calls into our `latex-emit.rkt`:

```racket
◊;; template.tex.p
◊(require "src/render/latex-emit.rkt" "mdpub-config.rkt")
◊(latex-preamble mdpub-config)
\begin{document}
◊(emit-latex doc)
\end{document}
```

`emit-latex` is a recursive walker over the X-expression tree, dispatching per tag (paragraphs, lists, links, sections, etc.). The same tag functions in `pollen.rkt` work for *both* targets — they produce X-expressions; the renderer per target decides what to emit.

Configurable via `mdpub-config.rkt`:

```racket
(define mdpub-config
  (config #:document-class "scrartcl"
          #:class-options '("a4paper" "11pt")
          #:packages '(("amsmath") ("hyperref" "hidelinks"))
          #:preamble "\\setlength{\\parskip}{0.5em}"))
```

### PDF

`latexmk` subprocess; same as the other targets.

### HTML

Pollen's `template.html.p` works as usual. MathJax script + config injected at the top.

### `formula` tag

```racket
(define (formula src #:display? [d? #f] #:label [lbl #f])
  (record-symbols! src)
  `(formula ,(format "~a" src) ((display ,d?) (label ,(or lbl "")))))
```

The X-expr `(formula …)` is rendered:
- in `template.html.p`: as `\(...\)` for MathJax, or `\[...\]` for display
- in `template.tex.p`: same, since LaTeX writes the math directly

Usage in `.pm`:

```
◊formula["T"] acts on ◊formula[(norm "v")].
```

### Math macros — shared LaTeX + MathJax

Same shape as the Scribble plan: a `define-math-macro` form that:
- Adds a `\newcommand` line to the LaTeX preamble buffer
- Adds an entry to MathJax config injected into the HTML head
- Provides a Racket helper function for inline use

### Conditionals

```racket
(define (when-flag flag . body)
  (if (memq flag (current-flags))
      `(@ ,@body)
      `(@)))
```

`(current-flags)` is a parameter set from `mdpub-config.rkt` or via `mdpub build --flag full`.

In `.pm`:

```
◊when-flag['full]{
  The full version contains the proof.
}
```

### Multi-file include

Two patterns:
1. **Pollen pagetree** (`index.ptree`) for multi-page sites (Pollen's native multi-file model).
2. **Inline include** via a tag: `◊include["sections/proof.pm"]` reads + parses the target and splices the resulting X-expr.

### Text macros

Just Racket functions returning X-expressions:

```racket
(define (disclaimer) `(p (em "Draft.") " Do not circulate."))
```

### Symbol index

Parameter accumulates symbols; `(symbol-index)` tag emits an X-expr that the renderers turn into a table.

### Live preview

Pollen's built-in `raco pollen start` runs a project server that:
- Serves rendered `.html` files
- Auto-rebuilds on file change
- Doesn't ship WebSocket hot reload — uses meta-refresh / manual reload by default

We augment Pollen's server (or run our own alongside on a different port) to inject:
- A WebSocket reload script (chokidar-equivalent via `filesystem-change-evt`)
- The jump-to-source overlay script
- A `/__mdpub/open` endpoint

### Jump-to-source

Same approach as Scribble: Racket syntax objects carry source positions. Wrap the X-expression with a position attribute via a `pollen.rkt` decoder:

```racket
(define (root . elements)
  (decode (txexpr 'root '() elements)
    #:txexpr-elements-proc attach-source-positions
    ...))
```

`attach-source-positions` walks the tree and adds a `data-pos` attribute (or stashes it in a Pollen attribute that the templates honour).

Editor adapter: same `EditorAdapter` shape as Scribble's plan — `IntelliJAdapter` default via `http://localhost:63342/api/file/...`.

PDF synctex: same as elsewhere; `latexmk -synctex=1` + small synctex parser.

## Authoring example (target shape)

`index.pm`:

```pollen
#lang pollen

◊(require "math-macros.rkt" "src/conditionals.rkt" "src/formula.rkt")

◊h1{My Paper}

◊h2{Introduction}

We define the operator ◊formula["T"] acting on ◊formula[(norm "v")].

◊when-flag['full]{
  The full version contains the proof.
  ◊include["sections/proof.pm"]
}

◊h2{Notation}
◊symbol-index[]
```

## Implementation phases

1. **Pollen project skeleton (½ day).**
2. **`pollen.rkt` with our tag set (Section, Paragraph, …) and root decoder attaching source-pos (1 day).**
3. **`template.html.p` for HTML output (½ day).**
4. **`template.tex.p` + `latex-emit.rkt` (4–6 days)** — the major piece, similar to writing a Scribble LaTeX renderer but on Pollen's X-expressions.
5. **`formula` + math macros (1 day).**
6. **Conditionals (½ day).**
7. **Includes (½ day).**
8. **Symbol index (½ day).**
9. **PDF runner (½ day).**
10. **Live preview augmentation: WS reload + overlay (2 days).**
11. **IntelliJ adapter + synctex bridge (1–2 days).**
12. **Example (½ day).**

**Total estimate: ~2.5 weeks** — slightly more than Scribble because we build the LaTeX template from scratch (vs Scribble's mature LaTeX renderer).

## Open questions / risks

- **Racket dependency**: same caveat as Scribble.
- **Pollen's primary target is HTML**: deviating to LaTeX is workable but unusual. Documentation/community examples are scarce for LaTeX output.
- **Pollen tag syntax (`◊` prefix)**: clean and powerful, but the lozenge character is uncommon in many editor configurations. Pollen documents how to type it; still a small adoption hurdle.
- **Pagetree vs free-form include**: pagetrees are great for books but rigid; inline includes give flexibility. Plan supports both.
- **Live preview WS reload**: Pollen's built-in server doesn't push events. Either run a sidecar reload-server, or contribute upstream — sidecar is the safer initial path.
- **vs Scribble**: if both are on the table, Scribble's mature LaTeX renderer is a strong reason to prefer it. Pollen's appeal is the tag-as-function authoring model — but the same model is achievable in Scribble with `define`.
