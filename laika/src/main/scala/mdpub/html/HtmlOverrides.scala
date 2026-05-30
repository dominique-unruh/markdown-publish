package mdpub.html

import laika.api.format.TagFormatter
import laika.ast.Element
import mdpub.{ MathSpan, MathBlock, SymbolIndexPlaceholder, Positioned }

object HtmlOverrides {

  /** Overrides for our custom AST nodes when rendering with the built-in HTML format. */
  val rules: PartialFunction[(TagFormatter, Element), String] = {

    case (_, MathSpan(latex, _)) =>
      val escaped = htmlEscape(latex)
      s"""<span class="mdpub-math">\\($escaped\\)</span>"""

    case (_, MathBlock(latex, labelOpt, _)) =>
      val escaped = htmlEscape(latex)
      val labelAttr = labelOpt.fold("")(l => s""" data-label="$l"""")
      s"""<div class="mdpub-math-display"$labelAttr>\\[$escaped\\]</div>"""

    case (_, _: SymbolIndexPlaceholder) =>
      """<div class="mdpub-symbol-index" data-placeholder="true">(symbol index placeholder)</div>"""

    case (fmt, Positioned(content, startLine, opt)) =>
      val attr = s""" data-start="line:$startLine""""
      s"""<span class="mdpub-pos"$attr>${fmt.children(content)}</span>"""
  }

  private def htmlEscape(s: String): String =
    s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
