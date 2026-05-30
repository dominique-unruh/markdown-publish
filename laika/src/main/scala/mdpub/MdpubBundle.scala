package mdpub

import cats.syntax.all.*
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
import laika.ast.RewriteAction.Replace
import laika.ast.RewritePhase
import laika.format.HTML

import java.io.File
import java.util.concurrent.atomic.AtomicReference

import mdpub.html.HtmlOverrides
import mdpub.macros.{ MathMacroSet, SymbolIndex }

/** A single Laika [[laika.api.bundle.ExtensionBundle]] that wires everything mdpub adds:
  *
  *   - parsers for `$…$` / `$$…$$`
  *   - directives: `@:formula`, `@:when`, `@:unless`, `@:symbolIndex`, `@:pos`
  *   - parser hook to **textually expand** `@:include { path = … }` before parsing
  *     (preserves source line numbers across files)
  *   - parser hook to **attach `id="mdpub-line-NNN"`** to top-level blocks so the
  *     Ctrl+Shift+click overlay can resolve clicks to source lines
  *   - rewrite rule to **collect math symbols** + resolve the symbol-index placeholder
  *   - HTML render overrides for our custom AST nodes (`MathSpan`, `MathBlock`,
  *     `SymbolIndexPlaceholder`, `Positioned`)
  *
  *  Per-build mutable state (the line-number map captured during input preprocessing,
  *  and the set of LaTeX packages discovered during the math scan) is held in
  *  atomics owned by the bundle instance. **Construct a fresh instance per build.**
  *  The bundle is not safe for concurrent multi-document parsing. */
final class MdpubBundle(baseDir: File, macros: MathMacroSet) extends DirectiveRegistry {

  override val description: String = "mdpub bundle (math parsers + directives + post-process + HTML overrides)"

  // ------- mutable per-build state ------------------------------------------

  private val sourceLines     = new AtomicReference[Vector[Int]](Vector.empty)
  private val collectedPkgs   = new AtomicReference[Set[String]](Set.empty)
  private val collectedSyms   = new AtomicReference[Vector[SymbolIndex.Entry]](Vector.empty)

  /** Set of `\usepackage{…}` names accumulated from math scanning during the last build.
    * Used by [[mdpub.latex.Preamble]] to add packages on top of those in `mdpub.conf`. */
  def requiredPackages: Set[String] = collectedPkgs.get()

  /** Symbols accumulated during the last build (for tooling/diagnostics). */
  def symbols: Vector[SymbolIndex.Entry] = collectedSyms.get()

  // ------- directives -------------------------------------------------------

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

  override val spanDirectives:     Seq[SpanDirectives.Directive]     = Seq(formulaInline, posSpan)
  override val blockDirectives:    Seq[BlockDirectives.Directive]    = Seq(formulaBlock, whenBlock, unlessBlock, symbolIndex)
  override val templateDirectives: Seq[TemplateDirectives.Directive] = Nil
  override val linkDirectives:     Seq[LinkDirectives.Directive]     = Nil

  // ------- parsers + parser hooks -------------------------------------------

  override def parsers: ParserBundle = new ParserBundle(
    blockParsers = Seq(MathParsers.displayMath),
    spanParsers  = Seq(MathParsers.inlineMath),
    markupParserHooks = Some(new ParserHooks(
      // Phase 1: expand @:include textually and record source-line starts.
      preProcessInput = raw => {
        val expanded = Includes.expand(raw, baseDir)
        sourceLines.set(SourceScan.scan(expanded))
        expanded
      },
      // Phase 2: after parsing, walk top-level blocks and attach mdpub-line-NNN ids.
      postProcessDocument = ud => {
        val newRoot = PostProcess.attachLineIds(ud.document.content, sourceLines.get())
        ud.copy(document = ud.document.withContent(newRoot))
      },
    )),
  )

  // ------- rewrite rules ----------------------------------------------------
  // Run during the Resolve phase: walk the tree once collecting math symbols + packages
  // (saved on the bundle for the LaTeX preamble), then expand the symbol-index placeholder.

  override def rewriteRules: laika.ast.RewriteRules.RewritePhaseBuilder = {
    case RewritePhase.Resolve =>
      Seq { cursor =>
        val (_, syms, pkgs) = PostProcess.collectAndResolve(cursor.target.content, macros)
        collectedPkgs.set(pkgs)
        collectedSyms.set(syms.toRows)
        // The rule only needs to handle SymbolIndexPlaceholder; the math/package collection
        // above ran with side effects on our atomics.
        Right(laika.ast.RewriteRules.forBlocks {
          case _: SymbolIndexPlaceholder =>
            Replace(PostProcess.buildIndexTable(syms))
        })
      }
  }

  // ------- HTML render overrides --------------------------------------------

  override def renderOverrides: Seq[laika.api.bundle.RenderOverrides] =
    Seq(HTML.Overrides(value = HtmlOverrides.rules))
}
