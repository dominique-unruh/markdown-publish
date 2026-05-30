package mdpub.latex

object Escape {

  /** Text-mode escape. Math mode passes through unchanged. */
  def text(s: String): String = {
    val sb = new StringBuilder(s.length + 8)
    var i  = 0
    while (i < s.length) {
      val c = s.charAt(i)
      c match {
        case '\\' => sb.append("\\textbackslash{}")
        case '{'  => sb.append("\\{")
        case '}'  => sb.append("\\}")
        case '$'  => sb.append("\\$")
        case '&'  => sb.append("\\&")
        case '%'  => sb.append("\\%")
        case '#'  => sb.append("\\#")
        case '_'  => sb.append("\\_")
        case '~'  => sb.append("\\textasciitilde{}")
        case '^'  => sb.append("\\textasciicircum{}")
        case '<'  => sb.append("\\textless{}")
        case '>'  => sb.append("\\textgreater{}")
        case '|'  => sb.append("\\textbar{}")
        case '"'  => sb.append("''")
        case ch   => sb.append(ch)
      }
      i += 1
    }
    sb.toString
  }

  /** Verbatim escape — produce content for `\verb!...!`-style. Currently identical to
    * text() minus a few quirks; LiteralBlock uses {verbatim} environment which is
    * char-literal so this isn't called there. */
  def verbatim(s: String): String = s
}
