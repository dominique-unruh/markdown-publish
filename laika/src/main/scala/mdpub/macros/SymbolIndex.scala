package mdpub.macros

import scala.collection.mutable

/** Extracts and accumulates LaTeX "symbols" from math sources for the symbol index table.
  * Heuristic: take `\foo`, `\bar` macro invocations and single-letter `\\R` etc., skipping a
  * blacklist of structural commands. */
final class SymbolIndex {
  private val entries = mutable.LinkedHashMap.empty[String, SymbolIndex.Entry]

  def add(latex: String, macroSet: MathMacroSet, sourcePos: Option[String] = None): Unit = {
    SymbolIndex.MacroRef.findAllMatchIn(latex).map(_.group(1)).foreach { name =>
      if (!SymbolIndex.Blacklist(name)) {
        val key = "\\" + name
        val label = macroSet.lookup(name) match {
          case Some(_) => s"macro \\$name"
          case None    => "symbol"
        }
        if (!entries.contains(key))
          entries(key) = SymbolIndex.Entry(key, label, sourcePos)
      }
    }
  }

  def toRows: Vector[SymbolIndex.Entry] = entries.values.toVector
}

object SymbolIndex {
  final case class Entry(latex: String, label: String, sourcePos: Option[String])

  private val MacroRef = """\\([a-zA-Z]+)""".r

  /** Don't index these — purely structural / common operators. */
  private val Blacklist: Set[String] = Set(
    "frac", "sqrt", "sum", "int", "prod", "lim", "log", "ln", "exp", "sin", "cos", "tan",
    "left", "right", "begin", "end", "label", "ref", "cite", "text", "mathbb", "mathcal",
    "mathrm", "mathit", "mathbf", "mathsf", "mathtt", "operatorname", "newcommand",
    "alpha", "beta", "gamma", "delta", "epsilon", "varepsilon", "zeta", "eta", "theta",
    "iota", "kappa", "lambda", "mu", "nu", "xi", "pi", "rho", "sigma", "tau", "upsilon",
    "phi", "varphi", "chi", "psi", "omega",
    "Gamma", "Delta", "Theta", "Lambda", "Xi", "Pi", "Sigma", "Upsilon", "Phi", "Psi", "Omega",
    "infty", "partial", "nabla", "leq", "geq", "neq", "approx", "equiv", "cdot", "times",
    "in", "notin", "subset", "subseteq", "cup", "cap", "to", "rightarrow", "leftarrow",
    "Rightarrow", "Leftarrow", "forall", "exists", "emptyset",
  )
}
