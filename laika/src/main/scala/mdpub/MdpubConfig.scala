package mdpub

import com.typesafe.config.{ Config, ConfigFactory }
import scala.jdk.CollectionConverters.*
import java.io.File

final case class LatexConfig(
    documentClass: String                  = "scrartcl",
    classOptions:  Vector[String]          = Vector("a4paper", "11pt"),
    packages:      Vector[(String, Vector[String])] = Vector(
      "amsmath" -> Vector.empty,
      "amssymb" -> Vector.empty,
      "hyperref" -> Vector("hidelinks"),
      "graphicx" -> Vector.empty,
      "ulem"   -> Vector("normalem"),
    ),
    preamble:      String                  = "",
    indent:        String                  = "  ",
    lineWidth:     Int                     = 100,
)

final case class HtmlConfig(
    title:  String         = "Document",
    lang:   String         = "en",
    css:    Vector[String] = Vector.empty,
    mathjaxUrl: String     = "https://cdn.jsdelivr.net/npm/mathjax@3/es5/tex-mml-chtml.js",
)

final case class PreviewConfig(
    port:   Int    = 5173,
    editor: String = "emacs",
)

final case class MdpubConfig(
    latex:   LatexConfig   = LatexConfig(),
    html:    HtmlConfig    = HtmlConfig(),
    preview: PreviewConfig = PreviewConfig(),
    flags:   Vector[String] = Vector.empty,
)

object MdpubConfig {

  val default: MdpubConfig = MdpubConfig()

  /** Loads `mdpub.conf` (HOCON). Keys: see [[default]]. Missing fields fall back to defaults. */
  def load(file: File): MdpubConfig = {
    if (!file.exists()) return default
    val cfg = ConfigFactory.parseFile(file).resolve()
    fromConfig(cfg)
  }

  def fromConfig(cfg: Config): MdpubConfig = {
    def s(path: String, fb: String): String =
      if (cfg.hasPath(path)) cfg.getString(path) else fb
    def i(path: String, fb: Int): Int =
      if (cfg.hasPath(path)) cfg.getInt(path) else fb
    def ss(path: String, fb: Vector[String]): Vector[String] =
      if (cfg.hasPath(path)) cfg.getStringList(path).asScala.toVector else fb

    val packages: Vector[(String, Vector[String])] =
      if (!cfg.hasPath("mdpub.latex.packages")) default.latex.packages
      else cfg.getList("mdpub.latex.packages").asScala.toVector.flatMap { v =>
        v.unwrapped() match {
          case s: String           => Some(s -> Vector.empty[String])
          case m: java.util.Map[?, ?] =>
            val name = m.get("name").toString
            val opts = Option(m.get("options")) match {
              case Some(l: java.util.List[?]) => l.asScala.toVector.map(_.toString)
              case _                          => Vector.empty[String]
            }
            Some(name -> opts)
          case _ => None
        }
      }

    val latex = LatexConfig(
      documentClass = s("mdpub.latex.documentClass", default.latex.documentClass),
      classOptions  = ss("mdpub.latex.classOptions", default.latex.classOptions),
      packages      = packages,
      preamble      = s("mdpub.latex.preamble", default.latex.preamble),
      indent        = s("mdpub.latex.indent", default.latex.indent),
      lineWidth     = i("mdpub.latex.lineWidth", default.latex.lineWidth),
    )

    val html = HtmlConfig(
      title      = s("mdpub.html.title", default.html.title),
      lang       = s("mdpub.html.lang", default.html.lang),
      css        = ss("mdpub.html.css", default.html.css),
      mathjaxUrl = s("mdpub.html.mathjaxUrl", default.html.mathjaxUrl),
    )

    val preview = PreviewConfig(
      port   = i("mdpub.preview.port", default.preview.port),
      editor = s("mdpub.preview.editor", default.preview.editor),
    )

    MdpubConfig(latex, html, preview, ss("mdpub.flags", default.flags))
  }
}
