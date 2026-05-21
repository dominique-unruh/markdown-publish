# Plan: Laika (Scala)

**Verdict on fit:** Moderate. Laika is a pure-Scala doc toolkit with directives, themes, live preview, and EPUB/HTML/PDF (via FOP) output. The catch: **Laika has no LaTeX renderer**. To meet "pretty configurable LaTeX", we must implement a Laika `RenderFormat` for LaTeX from scratch (substantial work, ~1000–1500 LoC). Pick this if Scala is a hard requirement and you're willing to invest in the LaTeX renderer.

## Tech stack

- **Language:** Scala 3 (latest stable, e.g. 3.4+)
- **Library:** Laika (latest, ≥ 1.0)
- **Build:** sbt or scala-cli
- **Authoring format:** Laika's Markdown (extended) or reStructuredText; we'll use Markdown
- **Extension:** Laika directives (Scala-defined), custom `RenderFormat[LaTeXFormatter]`
- **Live preview:** Laika's preview server (`laikaPreview` sbt task / `laika serve` CLI)
- **HTML math:** MathJax loaded via theme config
- **LaTeX math:** raw passthrough wrapped by `\(...\)` / `\[...\]`
- **PDF:** `pdflatex` over our generated `.tex`

## Project layout

```
laika/
  build.sbt
  project/build.properties
  src/
    main/
      scala/
        mdpub/
          LaTeXFormat.scala          # the new RenderFormat
          LaTeXFormatter.scala       # state-tracking formatter
          LaTeXElements.scala        # per-element render rules
          Preamble.scala             # docclass/packages/macros assembly
          Escape.scala               # text→LaTeX escape per context
          directives/
            FormulaDirective.scala
            WhenDirective.scala
            IncludeDirective.scala
            TextMacroDirective.scala
            SymbolIndexDirective.scala
          math/
            MathMacros.scala         # registry; emits LaTeX + MathJax cfg
            SymbolIndex.scala
          preview/
            IntelliJAdapter.scala
            JumpServer.scala         # http4s server alongside laikaPreview
            Overlay.scala            # JS injected into HTML preview
          cli/
            Main.scala               # build / preview / export
      resources/
        templates/
          default.template.tex
          default.template.html
  examples/
    paper/
      directory.conf                 # Laika project config
      math-macros.conf
      main.md
      sections/
        intro.md
        method.md
```

## How requirements map to Laika

### Pretty, configurable LaTeX (the big one)

**No off-the-shelf renderer.** Write a Laika `RenderFormat`:

```scala
object LaTeX extends TwoPhaseRenderFormat[LaTeXFormatter, BinaryPostProcessor.Builder]:
  override val description: String = "LaTeX"
  override val interimFormat: RenderFormat[LaTeXFormatter] = LaTeXInterim
  // …
```

Pattern: Laika's HTML renderer is a reference (`laika.format.HTML`). We copy its structure and implement:
- `LaTeXFormatter` — state (indent, line column, math depth, in-list, etc.) and helpers for emitting tokens with escape rules
- Element rules for every Laika AST node (Title, Header, Paragraph, Emphasized, Strong, RawText, Link, Image, BulletList, EnumList, Section, BlockQuote, CodeBlock, LiteralBlock, …) — covers maybe 60 elements; conservative initial scope covers ~30 common ones, others fall back to raw text + warning
- Cross-references (`InternalReference`, `Citation`) emit `\ref` / `\cite`
- Tables → `tabular` (basic) or `longtable` (large)
- Preamble injection via a "two-phase" render: collect required packages/macros during traversal, prepend in the final string

Configurable preamble (in `directory.conf`):

```hocon
mdpub.latex {
  documentClass = "scrartcl"
  classOptions = ["a4paper", "11pt"]
  packages = [
    { name = "amsmath" }
    { name = "hyperref", options = ["hidelinks"] }
  ]
  preamble = """\setlength{\parskip}{0.5em}"""
  indent = "  "
  lineWidth = 100
}
```

### PDF

Scala `os.proc("latexmk", "-pdf", "-synctex=1", file).call(...)` (or `sys.process.*`) in a temp dir; parse log for errors.

### HTML

Built-in. Configure theme via `helium` theme settings or a custom theme. Inject MathJax config block from our math-macros registry.

### `formula` directive

Laika directives are first-class. Define inline and block directive:

```
We define @:formula(`\norm{v}`).

@:formula(display=true, label="eq:main")
\int_0^1 f(x)\,dx
@:@
```

Implementation:

```scala
val formula = Spans.create("formula") {
  attribute(0).as[String].widen
    .map { src =>
      // build MathSpan + register symbols + register packages
      SpanSequence(MathSpan(src, display = false))
    }
}
```

A custom AST node `MathSpan(latex: String, display: Boolean)` plus render rules in `LaTeXElements` (emit `\(...\)`) and HTML (emit `\(...\)` or `\[...\]` for MathJax to render).

### Math macros — shared LaTeX + MathJax

`math-macros.conf` (HOCON):

```hocon
math.macros = [
  { name = "norm", arity = 1, latex = "\\lVert#1\\rVert" }
  { name = "R",    arity = 0, latex = "\\mathbb{R}" }
]
```

`MathMacros` registry:
- LaTeX preamble emits `\newcommand{\norm}[1]{\lVert#1\rVert}` etc.
- HTML head includes `<script>window.MathJax = { tex: { macros: { norm: ["\\lVert#1\\rVert", 1] } } }</script>`

### Conditionals

A directive `@:when(flag="full") … @:@`. Implementation runs as an AST rewriter (`AST.Rewriter`) at parse time, dropping subtrees when the flag isn't set. Flags from CLI: `laika build --variable flag=full --variable flag=draft` (or via `directory.conf`).

### Multi-file include

Laika has multi-document projects natively (directory tree → output tree). For *inline includes* within a document, add `@:include(path="sections/intro.md")`. Implemented as a directive that loads the file via Laika's `DocumentLoader` and splices the parsed AST. Conditionals are evaluated after includes.

### Text macros

`@:textMacro(name="disclaimer")` directive backed by a registry loaded from `text-macros.conf`:

```hocon
text.macros = {
  disclaimer = "*Draft.* Do not circulate."
}
```

Values are parsed as Markdown and spliced as an AST.

### Symbol index

`SymbolIndex` is a per-render accumulator. `FormulaDirective` registers symbols. A placeholder directive `@:symbolIndex` is rewritten in a final pass to a `Table` AST node (renders to LaTeX `longtable` and HTML `<table>`).

### Live preview

Laika ships a preview server. We extend it:
- Run `laika.preview.ServerBuilder` programmatically
- Mount our own routes on the same http4s server: `/__mdpub/open`, `/__mdpub/overlay.js`
- Inject overlay script into rendered HTML via a render-tree post-processor

Reload time target: <1 s for HTML on edit.

### Jump-to-source

Laika's AST nodes have a `Path` (the source file) and the parser tracks source positions (via `RootCursor`). Some node kinds don't preserve column info; we extend the parser-level position tracker to attach `(file, line, column)` to every block and span where possible.

Render-time: emit `data-pos="file:line:col"` on HTML wrappers.

Overlay JS: `Alt+Click` → POST to `/__mdpub/open`.

`EditorAdapter` Scala interface:

```scala
trait EditorAdapter:
  def open(pos: SourcePos): IO[Unit]

class IntelliJAdapter(host: String = "localhost", port: Int = 63342) extends EditorAdapter:
  def open(pos) = IO {
    requests.get(s"http://$host:$port/api/file/${pos.file}",
                  params = Map("line" -> pos.line.toString, "column" -> pos.col.toString))
  }
```

PDF synctex: with `latexmk -synctex=1` we get `.synctex.gz`. A parser (port of `synctex` in pure Scala or shell out to `synctex view`) bridges PDF clicks to source positions, then calls the editor adapter.

## Authoring example (target shape)

`main.md`:

```markdown
# Introduction

We define the operator @:formula(`T`) acting on @:formula(`\norm{v}`).

@:when(flag="full")
The full version contains the proof.

@:include(path="sections/proof.md")
@:@

# Notation

@:symbolIndex
```

`directory.conf`:

```hocon
laika.title = "My Paper"
mdpub.latex {
  documentClass = "scrartcl"
  classOptions = ["a4paper", "11pt"]
}
mdpub.flags = ["full"]
include "math-macros.conf"
include "text-macros.conf"
```

## Implementation phases

1. **Skeleton (1 day)** — sbt project, Laika dependency, hello-world HTML+(stub LaTeX).
2. **LaTeX RenderFormat — core elements (5–7 days)** — biggest single piece. Headers, paragraphs, lists, emphasis, links, code blocks, tables, raw passthrough, escape rules, snapshots.
3. **LaTeX preamble assembly + config (1 day).**
4. **`formula` directive + MathSpan AST node + LaTeX/HTML render (1 day).**
5. **Math macros registry + dual output (1 day).**
6. **Conditionals directive + AST rewriter (1 day).**
7. **Include directive (½ day).**
8. **Text macros (½ day).**
9. **Symbol index (1 day).**
10. **PDF runner (½ day).**
11. **Live preview augmentation + overlay (2 days).**
12. **IntelliJ adapter + synctex bridge (1–2 days).**
13. **Example doc (½ day).**

**Total estimate: ~3 weeks**, dominated by the LaTeX renderer.

## Open questions / risks

- **LaTeX renderer scope creep**: 30 elements is a workable starting set, but real docs hit edge cases (admonitions, footnotes, choice lists). Plan for incremental expansion + a "raw passthrough with warning" fallback for unsupported AST nodes.
- **Source positions on inline AST**: Laika parsers don't always carry line/col for inline children. May need to traverse with parent positions or extend parsers — invasive.
- **Markdown ecosystem expectations**: users may expect things Laika doesn't do (tight lists, GFM tables, footnotes); audit Laika's Markdown support against requirements.
- **JVM startup**: `laika` CLI starts in ~500 ms cold. For dev preview, run a long-lived process. Avoid sbt-shell user-facing entry points; use scala-cli or a native-image build for the CLI.
- **PDF via FOP not used**: Laika's own PDF goes through XSL-FO/FOP. We bypass entirely and go through LaTeX.
- **Scala 3 + Laika compatibility**: confirm Laika version cross-builds for Scala 3 cleanly.
