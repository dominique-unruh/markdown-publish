package mdpub.macros

import com.typesafe.config.{ Config, ConfigFactory }
import scala.jdk.CollectionConverters.*
import java.io.File

final case class MathMacro(name: String, arity: Int, latex: String) {

  /** `\newcommand{\foo}[N]{body}` */
  def newCommand: String =
    if (arity == 0) s"\\newcommand{\\$name}{$latex}"
    else s"\\newcommand{\\$name}[$arity]{$latex}"

  /** MathJax `tex.macros` entry, JSON-shaped.
    *
    * The body is wrapped in `\class{mdpub-macro-NAME}{...}` so the rendered HTML
    * elements carry the macro name as a CSS class — the preview overlay reads that
    * class on click to look up [[name]] in `window.mdpubMacros` and show a popup.
    * Requires `[tex]/html` to be loaded in the MathJax config. */
  def mathJaxEntry: String = {
    val wrapped = s"\\class{mdpub-macro-$name}{$latex}"
    if (arity == 0) s""""$name": "${MathMacro.escapeJson(wrapped)}""""
    else s""""$name": ["${MathMacro.escapeJson(wrapped)}", $arity]"""
  }

  /** Entry for `window.mdpubMacros[name]`, JSON-shaped. */
  def mdpubMacroEntry: String =
    s""""$name": { "name": "\\\\$name", "latex": "${MathMacro.escapeJson(latex)}", "arity": $arity, "label": "macro \\\\$name" }"""
}

object MathMacro {
  def escapeJson(s: String): String =
    s.flatMap {
      case '\\'             => "\\\\"
      case '"'              => "\\\""
      case '\n'              => "\\n"
      case c if c.isControl => f"\\u${c.toInt}%04x"
      case c                => c.toString
    }
}

final case class MathMacroSet(macros: Vector[MathMacro]) {
  private val byName: Map[String, MathMacro] = macros.iterator.map(m => m.name -> m).toMap

  def lookup(name: String): Option[MathMacro] = byName.get(name)

  /** Which macros are referenced by the given latex source? */
  def usedIn(latex: String): Vector[MathMacro] = {
    val matched = MathMacroSet.MacroRef.findAllMatchIn(latex).map(_.group(1)).toSet
    macros.filter(m => matched(m.name))
  }

  /** Latex preamble: every macro emitted as \newcommand. */
  def latexPreamble: String =
    if (macros.isEmpty) ""
    else macros.map(_.newCommand).mkString("\n") + "\n"

  /** MathJax `window.MathJax` config object. Loads `[tex]/html` so `\class{…}{…}`
    * (used to tag rendered macro output for the click-to-popup feature) works. */
  def mathJaxConfig: String =
    s"""window.MathJax = {
       |  loader: { load: ["[tex]/html"] },
       |  tex: {
       |    packages: { "[+]": ["html"] },
       |    inlineMath: [["\\\\(", "\\\\)"]],
       |    displayMath: [["\\\\[", "\\\\]"]],
       |    macros: {
       |      ${macros.map(_.mathJaxEntry).mkString(",\n      ")}
       |    }
       |  },
       |  chtml: { fontURL: "https://cdn.jsdelivr.net/npm/mathjax@3/es5/output/chtml/fonts/woff-v2" }
       |};""".stripMargin

  /** A JS object literal `window.mdpubMacros = {…}` mapping bare macro name → entry the
    * preview's overlay uses for the click-popup. */
  def mdpubMacrosObject: String =
    s"""window.mdpubMacros = {
       |  ${macros.map(_.mdpubMacroEntry).mkString(",\n  ")}
       |};""".stripMargin
}

object MathMacroSet {
  val empty: MathMacroSet = MathMacroSet(Vector.empty)

  private val MacroRef = """\\([a-zA-Z]+)""".r

  /** Load from a HOCON file with the shape:
    *  {{{
    *  math.macros = [
    *    { name = "norm", arity = 1, latex = "\\lVert#1\\rVert" }
    *    ...
    *  ]
    *  }}}
    */
  def loadHocon(file: File): MathMacroSet = {
    if (!file.exists()) return empty
    val cfg: Config = ConfigFactory.parseFile(file)
    if (!cfg.hasPath("math.macros")) return empty
    val items = cfg.getConfigList("math.macros").asScala.toVector
    MathMacroSet(items.map { c =>
      MathMacro(
        name  = c.getString("name"),
        arity = if (c.hasPath("arity")) c.getInt("arity") else 0,
        latex = c.getString("latex"),
      )
    })
  }
}
