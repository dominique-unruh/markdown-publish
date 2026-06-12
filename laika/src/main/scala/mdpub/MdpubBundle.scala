package mdpub

import cats.syntax.all.*
import laika.api.MarkupParser
import laika.api.bundle.{
  BlockDirectives,
  DirectiveRegistry,
  LinkDirectives,
  ParserBundle,
  ParserHooks,
  SpanDirectives,
  TemplateDirectives,
}
import laika.ast.*
import laika.ast.Path.Root
import laika.ast.RewriteAction.Replace
import laika.ast.RewritePhase
import laika.format.{ HTML, Markdown }

import java.io.File
import java.util.concurrent.atomic.AtomicReference
import scala.io.Source

import mdpub.html.HtmlOverrides
import mdpub.macros.{ MathMacroSet, SymbolIndex }

/** A single Laika [[laika.api.bundle.ExtensionBundle]] that wires everything mdpub adds:
  *
  *   - parsers for `$…$` / `$$…$$`
  *   - directives: `@:formula`, `@:when`, `@:unless`, `@:symbolIndex`, `@:pos`,
  *     `@:include`
  *   - an **AST-level `@:include` directive** that opens the target file, scans it for
  *     block-start line numbers, parses it with the bundle's own [[MarkupParser]]
  *     (so the included file's directives, math, etc. all resolve normally), and
  *     tags every emitted block with a `mdpub-src::<file>::<line>` style. Errors
  *     in the included file surface as [[InvalidBlock]] in the include's context,
  *     not as broken syntax in the parent — which the previous string-substitution
  *     implementation could not promise.
  *   - rewrite rule to **collect math symbols** + resolve the symbol-index placeholder
  *   - HTML render overrides for our custom AST nodes
  *
  *  Per-build mutable state is held in atomics on the bundle. **Construct a fresh
  *  instance per build.** The bundle is not safe for concurrent multi-document parsing. */
final class MdpubBundle(baseDir: File, macros: MathMacroSet) extends DirectiveRegistry {

  override val description: String = "mdpub bundle (math + directives + AST-level @:include + render overrides)"

  // ------- per-build mutable state -----------------------------------------

  private val collectedPkgs = new AtomicReference[Set[String]](Set.empty)
  private val collectedSyms = new AtomicReference[Vector[SymbolIndex.Entry]](Vector.empty)

  /** Set after the parser has been built (see [[setParser]]). The `@:include`
    * directive uses this parser to parse included files. */
  private val parserRef = new AtomicReference[Option[MarkupParser]](None)

  /** Per-thread recursion depth for `@:include`, used both to detect cycles AND
    * to skip parser-hook side effects on nested parses (we only want
    * `attachLineIds` etc. to run on the top-level entry parse). */
  private val includeDepth = new ThreadLocal[Int] { override def initialValue() = 0 }

  /** Captured by the `preProcessInput` hook on the top-level parse so the
    * `postProcessDocument` hook can run [[SourceScan]] over the same source. */
  private val sourceLines = new AtomicReference[Vector[Int]](Vector.empty)

  /** Block-index → (file, line) — populated by `postProcessDocument`. Read by
    * the HTML render override that injects `window.mdpubLineMap`. */
  private val lineMap = new AtomicReference[Vector[(String, Int)]](Vector.empty)

  /** LaTeX packages discovered during math scanning (used by the LaTeX preamble). */
  def requiredPackages: Set[String] = collectedPkgs.get()

  /** Symbols accumulated during the last build. */
  def symbols: Vector[SymbolIndex.Entry] = collectedSyms.get()

  /** Block-index → (file, line) for the most recent build. */
  def currentLineMap: Vector[(String, Int)] = lineMap.get()

  /** Pipeline calls this after constructing the parser so the `@:include`
    * directive can reach back to it without a build-time circular reference. */
  def setParser(p: MarkupParser): Unit = parserRef.set(Some(p))

  /** Name of the entry file (e.g. `main.md`) so the Render-phase rewrite rule
    * knows which of laika-preview's per-file invocations is the user's entry.
    * If unset (the bundle was built outside of the preview path), the rule
    * processes whichever document it's invoked for. */
  private val entryName = new AtomicReference[String](null)
  def setEntryName(n: String): Unit = entryName.set(n)

  // ------- @:include directive (AST-level) ---------------------------------

  private val includeBlock: BlockDirectives.Directive = {
    import BlockDirectives.dsl.*
    BlockDirectives.create("include") {
      (attribute("path").as[String], source).mapN { (path, src) =>
        val depth = includeDepth.get()
        if (depth > 16) {
          InvalidBlock(s"@:include depth >16 — cycle? (path=$path)", src): Block
        } else {
          val target =
            if (path.startsWith("/")) new File(path)
            else new File(baseDir, path)
          if (!target.isFile) {
            InvalidBlock(s"@:include: file not found: $path", src): Block
          } else {
            // Use Pipeline's explicitly-set parser if available (so `--flag` values
            // and other withConfigValue settings propagate into included files).
            // Otherwise (e.g. when used via `laika-preview`'s TreeParser, which
            // builds its own parser internally and never calls setParser) lazily
            // construct one from the bundle itself. Same directives + parsers,
            // but withConfigValue("mdpub.flags") won't apply — flag-gated content
            // inside included files won't see flags in this path.
            val parser = parserRef.get.getOrElse {
              val p = MarkupParser.of(Markdown).using(Markdown.GitHubFlavor).using(this).build
              parserRef.compareAndSet(None, Some(p))
              parserRef.get.getOrElse(p)
            }
            val content = readFile(target)
            val lines   = SourceScan.scan(content)
            includeDepth.set(depth + 1)
            try {
              parser.parse(content, Root / target.getName).fold(
                err => InvalidBlock(s"@:include parse error in $path: ${err.message}", src): Block,
                doc => {
                  val it = lines.iterator
                  val tagged = doc.content.content.map(b => tagRecursively(b, target.getCanonicalPath, it))
                  BlockSequence(tagged): Block
                },
              )
            } finally includeDepth.set(depth)
          }
        }
      }
    }
  }

  private def alreadyTagged(b: Block): Boolean =
    b.options.styles.exists(_.startsWith("mdpub-src::"))

  /** Walks an included document's AST recursively. For each anchorable block in
    * document order, consumes the next line from `lines` and stamps a
    * `mdpub-src::FILE::LINE` style on it. Sections/BlockSequences/QuotedBlocks
    * are descended into so the wrappers Laika's build phase introduces don't
    * absorb all the lines. */
  private def tagRecursively(b: Block, file: String, lines: Iterator[Int]): Block = b match {
    case _ if alreadyTagged(b) => b
    case s: Section =>
      val newHeader = tagRecursively(s.header, file, lines) match {
        case h: Header => h
        case _         => s.header
      }
      val newContent = s.content.map(c => tagRecursively(c, file, lines))
      s.copy(header = newHeader, content = newContent)
    case bs: BlockSequence =>
      bs.copy(content = bs.content.map(c => tagRecursively(c, file, lines)))
    case q: QuotedBlock =>
      q.copy(content = q.content.map(c => tagRecursively(c, file, lines)))
    case b if isAnchorable(b) && lines.hasNext =>
      withProvenance(b, file, lines.next())
    case b => b
  }

  private def isAnchorable(b: Block): Boolean = b match {
    case _: Paragraph | _: Header | _: BulletList | _: EnumList
       | _: DefinitionList | _: LiteralBlock | _: CodeBlock | _: MathBlock
       | _: Table => true
    case _ => false
  }

  private def withProvenance(b: Block, file: String, line: Int): Block = {
    val style = Styles(s"mdpub-src::$file::$line")
    b match {
      case p: Paragraph       => p.copy(options = p.options + style)
      case h: Header          => h.copy(options = h.options + style)
      case bl: BulletList     => bl.copy(options = bl.options + style)
      case el: EnumList       => el.copy(options = el.options + style)
      case dl: DefinitionList => dl.copy(options = dl.options + style)
      case lb: LiteralBlock   => lb.copy(options = lb.options + style)
      case cb: CodeBlock      => cb.copy(options = cb.options + style)
      case mb: MathBlock      => mb.copy(options = mb.options + style)
      case t: Table           => t.copy(options = t.options + style)
      case s: Section         => s.copy(options = s.options + style)
      case bs: BlockSequence  => bs.copy(options = bs.options + style)
      case other              => other
    }
  }

  private def readFile(f: File): String = {
    val s = Source.fromFile(f, "UTF-8")
    try s.mkString finally s.close()
  }

  // ------- other directives ------------------------------------------------

  private val formulaInline: SpanDirectives.Directive =
    SpanDirectives.create("formula") {
      SpanDirectives.dsl.attribute(0).as[String].widen.map { src =>
        MathSpan(src.trim.stripPrefix("`").stripSuffix("`"))
      }
    }

  private val posSpan: SpanDirectives.Directive = {
    import SpanDirectives.dsl.*
    SpanDirectives.create("pos") {
      (attribute("line").as[Int], parsedBody).mapN { (line, body) =>
        Positioned(body, line): Span
      }
    }
  }

  private val formulaBlock: BlockDirectives.Directive = {
    import BlockDirectives.dsl.*
    BlockDirectives.create("formula") {
      (attribute("label").as[String].optional, rawBody).mapN { (label, body) =>
        MathBlock(body.trim, label): Block
      }
    }
  }

  private val whenBlock: BlockDirectives.Directive = {
    import BlockDirectives.dsl.*
    BlockDirectives.create("when") {
      (attribute("flag").as[String], cursor, parsedBody).mapN { (flag, cur, body) =>
        val flags = cur.config.get[Seq[String]]("mdpub.flags").getOrElse(Nil).toSet
        (if (flags.contains(flag)) BlockSequence(body) else BlockSequence(Nil)): Block
      }
    }
  }

  private val unlessBlock: BlockDirectives.Directive = {
    import BlockDirectives.dsl.*
    BlockDirectives.create("unless") {
      (attribute("flag").as[String], cursor, parsedBody).mapN { (flag, cur, body) =>
        val flags = cur.config.get[Seq[String]]("mdpub.flags").getOrElse(Nil).toSet
        (if (!flags.contains(flag)) BlockSequence(body) else BlockSequence(Nil)): Block
      }
    }
  }

  private val symbolIndex: BlockDirectives.Directive = {
    import BlockDirectives.dsl.*
    BlockDirectives.create("symbolIndex") {
      empty(SymbolIndexPlaceholder(): Block)
    }
  }

  override val spanDirectives:  Seq[SpanDirectives.Directive]  = Seq(formulaInline, posSpan)
  override val blockDirectives: Seq[BlockDirectives.Directive] = Seq(
    includeBlock, formulaBlock, whenBlock, unlessBlock, symbolIndex,
  )
  override val templateDirectives: Seq[TemplateDirectives.Directive] = Nil
  override val linkDirectives:     Seq[LinkDirectives.Directive]     = Nil

  // ------- parsers + hooks -------------------------------------------------
  //
  // We use both hooks but gate them on `includeDepth.get() == 0`: when the
  // `@:include` directive recursively calls `parser.parse(includedContent, ...)`
  // those hooks fire for the inner parse too, and we want to leave the inner
  // pass untouched. The include directive's own tagging is the source of truth
  // for blocks coming from included files.

  override def parsers: ParserBundle = new ParserBundle(
    blockParsers = Seq(MathParsers.displayMath),
    spanParsers  = Seq(MathParsers.inlineMath),
    markupParserHooks = Some(new ParserHooks(
      // Capture the raw entry source so the Render-phase rule can scan it for
      // block-start lines. Only the top-level parse counts — nested @:include
      // parses re-enter through this hook, and we don't want to overwrite the
      // entry's scan with the included file's.
      preProcessInput = (src: String) => {
        if (includeDepth.get() == 0) sourceLines.set(SourceScan.scan(src))
        src
      },
    )),
  )

  // ------- rewrite rules ---------------------------------------------------
  // Resolve phase: scan for math symbols + extra packages (stored on the bundle),
  // then replace the symbol-index placeholder with a Table.

  override def rewriteRules: laika.ast.RewriteRules.RewritePhaseBuilder = {
    case RewritePhase.Resolve =>
      // Math + symbol-index resolution. These run during Resolve phase, alongside
      // Laika's own directive resolution (including our @:include).
      Seq { cursor =>
        val (_, syms, pkgs) = PostProcess.collectAndResolve(cursor.target.content, macros)
        collectedPkgs.set(pkgs)
        collectedSyms.set(syms.toRows)
        Right(laika.ast.RewriteRules.forBlocks {
          case _: SymbolIndexPlaceholder => Replace(PostProcess.buildIndexTable(syms))
        })
      }

    case _: RewritePhase.Render =>
      // Just compute the lineMap from the fully-resolved tree. We don't try to
      // tag blocks here: Laika's built-in resolvers between Resolve and Render
      // rebuild many block instances (anchor injection on Headers, etc.), so
      // identity-based matching is unreliable. Instead the overlay JS numbers
      // anchorable elements client-side at page load and uses that to index
      // into window.mdpubLineMap. Same set of types both sides, same document
      // order, so the indices align.
      //
      // We skip non-entry documents (only laika-preview's own iteration over
      // every .md in the input directory ever produces them) by ignoring calls
      // whose path name doesn't match our `entryFileName` setter.
      Seq { cursor =>
        val outName    = cursor.target.path.name
        val sourceName = if (outName.endsWith(".html")) outName.dropRight(5) + ".md" else outName

        // Only act on the document we consider the entry — laika-preview parses
        // every .md in the input directory, but only one is the user's entry.
        val expectedName = entryName.get
        if (expectedName != null && sourceName != expectedName) {
          Right(laika.ast.RewriteRules.empty)
        } else {
          val entryFile  = new java.io.File(baseDir, sourceName).getCanonicalPath
          val it         = sourceLines.get().iterator
          val mapBuf     = scala.collection.mutable.ArrayBuffer.empty[(String, Int)]

          def walk(b: Block): Unit = b match {
            case s: Section =>
              walk(s.header)
              s.content.foreach(walk)
            case bs: BlockSequence => bs.content.foreach(walk)
            case q: QuotedBlock    => q.content.foreach(walk)
            case b if PostProcess.isAnchorable(b) =>
              val (file, line) = PostProcess.takeProvenance(b.options) match {
                case Some(p)            => p
                case None if it.hasNext => (entryFile, it.next())
                case None               => (entryFile, 1)
              }
              mapBuf += ((file, line))
            case _ => ()
          }
          cursor.target.content.content.foreach(walk)
          if (mapBuf.nonEmpty) lineMap.set(mapBuf.toVector)
          Right(laika.ast.RewriteRules.empty)
        }
      }
  }

  // ------- HTML render overrides -------------------------------------------
  // In addition to HtmlOverrides.rules, we override RootElement to append a
  // <script>window.mdpubLineMap = …</script> tag at the end of the rendered
  // body, so the preview's Ctrl+Shift+click overlay has the map without
  // needing an extra HTTP round-trip. The HtmlShell.wrap of the standalone
  // `build` command already injects the map; this override covers the
  // laika-preview path that doesn't use HtmlShell.

  // Render override that appends `<script>window.mdpubLineMap = …</script>` at
  // the end of the rendered RootElement body. The lineMap was populated by the
  // Resolve-phase rewrite above; here we just inject it. (Helium's themed output
  // wraps the document content in a TemplateRoot, so this override runs against
  // the OUTER RootElement — whose content is the TemplateRoot — but appending
  // a script tag to the body output still works fine.)
  private val rootWithLineMap: PartialFunction[(laika.api.format.TagFormatter, Element), String] = {
    case (fmt, root: RootElement) =>
      val body    = fmt.childPerLine(root.content)
      val mapJson = HtmlShell.lineMapToJson(currentLineMap)
      s"$body\n<script>window.mdpubLineMap = $mapJson;</script>"
  }

  override def renderOverrides: Seq[laika.api.bundle.RenderOverrides] =
    Seq(HTML.Overrides(value = HtmlOverrides.rules orElse rootWithLineMap))
}
