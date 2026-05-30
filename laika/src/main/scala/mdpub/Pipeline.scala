package mdpub

import laika.api.{ MarkupParser, Renderer, Transformer }
import laika.ast.Path.Root
import laika.format.{ HTML, Markdown }

import mdpub.latex.{ LaTeXFormat, Preamble }
import mdpub.macros.MathMacroSet

import java.io.File
import scala.io.Source

/** The mdpub build pipeline, wrapped around Laika's standard `Transformer`/`Renderer` APIs.
  *
  *  The custom pre-processing, post-processing, render overrides, and directives all live
  *  inside [[MdpubBundle]]. This file just orchestrates file I/O and dispatches to the
  *  right Laika builder.
  *
  *  For HTML we use a `Transformer.from(Markdown).to(HTML).using(bundle).build`. For LaTeX
  *  we parse + render in two steps (the parser carries the bundle's hooks, the renderer
  *  uses our [[LaTeXFormat]]). After rendering, we prepend the LaTeX preamble built from
  *  `mdpub.conf` + the math macros + any packages the bundle discovered while walking math
  *  nodes (e.g. amsmath). */
final case class Build(
    htmlOut:  Option[String],
    latexOut: Option[String],
)

object Pipeline {

  def run(entry: File, cfg: MdpubConfig, macros: MathMacroSet,
          targets: Set[String]): Build = {
    val rawSrc  = readFile(entry)
    val baseDir = entry.getAbsoluteFile.getParentFile
    val bundle  = new MdpubBundle(baseDir, macros)

    val html =
      if (!targets.contains("html")) None
      else {
        val transformer = Transformer
          .from(Markdown)
          .to(HTML)
          .using(Markdown.GitHubFlavor)
          .using(bundle)
          .withConfigValue("mdpub.flags", cfg.flags: Seq[String])
          .build
        val body = transformer.transform(rawSrc, Root / entry.getName)
          .fold(err => sys.error(s"html: ${err.message}"), identity)
        Some(HtmlShell.wrap(body, cfg, macros, entry.getName))
      }

    val latex =
      if (!targets.contains("latex")) None
      else {
        val parser = MarkupParser
          .of(Markdown)
          .using(Markdown.GitHubFlavor)
          .using(bundle)
          .withConfigValue("mdpub.flags", cfg.flags: Seq[String])
          .build
        val doc = parser.parse(rawSrc, Root / entry.getName)
          .fold(err => sys.error(s"latex parse: ${err.message}"), identity)
        val renderer = Renderer.of(LaTeXFormat).build
        val body = renderer.render(doc)
          .fold(err => sys.error(s"latex render: ${err.message}"), identity)
        Some(Preamble.build(cfg, macros, bundle.requiredPackages) + body + Preamble.docEnd)
      }

    Build(html, latex)
  }

  private def readFile(f: File): String = {
    val s = Source.fromFile(f, "UTF-8")
    try s.mkString finally s.close()
  }
}

/** HTML page shell injecting MathJax config + math-macros. */
object HtmlShell {
  def wrap(body: String, cfg: MdpubConfig, macros: MathMacroSet, entryName: String): String = {
    val css        = cfg.html.css.map(url => s"""<link rel="stylesheet" href="$url"/>""").mkString("\n")
    val mathJaxCfg = macros.mathJaxConfig
    s"""<!doctype html>
       |<html lang="${cfg.html.lang}">
       |<head>
       |  <meta charset="utf-8"/>
       |  <title>${cfg.html.title}</title>
       |  <meta name="mdpub-entry" content="$entryName"/>
       |  $css
       |  <style>
       |    body { font: 16px/1.5 system-ui, sans-serif; max-width: 780px; margin: 2em auto; padding: 0 1em; }
       |    .mdpub-math-display { text-align: center; margin: 1em 0; }
       |    table { border-collapse: collapse; }
       |    th, td { border: 1px solid #ccc; padding: 4px 8px; }
       |    [id^="mdpub-line-"]:hover { outline: 1px dashed #88a; cursor: zoom-in; }
       |  </style>
       |  <script>$mathJaxCfg</script>
       |  <script src="${cfg.html.mathjaxUrl}" async></script>
       |</head>
       |<body>
       |$body
       |</body>
       |</html>
       |""".stripMargin
  }
}
