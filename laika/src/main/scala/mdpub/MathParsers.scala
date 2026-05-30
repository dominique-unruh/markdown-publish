package mdpub

import laika.api.bundle.{ BlockParserBuilder, SpanParserBuilder }
import laika.parse.builders.*
import laika.parse.syntax.*
import laika.parse.text.PrefixedParser

/** Custom Laika parsers for math syntax:
  *
  * - inline `$ ... $` → [[MathSpan]]
  * - block `$$ ... $$` → [[MathBlock]]
  *
  * Both are leaf parsers (we don't recurse into the body — the content is raw latex).
  * The inline parser refuses if the `$` is immediately followed by whitespace, matching
  * pandoc-style math, so currency amounts like `$5` don't trip it. */
object MathParsers {

  /** `$...$` inline math. Refuses `$ x`, `$$`, end-of-line, paragraph break. */
  val inlineMath: SpanParserBuilder = SpanParserBuilder.standalone {
    val start: PrefixedParser[String] = delimiter("$").nextNot('$', ' ', '\t', '\n')
    val end                           = delimiter("$").prevNot(' ', '\t').nextNot('0','1','2','3','4','5','6','7','8','9')
    (start ~> delimitedBy(end)).map(latex => MathSpan(latex.trim))
  }

  /** `$$...$$` block math. Must be on its own block (surrounded by blank lines or doc edges). */
  val displayMath: BlockParserBuilder = BlockParserBuilder.standalone {
    val start = delimiter("$$")
    val end   = delimiter("$$")
    (start ~> delimitedBy(end)).map { latex =>
      MathBlock(latex.trim, label = None)
    }
  }
}
