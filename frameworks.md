# Frameworks considered

This document describes each of the underlying frameworks we evaluated as a
foundation for the project (the multi-output, programmable, math-aware doc
toolkit described in `plan.md`). For each: a one-paragraph **architecture and
philosophy**, **pros and cons specifically for our requirements**, and a
sober **adoption / maintenance / longevity** read. Adoption and maintenance
claims are sourced (see end of file).

Sections that match a subfolder name (`asciidoctor/`, `laika/`, `mdx-unified/`,
`pandoc/`, `pollen/`, `quarto/`, `scribble/`, `typst/`) each have a `PLAN.md`
that goes into more concrete implementation detail; this file is the higher-
level comparison.

The implementations actually built in this repo are **mdx-unified**, **laika**,
and **quarto**; the other frameworks are described from the PLAN-level analysis
plus public sources.

---

## Pandoc

**Architecture.** Haskell library + CLI. A central typed AST (`Pandoc =
[Block]` with nested `Inline`) with many readers (Markdown, RST, LaTeX, HTML,
Org, AsciiDoc, …) and many writers (LaTeX, HTML, EPUB, PDF-via-LaTeX, DOCX,
ODT, …). Extensions are written as **Lua filters** that walk the AST. Pandoc
itself is "convert format A to format B"; everything author-facing is in the
markup itself plus a fixed set of metadata fields.

**Pros for this project.**
- The most battle-tested LaTeX writer in existence; HTML writer is excellent too.
- The AST is well-documented and stable.
- Lua filter API is simple and well-understood; vast existing-filter corpus.
- Reading native math (`$…$`, `\(…\)`) is built in.

**Cons for this project.**
- "Program your document in a host language" is *only* possible via Lua
  filters, and Lua filters operate on the AST, not on source. You can't write
  rich author-side expressions the way you can with MDX/JSX, Pollen tags, or
  Scribble forms.
- No built-in live preview — you'd build one on top.
- No notion of conditionals or includes at the markup level; you add them with
  Lua filters and shortcodes (or use Quarto).
- Library API is Haskell-only; from any other language you either subprocess
  the CLI or shell out to `pandoc-server`.

**Adoption / maintenance / longevity.**
- **Adoption:** Ubiquitous. Underlies Quarto, Jupyter Book, Hugo's content
  conversion, GitBook, RMarkdown, almost every "convert this academic paper"
  pipeline.
- **Maintenance:** John MacFarlane has maintained it since 2006; now joined by
  a small team. Active 1–3-month release cadence — most recent is
  **pandoc 3.10 (June 2026)**, preceded by 3.9.0.2 (March 2026), 3.9 (Feb
  2026), 3.8.3 (Dec 2025). [^pandoc-releases]
- **Longevity:** Effectively forever. Pandoc is foundational infrastructure
  that other tools build on; it's not going to disappear in the next 10 years.

---

## Quarto

**Architecture.** A CLI that wraps Pandoc + computational engines (Jupyter,
Knitr, Julia) + a preview server + a project model + an extension system on top
of Lua filters and shortcodes. Templates and theming sit between Pandoc's
output and the user. The single `quarto` binary bundles Pandoc, a Chromium for
PDF/preview rendering, and substantial Lua and JS plumbing.

**Pros for this project.**
- Almost everything we want is built-in: `$…$` math, includes (`{{< include >}}`),
  conditional content (`::: {.content-visible when-meta=…}`), live preview
  with WS reload, multi-format render (HTML, PDF, EPUB, DOCX, …), MathJax,
  KaTeX, configurable LaTeX templates.
- Customising the LaTeX preamble is well-supported: `include-in-header`,
  `template-partials`, or a full `template:` override.
- Shortcodes are the natural extension point; they can branch on output format
  to emit different content for HTML vs PDF.
- Excellent integration story for interactive HTML widgets (Observable,
  htmlwidgets, OJS, etc.).

**Cons for this project.**
- Highly opinionated about HTML chrome (Bootstrap-based theme, sidebar/TOC).
  Stripping or replacing it is possible but a real commitment.
- No library API — everything is a subprocess. Your project becomes "things you
  can do with `quarto render` and a CLI wrapper".
- Source positions require Pandoc's `+sourcepos`, which is only on the
  `commonmark_x` reader — which breaks Quarto's shortcode placeholders (we hit
  this and had to fall back to a pre-render line scan).
- The HTML page chrome bakes in Quarto-specific scripts/CSS that occasionally
  conflict with custom JS overlays.

**Adoption / maintenance / longevity.**
- **Adoption:** Very popular in scientific computing — especially among
  R/Python data analysis communities. The de facto successor to RMarkdown.
- **Maintenance:** Funded and developed by **Posit, PBC** (formerly RStudio).
  J.J. Allaire is on the team. Posit has signed the Open Source Pledge with
  $493 K of upstream contributions in the last 12 months. The release cadence
  is intense: stable line **v1.9.38 (May 2025)** with the v1.10.x preview
  shipping every few days (v1.10.11 on June 10, 2025). [^quarto-releases]
  [^posit-funding]
- **Longevity:** Very likely to remain active for 5+ years. Posit has a
  commercial reason to support it (it underpins Quarto Pub and integrates
  tightly with RStudio). Risk: Posit-strategy changes could shift priorities,
  but Quarto already has enough community adoption to outlive any single
  backer.

---

## MDX + unified

**Architecture.** MDX is "Markdown + JSX in the same file"; `unified` is the
underlying AST pipeline (`remark` for Markdown, `rehype` for HTML, `recma` for
JS, and the corresponding `mdast` / `hast` / `estree` ASTs). The pipeline
is a sequence of plugins that transform the tree, and you can drop in or out
at any layer. JSX in MDX gets compiled to function calls against a configurable
JSX runtime, so you can hijack `jsx()` to return your own AST nodes instead of
React elements (which is exactly what we did in `mdx-unified/`).

**Pros for this project.**
- "Program your document in a host language" is its first-class story. You can
  `import` things, embed JS expressions, write components with arguments.
- Plugin ecosystem is vast: `remark-math`, `remark-directive`, `rehype-mathjax`,
  GFM tables, syntax highlighting, citations — all off-the-shelf.
- TypeScript ergonomics if you want them.
- Render pipeline is decoupled from React; we used the JSX runtime to produce
  our own AST and emit LaTeX from it.

**Cons for this project.**
- LaTeX output is not a first-class concern of the ecosystem; you typically
  write your own writer (we did, ~190 LoC).
- Multi-format requires careful management of "which JSX components map to
  what in each target." There's no built-in `when-format="latex"` like Quarto
  has.
- Heavy dependency tree (Node + ~50 packages even for a small project).
- Source positions are excellent on the parsing side (every `mdast`/`hast`
  node carries `position`), but you have to plumb them yourself through the
  custom render and into the rendered HTML for jump-to-source.

**Adoption / maintenance / longevity.**
- **Adoption:** Very wide — Next.js, Docusaurus, Astro, Gatsby all use MDX.
  `unified` and `remark` are used even further afield (Prettier, npm tooling,
  etc.). The unified collective spans **312 OSS projects / 478 packages /
  7.5 B npm downloads per month**. [^unified-stats]
- **Maintenance:** Multi-maintainer but with **Titus Wormer** central to the
  whole stack (he authored `unified`, `remark`, `rehype`, `retext`). Cadence
  has slowed at the individual-package level: `mdx-js/mdx@3.1.1` shipped
  **August 2024** with no public releases since; `remarkjs/remark@15.0.0`
  shipped September 2024 with only a `remark-cli` patch in April 2025.
  [^mdx-releases] [^remark-releases] So the *MDX compiler* and *core remark*
  are in "stable, occasional fixes" mode rather than active feature growth,
  even though dependent plugins keep shipping.
- **Longevity:** Very likely 10+ years given how embedded both MDX and
  `unified` are in modern JS web tooling. The slowed cadence is a "feature
  complete + maintenance" signal, not a "dying" signal — but if you depend
  on aggressive new feature flow, expect to wait.

---

## Laika

**Architecture.** Pure Scala documentation toolkit. Defines its own AST,
its own parsers for Markdown / reStructuredText / HOCON-ish config, multiple
writers (HTML, EPUB, XSL-FO → PDF), themes (the built-in Helium), and a
fairly rich extension model: **directives** (`@:foo { … }`), **rewrite
rules** running in named phases (Build / Resolve / Render), **render
overrides**, and **template partials**. There's a separate `laika-preview`
module providing an http4s-based live preview server.

**Pros for this project.**
- Real Scala API — not a subprocess. You can call into it from any JVM
  application.
- The directive + rewrite-rule architecture maps cleanly to "I want to add
  custom syntax that does X."
- The AST is rich enough to express most of what Pandoc can.
- Multi-document tree model is well thought through if you have many files.

**Cons for this project.**
- **No LaTeX writer.** Laika's PDF goes through XSL-FO/FOP, not LaTeX. To get
  "pretty configurable LaTeX" we wrote our own `RenderFormat[Formatter]`
  (~190 LoC for ~30 AST nodes).
- No native math. Math is "your problem" — we added our own `$…$` / `$$…$$`
  parsers and a `MathSpan`/`MathBlock` AST.
- Source positions are tracked internally during parsing but **not** preserved
  on most AST nodes. Reaching MDX-style character-level jump-to-source would
  mean forking Laika's parsers.
- The community is small; Stack Overflow signal is thin.

**Adoption / maintenance / longevity.**
- **Adoption:** Niche, mostly within the Scala/typelevel ecosystem. Used by a
  number of Scala library docsites (http4s, parts of the Typelevel ecosystem).
  Outside Scala, essentially unknown.
- **Maintenance:** Lives under the typelevel org (a respected Scala
  community group), but **Jens Halm** is the dominant code author. Most recent
  release on Scaladex is **1.2.1 (November 2024)** [^laika-release]; our
  project depends on **1.3.2**.
- **Longevity:** Likely to remain functional for 5+ years if the maintainer
  stays interested. The typelevel umbrella offers some resilience (other
  community members could in principle take over), but in practice the
  bus factor is 1. Outside of Scala-ecosystem documentation it's hard to
  recommend as new-project infrastructure.

---

## Asciidoctor (Asciidoctor.js)

**Architecture.** Ruby implementation (with `Asciidoctor.js` as an Opal-
compiled JavaScript port and `AsciidoctorJ` as a JVM wrapper). Parses
**AsciiDoc** markup into an AST and converts it via **backends** (built-in:
HTML5, DocBook, manpage; via gems: PDF via Prawn, EPUB, reveal.js). The
extension API is Ruby classes; you can register block macros, inline macros,
block processors, tree processors, and a converter ("backend").

**Pros for this project.**
- AsciiDoc has **native** conditionals (`ifdef::`/`ifndef::`/`ifeval::`),
  **native** include (`include::`), attributes, and a structured block
  syntax — all of these features come for free without writing extensions.
- The converter abstraction is clean: you write one class per output format.
- DocBook backend gives you a pivot to nearly anything via DocBook XSLT.
- Big maturity advantage for technical documentation.

**Cons for this project.**
- **No first-party LaTeX backend.** Official PDF goes through Prawn (a Ruby
  PDF library). Writing an `Asciidoctor LaTeX` converter from scratch is
  ~800–1200 LoC of converter code. (Same shape of problem as Laika.)
- AsciiDoc syntax is less familiar than Markdown for many users. The learning
  curve isn't huge but it's real.
- Ruby (or Asciidoctor.js, which is Opal-transpiled Ruby) is the host
  language — feels heavy from a TypeScript/Scala perspective.
- The "program your document" story is weaker than MDX/Pollen/Scribble:
  extensions are Ruby classes, not document-level expressions.

**Adoption / maintenance / longevity.**
- **Adoption:** Heavy in **technical documentation** specifically — many
  major open-source projects publish docs in AsciiDoc (Kubernetes, OpenJDK,
  Spring, large parts of Eclipse). Less common outside that niche. The
  AsciiDoc syntax itself is being standardised through the **Eclipse
  AsciiDoc Working Group**. [^asciidoc-wg]
- **Maintenance:** Led by **Dan Allen** and **Sarah White**, with **898
  contributors and participants** listed on the project site [^asciidoctor-contributors].
  Cadence is variable: `v2.0.22` (March 2024), `v2.0.23` (May 2024), then
  a 7-month gap, then a cluster of three releases in October 2025
  (`v2.0.24` → `v2.0.26`). [^asciidoctor-releases] Reads as "bug-fix only on
  the 2.0 line while 2.1 development happens in branch."
- **Longevity:** Very likely 5–10+ years. Eclipse Foundation governance plus
  a clear niche keeps it alive. Not high-growth, but stable and unlikely to
  collapse.

---

## Pollen

**Architecture.** Racket-based publishing system by Matthew Butterick.
Documents are Racket programs — every "tag" (`◊foo{bar}`) is a function
call you define. Output is X-expressions (Racket's tree representation of
SXML), which can be rendered to HTML, or to anything else you write a
converter for. Designed for the "this is a typography-grade book" use case
(it powers *Practical Typography* and *Beautiful Racket*).

**Pros for this project.**
- "Program your document in a host language" taken to its logical extreme:
  every author-side construct is a Racket function. Racket's macro system
  gives you arbitrarily deep DSL embedding.
- X-expression output is a clean, easy-to-walk tree.
- Conditionals, includes, macros — all are just Racket. No DSL needed.

**Cons for this project.**
- **HTML-centric by default.** Multi-output (LaTeX, PDF) requires writing
  your own renderer; there's no canonical one.
- Math has no built-in support; you'd write it yourself.
- Racket is **not** on the stated language list (Scala/TypeScript/Java).
  Onboarding cost is real.
- Live preview is rudimentary (file watcher + reload, no SSE/WS).
- Source-position info from Racket's reader is good in principle but you have
  to plumb it.

**Adoption / maintenance / longevity.**
- **Adoption:** Small but devoted community, mostly around Butterick's books
  and a few professional writers. Visible on Hacker News occasionally; not on
  most "doc toolkit" shortlists.
- **Maintenance:** **The GitHub mirror was archived (read-only) on March 3,
  2025** [^pollen-archived]. Active development continues on
  `gitlab.com/mbutterick/pollen` and `git.matthewbutterick.com/mbutterick/pollen`
  per the README, but pace has visibly slowed; Butterick himself describes
  the project as "arguably feature complete and stable." It is effectively
  a one-person project.
- **Longevity:** Will keep working as long as Racket itself does (15–20+
  years likely). Won't grow new features without Butterick's involvement.
  Bus factor 1 for the framework's direction. If you adopt Pollen now you
  are accepting "what's there is what you get."

---

## Scribble

**Architecture.** Racket's official documentation tool, used to write all the
Racket documentation. Documents are Racket programs (similar to Pollen) but
with a stricter, more "document-oriented" tag set. Built-in writers for HTML,
LaTeX, plain text, and Markdown. Designed by Felleisen et al.; conceptually
the closest thing to "a programming language *for* documents" that exists.

**Pros for this project.**
- The most natural fit for "program your document in a host language." Every
  syntactic form is a function you can define / redefine / extend.
- **Multi-output is first-class** — Scribble ships with an HTML renderer, a
  LaTeX renderer, a plain-text renderer, and a Markdown renderer.
- Math support via the `prefab` math forms; can be extended.
- Excellent at handling complex documents with cross-references, footnotes,
  glossaries (it does Racket's official manuals after all).

**Cons for this project.**
- **Racket dependency** is the deal-breaker for most teams not already on
  Racket. Onboarding is large.
- Smaller community than Pollen even (Pollen is on more "things to try"
  lists; Scribble is mostly "Racket developers writing Racket docs").
- The LaTeX renderer is functional but not as polished/customizable as
  Pandoc's; customising the preamble involves digging.
- Live preview is basic.

**Adoption / maintenance / longevity.**
- **Adoption:** Used to write 100% of Racket's docs. Nearly invisible outside
  that.
- **Maintenance:** The Racket core team (PLT) maintains it. **Racket v8.18
  (August 2025)** included Scribble HTML-output improvements for modern
  web-standards compliance [^racket-818]. Current Scribble version is
  9.2.0.3 with Matthew Flatt as the named author. So it's actively
  maintained as part of Racket itself.
- **Longevity:** As long as Racket exists. Racket has been around since 1995
  (as PLT Scheme) and shows no signs of stopping, so Scribble will be around
  20+ years. But also unlikely to gain mind-share outside Racket-land.

---

## Typst

**Architecture.** A new (compiler open-sourced 2022, public ~2023)
typesetting system written in **Rust**, designed as a modern LaTeX
replacement. Has its own markup-ish language with embedded scripting, its
own typesetting engine (no LaTeX involved), and compiles directly to PDF,
SVG, or PNG. HTML output is in active development behind a feature flag.

**Pros for this project.**
- **Extremely fast** incremental compilation — typically <100 ms per
  recompile, making live preview essentially instant. The killer feature.
- Modern, well-thought-out syntax. Avoids LaTeX's accumulated warts.
- Built-in math typography. Conditionals, functions, packages are all
  language-level features.
- Active, well-funded development; growing standard library.

**Cons for this project.**
- **No LaTeX output.** Typst is its own typesetter; it does *not* generate
  LaTeX source. If "LaTeX output" is a hard requirement (it is in our plan),
  you'd either drop LaTeX as a target (let Typst produce PDF directly) or
  write a Typst → LaTeX translator (very hard; semantics don't map cleanly).
- **HTML output is experimental** as of 2026. Gated behind a `--features
  html` flag; the official roadmap calls it "still very incomplete… should
  not be used for production use cases" [^typst-html]. Project funded by
  NLnet's NGI0 Core Fund, so it's being actively worked on.
- The ecosystem (templates, packages) is small compared to LaTeX.
- The language is Typst-specific — you're not writing Rust or Python or
  TypeScript, you're writing Typst. Smaller transferable skill.

**Adoption / maintenance / longevity.**
- **Adoption:** Growing rapidly. **44 K GitHub stars**, "in use at over
  3,500 academic institutions worldwide" per the company [^typst-blog].
  Quarto already supports Typst as an output format.
- **Maintenance:** Backed by **Typst GmbH** (Berlin), founded in 2023 by
  Martin Haug, **team of 5** across three countries [^typst-tracxn].
  Revenue model is paid Pro/Enterprise tiers on top of the open compiler.
  Release cadence is steady: v0.13 (Feb 2025), v0.14 (Oct 2025), v0.14.2
  (Dec 2025), **v0.15.0-rc.1 (June 2026)** [^typst-releases].
- **Longevity:** Genuinely uncertain. Two scenarios:
  - **Bull case:** becomes the de-facto LaTeX successor over 10+ years.
    Commercial backing + active funded development + already-meaningful
    adoption make this plausible.
  - **Bear case:** plateaus at "popular among a vocal minority" like
    several previous LaTeX-replacement attempts (LyX, ConTeXt, SILE).
    Still pre-1.0 after 3+ years of public dev is a yellow flag, even if
    Rust's pre-1.0 had similar dynamics.

---

## Comparison table

| Framework | Real lang API | Native math | Native conditionals | Native includes | LaTeX writer | Live preview | Maintenance | Bus factor |
|---|---|---|---|---|---|---|---|---|
| **Pandoc** | Haskell only | yes | no (use filter) | no (use filter) | excellent | no | strong team, monthly releases | ~3 |
| **Quarto** | none (CLI only) | yes (via Pandoc) | yes (`when-meta`) | yes (`{{< include >}}`) | excellent (Pandoc) | yes (built-in) | corporate (Posit), days–weeks | ~10 |
| **MDX / unified** | Node/TS | via plugin | via directives/JSX | via JSX | DIY | DIY (Vite etc.) | multi-maintainer, slow | ~5 |
| **Laika** | Scala | DIY | via directive | via tree model or DIY | **none** (DIY) | built-in (`laika-preview`) | one-person, ~annual | 1 |
| **Asciidoctor** | Ruby / JS / JVM | partial | yes (`ifdef::`) | yes (`include::`) | **none** (DIY) | partial | Eclipse WG, irregular | ~3 |
| **Pollen** | Racket | DIY | yes (Racket) | yes (Racket) | DIY | rudimentary | one-person, archived mirror | 1 |
| **Scribble** | Racket | yes (basic) | yes (Racket) | yes (Racket) | built-in (basic) | basic | Racket core team | ~3 |
| **Typst** | Typst lang | yes (excellent) | yes | yes | **none** (and not coming) | yes (very fast) | startup-backed (Typst GmbH), ~quarterly | ~5 |

"Bus factor" is rough: how many people would have to walk away for the project
to functionally stall. It's the dimension most often overlooked when picking
infrastructure that you'll depend on for years.

## Verdicts at a glance

- **For "I want the most batteries-included Markdown-style tool that handles
  every concern":** Quarto. Caveat: opinionated chrome, CLI-only API.
- **For "I want to program my document in a real, modern language":** MDX +
  unified. Caveat: write your own LaTeX renderer; expect the core packages
  to be in stable-maintenance rather than feature-growth mode.
- **For "I want both, and don't mind JVM/Scala":** Laika. Caveat: write
  your own LaTeX renderer, accept bus-factor-1, lose some source-position
  fidelity.
- **For "I'll write my doc as a Lisp program":** Scribble (more
  document-oriented, actively maintained as part of Racket) is now the
  better bet than Pollen (whose GitHub mirror is archived).
- **For "I want fast, modern typesetting and PDF is fine":** Typst.
  Caveat: no LaTeX output, HTML still experimental.
- **For "I write technical docs and Markdown alternatives are OK":**
  Asciidoctor. Caveat: no LaTeX backend, Ruby-flavoured, irregular
  releases.
- **For "I'll roll my own and want the strongest format converter as a
  building block":** Pandoc + Lua filters. Caveat: extensions live in Lua,
  not in your host language.

---

## Sources

[^pandoc-releases]: [Pandoc GitHub Releases](https://github.com/jgm/pandoc/releases) — fetched June 2026, showing v3.10 (June 2026), v3.9.0.2 (March 2026), v3.9 (Feb 2026).

[^quarto-releases]: [Quarto CLI GitHub Releases](https://github.com/quarto-dev/quarto-cli/releases) — fetched June 2026; v1.9.38 (May 25 2025) is latest stable, v1.10.x prereleases through June 2025.

[^posit-funding]: [Posit's Pledge to Support Open Source](https://posit.co/blog/posit-pledge-to-support-open-source/) — Posit signed the Open Source Pledge with $493 K of upstream contributions in the prior 12 months. [Quarto FAQ](https://quarto.org/docs/faq/) confirms shared team with R Markdown including J.J. Allaire.

[^unified-stats]: [unified.js homepage](https://unifiedjs.com/) — 312 OSS projects, 478 packages, 7.5 B npm downloads per month for the unified collective.

[^mdx-releases]: [MDX GitHub Releases](https://github.com/mdx-js/mdx/releases) — most recent release v3.1.1 dated August 29, 2024; no public releases since.

[^remark-releases]: [Remark GitHub Releases](https://github.com/remarkjs/remark/releases) — `remark@15.0.0` shipped September 18, 2024; `remark-cli@12.0.1` shipped April 30, 2025.

[^laika-release]: [Laika on Scaladex](https://index.scala-lang.org/typelevel/laika) — most recent published 1.2.1 (November 2024); 1.3.2 is also available and is what we depend on.

[^asciidoc-wg]: [Eclipse AsciiDoc Working Group](https://asciidoc-wg.eclipse.org/) — governs AsciiDoc standardisation under the Eclipse Foundation.

[^asciidoctor-contributors]: [Asciidoctor Contributors page](https://asciidoctor.org/contributors/) — 898 contributors and participants listed.

[^asciidoctor-releases]: [Asciidoctor GitHub Releases](https://github.com/asciidoctor/asciidoctor/releases) — v2.0.22 (March 2024), v2.0.23 (May 2024), 7-month gap, v2.0.24–26 in October 2025.

[^pollen-archived]: [Pollen GitHub repo](https://github.com/mbutterick/pollen) — repository banner reads "Public archive — This repository was archived by the owner on Mar 3, 2025. It is now read-only." The README points to GitLab as the active mirror.

[^racket-818]: [Racket v8.18 release notes coverage](https://www.x-cmd.com/blog/250827/) — Scribble HTML output optimised for modern web-standards compliance in v8.18 (August 2025). Current Scribble manual at [docs.racket-lang.org/scribble/](https://docs.racket-lang.org/scribble/) lists Matthew Flatt as author of version 9.2.0.3.

[^typst-html]: [Typst HTML reference](https://typst.app/docs/reference/html/) and [HTML export tracking issue #5512](https://github.com/typst/typst/issues/5512) — "HTML export is currently under active development … only available for experimentation behind a feature flag." [NLnet HTML-export project page](https://nlnet.nl/project/Typst-HTML/) — funded via the NGI0 Core Fund.

[^typst-blog]: [Typst blog: "Two years and counting"](https://typst.app/blog/2025/future/) — "in use at over 3,500 academic institutions worldwide." [Typst GitHub repo](https://github.com/typst/typst) — currently ~44 K stars.

[^typst-tracxn]: [Tracxn company profile for Typst](https://tracxn.com/d/companies/typst/__A6I0zUllomOFtqLgrxQaZEo0zeSgkw3ZVkldmRKd44U) — Typst GmbH, Berlin, founded 2023 by Martin Haug, team of 5 across three countries; initial grant from TU Berlin.

[^typst-releases]: [Typst GitHub Releases](https://github.com/typst/typst/releases) — v0.13 (Feb 2025), v0.14 (Oct 2025), v0.14.2 (Dec 2025), v0.15.0-rc.1 (June 2026).
