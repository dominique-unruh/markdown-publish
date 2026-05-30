package mdpub.macros

import com.typesafe.config.{ Config, ConfigFactory }
import scala.jdk.CollectionConverters.*
import java.io.File

final case class MathMacro(name: String, arity: Int, latex: String) {

  /** `\newcommand{\foo}[N]{body}` */
  def newCommand: String =
    if (arity == 0) s"\\newcommand{\\$name}{$latex}"
    else s"\\newcommand{\\$name}[$arity]{$latex}"

  /** MathJax `tex.macros` entry, JSON-shaped. */
  def mathJaxEntry: String =
    if (arity == 0) s""""$name": "${escapeJson(latex)}""""
    else s""""$name": ["${escapeJson(latex)}", $arity]"""

  private def escapeJson(s: String): String =
    s.flatMap {
      case '\\'                            => "\\\\"
      case '"'                             => "\\\""
      case '\n'                            => "\\n"
      case c if c.isControl                => f"\\u${c.toInt}%04x"
      case c                               => c.toString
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

  /** MathJax window.MathJax config object. */
  def mathJaxConfig: String =
    s"""window.MathJax = {
       |  tex: {
       |    inlineMath: [["\\\\(", "\\\\)"]],
       |    displayMath: [["\\\\[", "\\\\]"]],
       |    macros: {
       |      ${macros.map(_.mathJaxEntry).mkString(",\n      ")}
       |    }
       |  },
       |  chtml: { fontURL: "https://cdn.jsdelivr.net/npm/mathjax@3/es5/output/chtml/fonts/woff-v2" }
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
