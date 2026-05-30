package mdpub

import java.io.File
import scala.io.Source

/** Inlines `@:include(path="sections/intro.md")` directives by substituting the file contents at
  * parse time. Implemented as a string preprocessor rather than a directive so the included content
  * parses with the right source-line numbers — we expand and then re-scan. */
object Includes {

  private val IncludeLine =
    raw"""^[ \t]*@:include\s*\{[^}]*path\s*=\s*["']?([^"'}]+)["']?[^}]*\}[ \t]*$$""".r
  private val IncludeParen =
    raw"""^[ \t]*@:include\s*\(\s*["']?([^"')]+)["']?\s*\)[ \t]*$$""".r

  def expand(source: String, baseDir: File, depth: Int = 0): String = {
    if (depth > 16) throw new RuntimeException("include nesting too deep — cycle?")
    val sb = new StringBuilder
    source.linesWithSeparators.foreach { rawLine =>
      val line = rawLine.stripLineEnd
      val path = line match {
        case IncludeLine(p)  => Some(p)
        case IncludeParen(p) => Some(p)
        case _               => None
      }
      path match {
        case Some(p) =>
          val target = if (p.startsWith("/")) new File(p) else new File(baseDir, p)
          if (!target.isFile)
            sb.append(s"<!-- include: file not found: $p -->\n")
          else {
            val src = Source.fromFile(target, "UTF-8")
            try {
              val content = src.mkString
              sb.append(expand(content, target.getParentFile, depth + 1))
              if (!content.endsWith("\n")) sb.append('\n')
            } finally src.close()
          }
        case None =>
          sb.append(rawLine)
      }
    }
    sb.toString
  }
}
