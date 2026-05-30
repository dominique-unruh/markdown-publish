package mdpub.latex

import laika.api.format.{ Formatter, RenderFormat }
import laika.ast.*
import laika.ast.CellType.{ BodyCell, HeadCell }
import mdpub.{ MathSpan, MathBlock, SymbolIndexPlaceholder, Positioned }

/** Custom Laika render format producing LaTeX source. Uses the plain `Formatter` base — we don't
  * need angle-bracket-specific helpers from `TagFormatter`. */
object LaTeXFormat extends RenderFormat[Formatter] {

  override val description: String = "LaTeX"

  val fileSuffix: String = "tex"

  val defaultRenderer: (Formatter, Element) => String = LaTeXRenderer.render

  val formatterFactory: Formatter.Context[Formatter] => Formatter =
    Formatter.defaultFactory
}

object LaTeXRenderer {

  /** Helpers ---------------------------------------------------------- */

  private def renderInline(fmt: Formatter, spans: Seq[Span]): String =
    fmt.children(spans)

  private def renderBlocks(fmt: Formatter, blocks: Seq[Block]): String =
    fmt.children(blocks)

  private def headerCommand(level: Int): String = level match {
    case 1     => "\\section"
    case 2     => "\\subsection"
    case 3     => "\\subsubsection"
    case 4     => "\\paragraph"
    case 5     => "\\subparagraph"
    case _     => "\\subparagraph"
  }

  private def renderListItems(fmt: Formatter, items: Seq[Element]): String =
    items.map {
      case BulletListItem(content, _, _) =>
        s"\\item ${renderBlocks(fmt, content).stripLeading()}"
      case EnumListItem(content, _, _, _) =>
        s"\\item ${renderBlocks(fmt, content).stripLeading()}"
      case other => fmt.child(other)
    }.mkString("\n")

  private def renderTable(fmt: Formatter, t: Table): String = {
    val numCols = t.head.content.headOption.orElse(t.body.content.headOption)
      .map(_.content.length).getOrElse(1)
    val spec    = "|" + ("l|" * numCols)
    val sb      = new StringBuilder
    sb.append(s"\\begin{tabular}{$spec}\n\\hline\n")
    def renderRow(r: Row, isHeader: Boolean): String = {
      val cells = r.content.map { cell =>
        val rendered = renderBlocks(fmt, cell.content).trim
        if (isHeader) s"\\textbf{$rendered}" else rendered
      }
      cells.mkString(" & ") + " \\\\ \\hline"
    }
    t.head.content.foreach(r => sb.append(renderRow(r, true)).append("\n"))
    t.body.content.foreach(r => sb.append(renderRow(r, false)).append("\n"))
    sb.append("\\end{tabular}")
    sb.toString
  }

  /** Main render rule ------------------------------------------------- */

  def render(fmt: Formatter, element: Element): String = element match {

    /* ---- containers / structure ---- */

    case RootElement(content, _) =>
      content.map(fmt.child).mkString("\n\n")

    case Section(header, content, _) =>
      fmt.child(header) + "\n\n" + content.map(fmt.child).mkString("\n\n")

    case BlockSequence(Nil, _) => ""
    case BlockSequence(content, _) =>
      content.map(fmt.child).mkString("\n\n")

    case Paragraph(spans, _) =>
      renderInline(fmt, spans)

    case ForcedParagraph(spans, _) =>
      renderInline(fmt, spans) + "\\\\"

    case Header(level, spans, opt) =>
      val starOpt   = if (opt.styles.contains("unnumbered")) "*" else ""
      val labelPart = opt.id.fold("")(id => s"\\label{$id}")
      s"${headerCommand(level)}$starOpt{${renderInline(fmt, spans)}}$labelPart"

    case Title(spans, _) =>
      s"\\title{${renderInline(fmt, spans)}}\n\\maketitle"

    case dh: DecoratedHeader =>
      s"\\section{${renderInline(fmt, dh.content)}}"

    /* ---- lists ---- */

    case BulletList(items, _, _) =>
      s"\\begin{itemize}\n${renderListItems(fmt, items)}\n\\end{itemize}"

    case EnumList(items, _, _, _) =>
      s"\\begin{enumerate}\n${renderListItems(fmt, items)}\n\\end{enumerate}"

    case DefinitionList(items, _) =>
      val body = items.map {
        case DefinitionListItem(term, definition, _) =>
          s"\\item[${renderInline(fmt, term)}] ${renderBlocks(fmt, definition)}"
        case other => fmt.child(other)
      }.mkString("\n")
      s"\\begin{description}\n$body\n\\end{description}"

    /* ---- quotes / code / raw ---- */

    case QuotedBlock(content, _, _) =>
      s"\\begin{quote}\n${renderBlocks(fmt, content)}\n\\end{quote}"

    case LiteralBlock(content, _) =>
      s"\\begin{verbatim}\n$content\n\\end{verbatim}"

    case ParsedLiteralBlock(content, _) =>
      s"\\begin{verbatim}\n${renderInline(fmt, content)}\n\\end{verbatim}"

    case CodeBlock(_, content, _, _) =>
      val text = content.map {
        case CodeSpan(s, _, _) => s
        case other             => fmt.child(other)
      }.mkString
      s"\\begin{verbatim}\n$text\n\\end{verbatim}"

    case RawContent(formats, content, _) if formats.contains("tex") || formats.contains("latex") =>
      content

    case _: RawContent => ""

    case Rule(_) => "\\bigskip\\hrule\\bigskip"

    case _: PageBreak => "\\clearpage"

    case _: Comment => ""

    case t: Table => renderTable(fmt, t)

    /* ---- our custom AST nodes ---- */

    case MathBlock(latex, labelOpt, _) =>
      val label = labelOpt.fold("")(l => s"\\label{$l}")
      s"\\begin{equation}\n$latex$label\n\\end{equation}"

    case _: SymbolIndexPlaceholder =>
      "% symbol index placeholder (resolved post-render)"

    /* ---- inline / spans ---- */

    case Text(content, _)             => Escape.text(content)
    case Literal(content, _)          => s"\\texttt{${Escape.text(content)}}"
    case Emphasized(content, _)       => s"\\emph{${renderInline(fmt, content)}}"
    case Strong(content, _)           => s"\\textbf{${renderInline(fmt, content)}}"
    case Deleted(content, _)          => s"\\sout{${renderInline(fmt, content)}}"
    case Inserted(content, _)         => s"\\underline{${renderInline(fmt, content)}}"
    case InlineCode(_, content, _)    => s"\\texttt{${renderInline(fmt, content)}}"
    case CodeSpan(content, _, _)      => s"\\texttt{${Escape.text(content)}}"
    case CodeSpanSequence(content, _) => renderInline(fmt, content)
    case _: LineBreak                 => "\\\\"

    case SpanSequence(content, _) => renderInline(fmt, content)

    case sl: SpanLink =>
      sl.target match {
        case ExternalTarget(url) =>
          s"\\href{$url}{${renderInline(fmt, sl.content)}}"
        case it: InternalTarget =>
          s"\\hyperref[${it.toString}]{${renderInline(fmt, sl.content)}}"
        case _ =>
          renderInline(fmt, sl.content)
      }

    case Image(target, _, _, _, _, _) =>
      val src = target match {
        case ExternalTarget(url) => url
        case t: InternalTarget   => t.toString
        case _                   => "?"
      }
      s"\\includegraphics{$src}"

    case MathSpan(latex, _)             => s"\\($latex\\)"
    case Positioned(content, _, _)      => renderInline(fmt, content)

    /* ---- unknown -> fallback ---- */

    case other: Span  => Escape.text(other.toString)
    case other: Block => s"% [unhandled block: ${other.getClass.getSimpleName}]"
    case other        => other.toString
  }
}
