package mdpub

import laika.api.{ MarkupParser, Renderer }
import laika.ast.Path.Root
import laika.format.{ HTML, Markdown }

import mdpub.latex.{ LaTeXFormat, Preamble }
import mdpub.macros.MathMacroSet

import java.io.File
import scala.io.Source

/** Build pipeline. Flow:
  *
  *   1. Construct the [[MdpubBundle]], build a Laika [[MarkupParser]] over it,
  *      then call [[MdpubBundle.setParser]] so the bundle's `@:include`
  *      directive can recurse into the same parser for AST-level inclusion.
  *   2. Parse the entry source.
  *   3. [[PostProcess.attachLineIds]] walks the AST in document order, assigns
  *      each anchorable top-level block `id="mdpub-line-IDX"` and builds a
  *      `Vector[(file, line)]` ordered by IDX. Blocks from included files keep
  *      their original file path via the `mdpub-src::FILE::LINE` style attached
  *      by the include directive.
  *   4. Run HTML render (Laika's HTML format + bundle's render overrides), then
  *      wrap with [[HtmlShell.wrap]] which adds MathJax, the math-macros
  *      config, and `window.mdpubLineMap` for the preview overlay.
  *   5. Run LaTeX render (custom [[LaTeXFormat]]), prepend a preamble assembled
  *      from `mdpub.conf` + macros + extra packages discovered during scanning. */
final case class Build(
    htmlOut:  Option[String],
    latexOut: Option[String],
    lineMap:  Vector[(String, Int)],
)

object Pipeline {

  def run(entry: File, cfg: MdpubConfig, macros: MathMacroSet,
          targets: Set[String]): Build = {
    val rawSrc     = readFile(entry)
    val baseDir    = entry.getAbsoluteFile.getParentFile
    val entryLines = SourceScan.scan(rawSrc)
    val entryPath  = entry.getCanonicalPath
    val bundle     = new MdpubBundle(baseDir, macros)
    val parser     = MarkupParser.of(Markdown)
      .using(Markdown.GitHubFlavor)
      .using(bundle)
      .withConfigValue("mdpub.flags", cfg.flags: Seq[String])
      .build
    bundle.setParser(parser)

    val doc = parser.parse(rawSrc, Root / entry.getName)
      .fold(err => sys.error(s"parse: ${err.message}"), identity)

    val html =
      if (!targets.contains("html")) None
      else {
        // attachLineIds is now run by the bundle's RootElement render override,
        // after @:include directives have resolved into actual content. The
        // render override also appends `<script>window.mdpubLineMap = …</script>`
        // to the body, so HtmlShell.wrap doesn't need the map separately.
        val htmlRenderer = Renderer.of(HTML).using(bundle).build
        val body = htmlRenderer.render(doc)
          .fold(err => sys.error(s"html render: ${err.message}"), identity)
        Some(HtmlShell.wrap(body, cfg, macros, entry.getName))
      }

    val latex =
      if (!targets.contains("latex")) None
      else {
        val texRenderer = Renderer.of(LaTeXFormat).using(bundle).build
        val body = texRenderer.render(doc)
          .fold(err => sys.error(s"latex render: ${err.message}"), identity)
        Some(Preamble.build(cfg, macros, bundle.requiredPackages) + body + Preamble.docEnd)
      }

    Build(html, latex, bundle.currentLineMap)
  }

  private def readFile(f: File): String = {
    val s = Source.fromFile(f, "UTF-8")
    try s.mkString finally s.close()
  }
}

/** HTML page shell. Injects MathJax config + math macros + `window.mdpubLineMap`
  * (used by the preview overlay's Ctrl+Shift+click handler to translate
  * `mdpub-line-IDX` back to `{file, line}`). */
object HtmlShell {
  def wrap(
      body: String,
      cfg: MdpubConfig,
      macros: MathMacroSet,
      entryName: String,
  ): String = {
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

  def lineMapToJson(m: Vector[(String, Int)]): String =
    m.map { case (f, l) =>
      s"""{"file":${jsonString(f)},"line":$l}"""
    }.mkString("[", ",", "]")

  private def jsonString(s: String): String =
    "\"" + s.flatMap {
      case '\\'             => "\\\\"
      case '"'              => "\\\""
      case '\n'             => "\\n"
      case c if c.isControl => f"\\u${c.toInt}%04x"
      case c                => c.toString
    } + "\""
}
