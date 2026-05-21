# Plan: AsciiDoctor (Asciidoctor.js)

**Verdict on fit:** Moderate. AsciiDoc has native conditionals (`ifdef::`), native includes (`include::`), attributes, macros, and a rich extension API. The big gap: **no first-party LaTeX backend**. Official Asciidoctor PDF goes through Prawn (Ruby, not LaTeX). To meet "pretty configurable LaTeX", we need to implement an Asciidoctor LaTeX converter (a "backend" in Asciidoctor terms), similar to writing a Laika RenderFormat — substantial work, ~800–1200 LoC of JS.

## Tech stack

- **Runtime:** Node ≥ 20 with **Asciidoctor.js** (Opal-compiled Asciidoctor)
- **Language:** TypeScript for our code; Asciidoctor.js APIs called from TS
- **Authoring format:** AsciiDoc
- **Extension API:** Asciidoctor.js extensions (block, inline macros, tree processors, converters) defined in JS/TS
- **HTML math:** MathJax via Asciidoctor's built-in `:stem: latexmath` + a custom MathJax config snippet
- **LaTeX math:** raw passthrough wrapped in `\(...\)` / `\[...\]`
- **PDF:** `pdflatex` over our generated `.tex`
- **Live preview:** Express + chokidar + WebSocket; rebuild on save (Asciidoctor.js renders ~100–300 ms for medium docs)
- **CLI:** custom (`mdpub`)

## Project layout

```
asciidoctor/
  package.json
  tsconfig.json
  src/
    cli.ts
    converters/
      latex/
        index.ts            # LatexConverter class (the "backend")
        elements.ts         # node-type → LaTeX rules
        escape.ts
        preamble.ts
      html/
        index.ts            # thin wrapper over Asciidoctor's html5
    extensions/
      formula.ts            # custom inline macro: formula:[]
      formula-block.ts      # custom block macro for display
      mathMacros.ts         # processes math-macros.yaml; injects preamble + MathJax cfg
      conditionals.ts       # extra conditional helpers atop ifdef::
      textMacros.ts         # m:[name] inline / [m=name] block
      symbolIndex.ts        # collects symbols, emits index at [symbol-index] block
      sourcepos.ts          # tree processor adding data-pos attrs in HTML
      include.ts            # custom processor (only if native include:: is insufficient)
    preview/
      server.ts
      jump.ts               # IntelliJ + extensible
      overlay.ts
    config/
      schema.ts
      load.ts
  examples/
    paper/
      mdpub.yaml
      math-macros.yaml
      main.adoc
      sections/
        intro.adoc
        method.adoc
```

## How requirements map to AsciiDoc

### Pretty, configurable LaTeX

**Custom converter required.** Asciidoctor.js lets you register a converter for a backend:

```ts
asciidoctor.ConverterFactory.register(new LatexConverter(), ['latex']);
```

`LatexConverter` implements `convert(node, transform)` and dispatches per `node.node_name`:

- `document` → preamble + body + `\end{document}`
- `section`/`paragraph`/`ulist`/`olist`/`listing` (code) → corresponding LaTeX
- `inline_quoted` with role/strong/emphasis → `\textbf` / `\emph`
- `inline_anchor` / `inline_xref` → `\hyperref[]`/`\ref{}`
- `image_block` / `inline_image` → `\includegraphics`
- Tables → `tabular` for simple; `longtable` for large/breakable
- Code blocks → `\begin{minted}{lang}` (config-gated) or `verbatim`

Config (`mdpub.yaml`):

```yaml
latex:
  documentClass: scrartcl
  classOptions: [a4paper, 11pt]
  packages:
    - amsmath
    - { name: hyperref, options: [hidelinks] }
  preamble: |
    \setlength{\parskip}{0.5em}
  indent: "  "
  lineWidth: 100
```

### PDF

`latexmk -pdf -synctex=1` over generated `.tex`, parsing the log for errors.

### HTML

Asciidoctor's built-in `html5` converter, with our extensions injecting MathJax config. We override only the bits we need (e.g. wrapping leaves with `data-pos`).

### `formula` (inline + block macros)

Asciidoctor extension API:

```ts
asciidoctor.Extensions.register(function() {
  this.inlineMacro('formula', function() {
    this.process(function(parent, target, attrs) {
      // target = the latex source; emit a Math inline node
      return this.createInlinePass(parent, target, { type: ':math', subs: 'none' });
    });
  });
});
```

Usage:

```
We define the operator formula:[T] acting on formula:[\norm{v}].

[formula, label=eq:main]
====
\int_0^1 f(x)\,dx
====
```

The inline-macro implementation:
- Emits a math passthrough (Asciidoctor doesn't try to interpret the LaTeX)
- Registers symbols
- Adds package requirements

### Math macros — shared LaTeX + MathJax

`math-macros.yaml`, one source. A tree-processor extension reads it on startup and:
- Adds `\newcommand{…}` to a preamble buffer consumed by `LatexConverter`
- Emits an HTML postprocessor that injects `<script>window.MathJax = { tex: { macros: { … } } }</script>` into `<head>`

### Conditionals

AsciiDoc has `ifdef::flag[content]`, `ifndef::flag[content]`, `ifeval::["{flag}" == "full"]`, and block forms:

```
ifdef::full[]
The full version content.
endif::[]
```

Flags set via CLI attributes: `mdpub build -a full -a draft`. Already native — no extension needed for basic cases.

For richer logic (combinations, "show in HTML only"), Asciidoctor's `ifeval::` supports boolean expressions. Format-specific: `ifdef::backend-html5[]…endif::[]`.

### Multi-file include

Native:

```
include::sections/intro.adoc[]
include::sections/method.adoc[tags=overview]
```

Tags let us include a slice. Composes with conditionals.

### Text macros

Asciidoctor has *attributes*, which double as text macros:

```
:disclaimer: *Draft.* Do not circulate.

{disclaimer}
```

For multi-line/parameterised macros, use a tree processor:

```
m::disclaimer[]
```

Implemented as a block-macro extension reading `text-macros.yaml`.

### Symbol index

`formula` extension pushes symbols into `attrs.document.attributes.mdpub_symbols` (a JSON-encoded list maintained as a side channel). A tree processor finds the `[symbol-index]` block and replaces it with a generated table (in both HTML and LaTeX renders).

### Live preview

- Asciidoctor.js renders in-process (no subprocess): fast, ~100–300 ms.
- Express server hosts the rendered HTML in a temp dir; chokidar watches sources; WebSocket pushes reload.
- Reload time: <500 ms typical.

### Jump-to-source

The hard part. Asciidoctor's AST preserves a `source_location` (file, lineno) on blocks (set when parsing), but **not on inline nodes by default**. We have two options:

1. **Block-granularity only**: emit `data-pos="file:line"` only on blocks. Click → editor opens at the block.
2. **Custom parser hook** that records inline positions by re-scanning source lines for inline-macro offsets. More work but better UX.

Initial scope: block-granularity. Inline can be improved later by a custom preprocessor.

Editor adapters:
- `IntelliJAdapter` (default): `GET http://localhost:63342/api/file/<abs>?line=<n>`
- Pluggable interface for others.

PDF: with `pdflatex -synctex=1` we have synctex for the generated `.tex`. A small synctex parser maps PDF clicks to `.tex` lines. Then a **second** mapping `.tex line → .adoc line` is needed — we record this map during LaTeX rendering (emit `% mdpub:src file:line` comments per block; parse them for the back-map).

## Authoring example (target shape)

`main.adoc`:

```asciidoc
= My Paper
:author: …
:stem: latexmath
:full:

== Introduction

We define the operator formula:[T] acting on formula:[\norm{v}].

ifdef::full[]
The full version contains the proof.

include::sections/proof.adoc[]
endif::[]

== Notation

[symbol-index]
```

`mdpub.yaml` selects flags, document class, packages.

## Implementation phases

1. **Skeleton (½ day)** — package, Asciidoctor.js wired up, render `main.adoc` to default HTML.
2. **LatexConverter — core elements (5–7 days)** — biggest piece. Document/section/paragraph/list/code/table/inline-quoted/image/link/xref + escape rules. Snapshot tests.
3. **Math passthrough + `formula` extensions (1 day).**
4. **Math macros registry + dual output (1 day).**
5. **Symbol index (1 day).**
6. **Text macros (½ day).**
7. **PDF runner (½ day).**
8. **Preview server + watcher + overlay (2 days).**
9. **Sourcepos at block granularity + IntelliJ adapter (1 day).**
10. **Synctex bridge with .tex↔.adoc map (1–2 days).**
11. **Example doc (½ day).**

**Total estimate: ~3 weeks**, dominated by the LaTeX converter.

## Open questions / risks

- **No native LaTeX backend**: building one is the central cost. Existing community projects (`asciidoctor-latex`) are stale and partial; safer to start from scratch using the Asciidoctor.js extension API rather than fork.
- **Inline source positions**: Asciidoctor's AST is block-oriented for positions. Inline jump-to-source is best-effort.
- **Asciidoctor.js performance**: Opal-compiled Ruby; medium docs are fast, but very large books might be 1–3 s rebuilds. Acceptable for preview.
- **AsciiDoc syntax learning curve**: less familiar to most users than Markdown, but unambiguous and well-specified.
- **Math macro placement**: MathJax expects macros configured *before* it loads. Use a custom HTML postprocessor to inject the `<script>` early in `<head>`.
- **Ruby/Opal interop in errors**: stack traces may surface Opal internals. Wrap calls with a clean error layer.
