# Plan: Typst

**Verdict on fit:** Worst fit of the candidates for your stated requirements, because **Typst's LaTeX output is not a goal of the project**. Typst is a modern, fast, programmable typesetter that targets PDF natively, with SVG and (very experimental) HTML output. It does not generate LaTeX. To use Typst for your project, we'd have to:
1. Use Typst for everything LaTeX would normally do (i.e., abandon LaTeX as a target and have PDF directly from Typst — *fast* and *high quality*, but loses "LaTeX as output");
2. OR write a Typst → LaTeX translator (an unfunded, hard project — Typst's semantics don't map cleanly to LaTeX).

I describe **option 1** below as the realistic Typst plan, and explain why option 2 isn't recommended. Pick Typst only if you'd be willing to drop the "LaTeX output" requirement.

## What Typst already gives you

- **Programmable language** (first-class). Functions, variables, closures, modules — exactly "program your text in a real language."
- **Fast incremental compilation**: Typst is built for sub-100 ms recompile. The fastest live preview of any candidate.
- **PDF output**: native, fast, idiomatic. Includes hyperref-style links, references, indices.
- **HTML output**: experimental as of 0.13 (May 2025). Improving but not production. SVG export also available.
- **Math**: native, syntactically close to LaTeX math but cleaner. Macros (`#let` bindings) are trivial.
- **Conditionals**: native (`#if flag { … }`).
- **Includes**: `#include "chapter1.typ"` native.
- **Modules**: `#import` native.
- **Templates / styles**: page layout, document classes, theming.

Many "we have to build it" pieces in other plans are free here. The cost is the LaTeX output gap.

## Tech stack

- **Language:** Typst (latest stable, ≥ 0.13)
- **Compiler:** `typst` CLI (Rust binary, single static executable)
- **Authoring format:** `.typ` files
- **PDF output:** native (`typst compile`)
- **HTML output:** `typst compile --format html` (experimental — usable only for simple docs; may not satisfy "live preview via HTML")
- **LaTeX output:** **not supported.** See "Option 2" below.
- **Live preview:** `typst watch` (built-in, sub-100 ms recompile), or third-party `tinymist` (Typst LSP + preview server)
- **Build orchestration:** TypeScript Node CLI for niceties (config validation, jump-to-source wiring)

## Project layout

```
typst/
  package.json                # node wrapper
  src/
    cli.ts
    preview/
      server.ts               # wraps typst watch, adds jump-to-source
      jump.ts
      overlay.ts
    config/
      schema.ts
      load.ts
  paper.typ                   # main document
  lib/
    formula.typ
    macros.typ
    conditionals.typ
    text-macros.typ
    symbol-index.typ
  sections/
    intro.typ
    method.typ
  math-macros.typ
  mdpub-config.typ
```

## How requirements map to Typst (without LaTeX output)

### Programmable text — native
Typst is your dream language for this requirement. Define functions, compose, abstract.

### Pretty, configurable LaTeX — **NOT MET**
This is the hard fail. Mitigations:
- **Drop the requirement**: Typst PDF is high quality and configurable (`#set page(...)`, `#set text(...)`, `#show: …`). Document classes are emulated with templates (`scrartcl`-like = `#set page(...)` + a custom show rule).
- **Or build a Typst→LaTeX translator** (Option 2, discouraged — see below).
- **Or use LaTeX side-by-side** with Typst as the live-preview front-end and LaTeX as an alternate backend, sharing no source — discouraged, defeats the purpose.

### PDF — best in class
`typst compile paper.typ paper.pdf`. Fast, deterministic, no LaTeX install required.

### HTML
`typst compile --format html`. Experimental: limited support for complex layouts, math may render via SVG embedded in HTML. **For live preview**, an HTML iframe pointed at the PDF (browsers render PDFs) is often a better UX than waiting for Typst HTML to stabilise. Or, use SVG export and embed: high fidelity but heavy.

### `formula(...)`
```typst
#let formula(body, display: false, label: none) = {
  // register symbol (via a state)
  state("mdpub-symbols", ()).update(syms => syms + extract-symbols(body))
  if display { $ #body $ } else { $#body$ }
}
```

Symbol extraction is regex over the Typst math AST (Typst math is its own syntax, not LaTeX). If LaTeX-syntax formulas are required (e.g. you want to copy-paste LaTeX), use `#mitex` (third-party Typst package that parses LaTeX math).

### Math macros — native
```typst
#let norm(x) = $lr(||#x||)$
```

Just a Typst function. **Shared with LaTeX-MathJax?** Not possible without a translator. If LaTeX/HTML targets are dropped, this is no problem — `norm` is the canonical definition.

### Conditionals
```typst
#let flags = (full: true, draft: false)
#if flags.full [
  The full version contains the proof.
]
```

Flags via CLI: `typst compile --input flag-full=true paper.typ` (or via a config import).

### Multi-file include
`#include "sections/intro.typ"` and `#import "math-macros.typ": *`. Native.

### Text macros
Just Typst functions:
```typst
#let disclaimer = [_Draft._ Do not circulate.]
```

### Symbol index
Built with Typst's state/metadata system:
```typst
#let symbol-index() = {
  let syms = state("mdpub-symbols", ()).final()
  table(columns: 2, ..syms.map(s => (s.symbol, s.meaning)))
}
```

### Live preview
`typst watch paper.typ paper.pdf` rebuilds in <100 ms on save; the PDF is auto-reloaded by any viewer that supports it. For HTML preview, a small HTTP server hosts the PDF (or the SVG export) and refreshes via WS.

### Jump-to-source
Typst supports `--make-deps` for dependency files, and the PDF includes source locations as link annotations (used by `tinymist` for IDE preview-source navigation). Two routes:
- **PDF reverse search**: Typst PDFs include source-pos annotations. A small Node server reads these (via `pdf-lib` or `mupdf`) on PDF clicks and routes to `IntelliJAdapter`.
- **`tinymist` LSP**: third-party Typst LSP provides preview ↔ source navigation. We could piggyback by talking to it.

Editor adapter shape same as other plans; `IntelliJAdapter` calls `http://localhost:63342/api/file/...`.

## Authoring example (Typst-native, no LaTeX)

`paper.typ`:

```typst
#import "lib/formula.typ": formula
#import "math-macros.typ": *
#import "lib/conditionals.typ": when-flag
#import "lib/symbol-index.typ": symbol-index

#set document(title: "My Paper")
#set page(paper: "a4", margin: 2cm)
#set text(size: 11pt)

= Introduction

We define the operator #formula($T$) acting on #formula(norm($v$)).

#when-flag("full", [
  The full version contains the proof.
  #include "sections/proof.typ"
])

= Notation
#symbol-index()
```

## Why Option 2 (Typst → LaTeX) is not recommended

A Typst-to-LaTeX translator would need to:
- Map Typst's content model (paragraphs, blocks, "set rules", "show rules", state, locate) to LaTeX semantics. Show rules and state in particular have no LaTeX analogue.
- Reimplement Typst's layout decisions in LaTeX (different line-breaking, different float algorithm). Layout fidelity would be approximate at best.
- Translate Typst math syntax to LaTeX math.
- Track and translate package equivalences (Typst's `cetz`, `fletcher`, etc., have no LaTeX equivalents).

This is a multi-month research-grade project. The Typst community has not produced such a tool. I do not recommend.

## Implementation phases (Option 1, Typst-native PDF + experimental HTML)

1. **Project skeleton (½ day)** — directory layout, hello-world Typst, `typst watch`.
2. **Core lib: `formula`, `math-macros`, `conditionals`, `text-macros`, `symbol-index` as Typst modules (1–2 days).**
3. **Configurable document class emulation (templates) (1 day).**
4. **HTML preview server (1 day) — PDF iframe in browser with WS reload, since Typst HTML is unstable.**
5. **Jump-to-source: PDF annotation reader + IntelliJ adapter (2 days).**
6. **Node CLI wrapper for niceties (½ day).**
7. **Example doc (½ day).**

**Total: ~1 week**, *if* the LaTeX output requirement is dropped. Otherwise: don't pick this stack.

## Open questions / risks

- **LaTeX output**: hard absent. The user's stated requirement (`Converting to LaTeX source`) is not satisfiable. Confirm with the user whether this requirement is hard or soft.
- **HTML output**: experimental. For real HTML deliverables (not just preview), Typst is not yet ready. Mitigation: serve PDF or SVG.
- **Ecosystem**: Typst is young (first release 2023). Packages (`typst-universe`) growing fast but smaller than LaTeX/CTAN. Bibliography support is solid (CSL); deep typesetting niceties may need workarounds.
- **MathJax shared macros**: irrelevant — no MathJax in Typst PDF. If HTML output stabilises, Typst can emit math as MathML, sidestepping MathJax.
- **Programmability ceiling**: Typst is more programmable than any markup language, but less than a general-purpose host (no shelling out, no arbitrary I/O). Won't matter for document logic; would matter if you wanted to call an external service from a tag.
- **Tooling — `tinymist`**: third-party Typst LSP gives IDE-quality experience and live preview with source navigation. Worth investigating before reimplementing.
- **Bottom line**: Typst is the right tool when you want a *better LaTeX replacement* and don't need LaTeX-the-language as an output. It's the wrong tool when LaTeX output is a requirement.
