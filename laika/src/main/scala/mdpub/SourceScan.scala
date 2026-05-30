package mdpub

/** Splits a markdown source into top-level block ranges, recording the starting line of each.
  *
  * Used only for attaching `id="mdpub-line-NNN"` to AST blocks so the preview's
  * Ctrl+Shift+click handler can resolve a click to a source line. The scan is heuristic —
  * blocks are separated by blank lines or by directive markers (`@:` lines) — and only matches
  * top-level blocks in document order. Inline-level positions fall back to the nearest
  * ancestor block. */
object SourceScan {

  /** Vector of block-start line numbers (1-based). */
  def scan(source: String): Vector[Int] = {
    val starts = scala.collection.mutable.ArrayBuffer.empty[Int]
    val lines  = source.linesWithSeparators.toVector
    var i      = 0
    var inBlock = false
    while (i < lines.length) {
      val line       = lines(i)
      val isBlank    = line.trim.isEmpty
      val isFenceEnd = false
      if (isBlank) inBlock = false
      else if (!inBlock) {
        starts += (i + 1)
        inBlock = true
      }
      i += 1
      val _ = isFenceEnd
    }
    starts.toVector
  }
}
