package mdpub

import laika.ast.*
import laika.ast.CellType.{ BodyCell, HeadCell }
import mdpub.macros.{ MathMacroSet, SymbolIndex }

/** Pure helpers used by [[mdpub.MdpubBundle]]'s parser hooks and rewrite rules:
  *
  *   - [[attachLineIds]] walks every top-level "anchorable" block (Header, Paragraph, …),
  *     pairing each with the next source-line number from [[SourceScan.scan]] and attaching
  *     `id="mdpub-line-NNN"` via [[laika.ast.Options]].
  *   - [[collectAndResolve]] walks the tree once, finding all [[MathSpan]] / [[MathBlock]]
  *     nodes, registering their symbols against the [[MathMacroSet]] and collecting any
  *     LaTeX packages they imply. Returns the symbol index + package set; the caller
  *     installs a rewrite rule that uses [[buildIndexTable]] to replace
  *     [[SymbolIndexPlaceholder]] nodes. */
object PostProcess {

  /** Walks the AST in document order, pairing every anchorable block with the next source
    * line. Mismatches between the two sequences (caused by directives that produce 0 or N
    * blocks instead of 1) drop the surplus on whichever side is longer. */
  def attachLineIds(root: RootElement, sourceLines: Vector[Int]): RootElement = {
    val it = sourceLines.iterator
    def visit(b: Block): Block = b match {
      case s: Section =>
        val newHeader = visit(s.header) match {
          case h: Header => h
          case _         => s.header
        }
        s.copy(header = newHeader, content = s.content.map(visit))
      case bs: BlockSequence => bs.copy(content = bs.content.map(visit))
      case q: QuotedBlock    => q.copy(content = q.content.map(visit))
      case b if it.hasNext   => withLineId(b, it.next())
      case b                 => b
    }
    root.copy(content = root.content.map(visit))
  }

  private def withLineId(b: Block, line: Int): Block = {
    val opt = Id(s"mdpub-line-$line")
    b match {
      case p: Paragraph       => p.copy(options = p.options + opt)
      case h: Header          => h.copy(options = h.options + opt)
      case bl: BulletList     => bl.copy(options = bl.options + opt)
      case el: EnumList       => el.copy(options = el.options + opt)
      case dl: DefinitionList => dl.copy(options = dl.options + opt)
      case lb: LiteralBlock   => lb.copy(options = lb.options + opt)
      case cb: CodeBlock      => cb.copy(options = cb.options + opt)
      case mb: MathBlock      => mb.copy(options = mb.options + opt)
      case t: Table           => t.copy(options = t.options + opt)
      case other              => other
    }
  }

  /** Walks the tree for math nodes, populating a fresh [[SymbolIndex]] and a set of LaTeX
    * package names that the discovered math implies. The returned [[RootElement]] is
    * unchanged — the bundle's rewrite rule replaces [[SymbolIndexPlaceholder]] via
    * [[buildIndexTable]]. The third tuple slot keeps the original signature stable for
    * callers that want a "do everything" entry point. */
  def collectAndResolve(
      root: RootElement,
      macroSet: MathMacroSet,
  ): (RootElement, SymbolIndex, Set[String]) = {
    val index    = new SymbolIndex
    val packages = scala.collection.mutable.Set.empty[String]

    def visitElem(e: Element): Unit = e match {
      case MathSpan(latex, _)      => index.add(latex, macroSet); packages += "amsmath"
      case MathBlock(latex, _, _)  => index.add(latex, macroSet); packages += "amsmath"
      case ec: ElementContainer[_] =>
        ec.content.foreach { case c: Element => visitElem(c); case _ => () }
      case _ => ()
    }
    root.content.foreach(visitElem)

    (root, index, packages.toSet)
  }

  /** Renders a [[SymbolIndex]] as a Laika [[Table]] (with `Symbol` / `Description` columns).
    * Public so the bundle's rewrite rule can call it. */
  def buildIndexTable(idx: SymbolIndex): Block = {
    val rows = idx.toRows
    if (rows.isEmpty) BlockSequence(Nil)
    else {
      val header = Row(Seq(
        HeadCell(Seq(Paragraph(Text("Symbol")))),
        HeadCell(Seq(Paragraph(Text("Description")))),
      ))
      val body = rows.map { e =>
        Row(Seq(
          BodyCell(Seq(Paragraph(Literal(e.latex)))),
          BodyCell(Seq(Paragraph(Text(e.label)))),
        ))
      }
      Table(TableHead(Seq(header)), TableBody(body))
    }
  }
}
