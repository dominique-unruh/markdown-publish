package mdpub

import laika.ast.*
import laika.ast.CellType.{ BodyCell, HeadCell }
import mdpub.macros.{ MathMacroSet, SymbolIndex }

/** Pure helpers used by [[mdpub.MdpubBundle]]'s rewrite rules and by [[mdpub.Pipeline]]:
  *
  *   - [[attachLineIds]] walks the AST in document order, assigning each top-level
  *     anchorable block (or block-from-include carrying provenance styles) a sequential
  *     id `mdpub-line-IDX`, and returns a parallel `Vector[(file, line)]` so the
  *     preview overlay can translate clicks back to source. **Blocks from included
  *     files keep their original file path / line number** — taken from the
  *     `mdpub-src::FILE::LINE` styles attached by the `@:include` directive.
  *   - [[collectAndResolve]] walks the tree once, finding all [[MathSpan]] and
  *     [[MathBlock]] nodes, registering their symbols against the [[MathMacroSet]]
  *     and collecting required LaTeX packages.
  *   - [[buildIndexTable]] renders a `SymbolIndex` as a Pandoc-style Table. */
object PostProcess {

  private val SrcStyle = """mdpub-src::(.+)::(\d+)""".r

  def takeProvenance(opts: Options): Option[(String, Int)] = opts.styles.collectFirst {
    case SrcStyle(file, line) => (file, line.toInt)
  }

  def stripProvenanceStyles(opts: Options): Options = stripProvenance(opts)

  def isAnchorable(b: Block): Boolean = anchorable(b)

  def reAttachOptions(b: Block, opts: Options): Block = reAttachOpts(b, opts)

  /** Strip the `mdpub-src::FILE::LINE` style after we've consumed it, so it
    * doesn't pollute downstream rendering. */
  private def stripProvenance(opts: Options): Options = {
    val cleaned = opts.styles.filterNot(s => SrcStyle.findFirstIn(s).isDefined)
    if (cleaned.size == opts.styles.size) opts
    else Options(id = opts.id, styles = cleaned)
  }

  /** Walks the AST in document order. For each anchorable block, picks a `(file, line)`
    * — from the provenance style if present (blocks from @:include), else from
    * `entryLines.next()` (the entry-file's own blocks). Assigns the block
    * `id="mdpub-line-IDX"` and records `(file, line)` at position IDX in the returned
    * vector.
    *
    * Walks into Sections, BlockSequences, QuotedBlocks because Laika may have
    * already wrapped content in Sections by the time this runs. */
  def attachLineIds(
      root: RootElement,
      entryFile: String,
      entryLines: Vector[Int],
  ): (RootElement, Vector[(String, Int)]) = {
    val it = entryLines.iterator
    val map = scala.collection.mutable.ArrayBuffer.empty[(String, Int)]

    def assign(b: Block): Block = {
      val provenance = takeProvenance(b.options)
      val (file, line) = provenance match {
        case Some(p)               => p
        case None if it.hasNext    => (entryFile, it.next())
        case None                  => (entryFile, 1)
      }
      val idx = map.size
      map += ((file, line))
      // Preserve any pre-existing id (e.g. Quarto's auto-anchor for headings) by
      // surfacing ours as a data attribute when there's a conflict — but Laika's
      // Options model only supports one id, so we just overwrite.
      val id  = Id(s"mdpub-line-$idx")
      val opt = stripProvenance(b.options) + id
      reAttachOpts(b, opt)
    }

    def visit(b: Block): Block = b match {
      case s: Section =>
        val newHeader = visit(s.header) match {
          case h: Header => h
          case _         => s.header
        }
        s.copy(header = newHeader, content = s.content.map(visit))
      case bs: BlockSequence => bs.copy(content = bs.content.map(visit))
      case q: QuotedBlock    => q.copy(content = q.content.map(visit))
      case b if anchorable(b)=> assign(b)
      case b                 => b
    }

    val taggedRoot = root.copy(content = root.content.map(visit))
    (taggedRoot, map.toVector)
  }

  private def anchorable(b: Block): Boolean = b match {
    case _: Paragraph | _: Header | _: BulletList | _: EnumList
       | _: DefinitionList | _: LiteralBlock | _: CodeBlock | _: MathBlock
       | _: Table => true
    case _ => false
  }

  private def reAttachOpts(b: Block, opts: Options): Block = b match {
    case p: Paragraph       => p.copy(options = opts)
    case h: Header          => h.copy(options = opts)
    case bl: BulletList     => bl.copy(options = opts)
    case el: EnumList       => el.copy(options = opts)
    case dl: DefinitionList => dl.copy(options = opts)
    case lb: LiteralBlock   => lb.copy(options = opts)
    case cb: CodeBlock      => cb.copy(options = opts)
    case mb: MathBlock      => mb.copy(options = opts)
    case t: Table           => t.copy(options = opts)
    case other              => other
  }

  /** Walks for math nodes, populating a fresh [[SymbolIndex]] and a set of LaTeX
    * package names. */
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

  /** Renders a [[SymbolIndex]] as a Laika [[Table]] with `Symbol` / `Description`
    * columns. Public so the bundle's rewrite rule can call it. */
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
