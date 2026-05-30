package mdpub.preview

import java.io.File

trait EditorAdapter {
  def open(file: File, line: Int, column: Int): Either[String, Unit]
}

/** Default: emacsclient. Requires Emacs server running. */
object EmacsclientAdapter extends EditorAdapter {
  def open(file: File, line: Int, column: Int): Either[String, Unit] = {
    val res = os.proc("emacsclient", "--no-wait", s"+$line:$column", file.getAbsolutePath)
      .call(check = false, mergeErrIntoOut = true)
    if (res.exitCode == 0) Right(()) else Left(res.out.text())
  }
}

object VSCodeAdapter extends EditorAdapter {
  def open(file: File, line: Int, column: Int): Either[String, Unit] = {
    val res = os.proc("code", "--goto", s"${file.getAbsolutePath}:$line:$column")
      .call(check = false, mergeErrIntoOut = true)
    if (res.exitCode == 0) Right(()) else Left(res.out.text())
  }
}

object Editors {
  def fromName(name: String): EditorAdapter = name.toLowerCase match {
    case "emacs" | "emacsclient" => EmacsclientAdapter
    case "code" | "vscode"       => VSCodeAdapter
    case other                   => sys.error(s"unknown editor adapter: $other")
  }
}
