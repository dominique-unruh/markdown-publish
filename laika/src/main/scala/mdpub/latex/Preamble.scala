package mdpub.latex

import mdpub.macros.MathMacroSet
import mdpub.MdpubConfig

object Preamble {

  /** Build a complete LaTeX preamble (everything from `\documentclass` up to `\begin{document}`)
    * from the config plus the math-macro registry. The renderer appends body + `\end{document}`. */
  def build(cfg: MdpubConfig, macros: MathMacroSet, extraPackages: Set[String]): String = {
    val sb = new StringBuilder

    val classOpts = if (cfg.latex.classOptions.isEmpty) ""
                    else cfg.latex.classOptions.mkString("[", ",", "]")
    sb.append(s"\\documentclass$classOpts{${cfg.latex.documentClass}}\n")

    val allPackages = (cfg.latex.packages ++ extraPackages.map(p => (p, Nil)))
      .groupBy(_._1).view.map { case (name, group) =>
        (name, group.flatMap(_._2).distinct)
      }.toMap

    allPackages.foreach { case (name, opts) =>
      val optStr = if (opts.isEmpty) "" else opts.mkString("[", ",", "]")
      sb.append(s"\\usepackage$optStr{$name}\n")
    }

    if (cfg.latex.preamble.nonEmpty) {
      sb.append(cfg.latex.preamble.stripLineEnd)
      sb.append('\n')
    }

    val macroSrc = macros.latexPreamble
    if (macroSrc.nonEmpty) sb.append(macroSrc)

    sb.append("\\begin{document}\n")
    sb.toString
  }

  val docEnd: String = "\n\\end{document}\n"
}
