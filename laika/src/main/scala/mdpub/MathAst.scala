package mdpub

import laika.ast.{ Block, Span, Options }

/** Inline math span. Renders as `\(...\)` in LaTeX, MathJax-friendly source in HTML. */
case class MathSpan(latex: String, options: Options = Options.empty) extends Span {
  type Self = MathSpan
  def withOptions(options: Options): MathSpan = copy(options = options)
}

/** Display (block-level) math. Renders as `\begin{equation}` (with label if present) or `\[\]`. */
case class MathBlock(latex: String, label: Option[String], options: Options = Options.empty)
    extends Block {
  type Self = MathBlock
  def withOptions(options: Options): MathBlock = copy(options = options)
}

/** A marker that gets resolved during post-processing to a Table of symbols. */
case class SymbolIndexPlaceholder(options: Options = Options.empty) extends Block {
  type Self = SymbolIndexPlaceholder
  def withOptions(options: Options): SymbolIndexPlaceholder = copy(options = options)
}

/** Wraps an inline element with explicit source coordinates so the preview can resolve clicks
  * even when the parser dropped position info. Produced by [[mdpub.directives.PosDirective]]. */
case class Positioned(content: Seq[Span], startLine: Int, options: Options = Options.empty)
    extends Span {
  type Self = Positioned
  def withOptions(options: Options): Positioned = copy(options = options)
}
