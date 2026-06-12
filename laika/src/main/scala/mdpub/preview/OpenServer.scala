package mdpub.preview

import com.sun.net.httpserver.{ HttpExchange, HttpHandler, HttpServer }
import java.io.File
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

/** A tiny single-purpose HTTP server that accepts `POST /open` and dispatches to an
  * [[EditorAdapter]]. Lives on a separate port from Laika's preview server because
  * `laika-preview`'s route table is closed for extension. The overlay JS knows this
  * port and sends cross-origin POSTs to it; we therefore set
  * `Access-Control-Allow-Origin: *` on every response so the browser allows it.
  *
  * The request body may carry a `"file"` field — required because included files
  * resolve to their own paths via `window.mdpubLineMap`. We accept any path inside
  * `projectRoot` (or the default entry file itself) and refuse anything else as a
  * defence in depth: a malicious page on the same machine could otherwise abuse the
  * endpoint to open arbitrary local files. */
final class OpenServer(defaultEntry: File, editor: EditorAdapter, port: Int,
                       projectRoot: File = null) {

  private val exec = Executors.newCachedThreadPool()
  private val root: File = Option(projectRoot).getOrElse(defaultEntry.getCanonicalFile.getParentFile)

  def start(): HttpServer = {
    val server = HttpServer.create(new InetSocketAddress("localhost", port), 0)
    server.setExecutor(exec)
    server.createContext("/open", OpenHandler)
    server.start()
    server
  }

  def stop(server: HttpServer): Unit = {
    server.stop(0)
    exec.shutdownNow()
  }

  private object OpenHandler extends HttpHandler {
    def handle(ex: HttpExchange): Unit = {
      val h = ex.getResponseHeaders
      h.add("Access-Control-Allow-Origin", "*")
      h.add("Access-Control-Allow-Methods", "POST, OPTIONS")
      h.add("Access-Control-Allow-Headers", "content-type")

      if (ex.getRequestMethod == "OPTIONS") { respond(ex, 204, "text/plain", ""); return }
      if (ex.getRequestMethod != "POST")    { respond(ex, 405, "text/plain", "POST only"); return }

      val raw  = new String(ex.getRequestBody.readAllBytes(), StandardCharsets.UTF_8)
      val line = field(raw, "line").flatMap(_.toIntOption).getOrElse(1)
      val col  = field(raw, "col").flatMap(_.toIntOption).getOrElse(1)
      val file = field(raw, "file").map(p => new File(p).getCanonicalFile).getOrElse(defaultEntry)

      val rootPath = root.getCanonicalPath
      val ok       = file.getCanonicalPath.startsWith(rootPath + File.separator) ||
                     file.getCanonicalPath == defaultEntry.getCanonicalPath
      if (!ok) {
        respond(ex, 403, "application/json",
          s"""{"ok":false,"error":"file outside project root: ${esc(file.getAbsolutePath)}"}""")
        return
      }

      editor.open(file, line, col) match {
        case Right(_) =>
          respond(ex, 200, "application/json",
            s"""{"ok":true,"file":"${esc(file.getAbsolutePath)}","line":$line,"col":$col}""")
        case Left(msg) =>
          respond(ex, 500, "application/json",
            s"""{"ok":false,"error":"${esc(msg)}"}""")
      }
    }
  }

  private def respond(ex: HttpExchange, code: Int, ctype: String, body: String): Unit = {
    val bytes = body.getBytes(StandardCharsets.UTF_8)
    ex.getResponseHeaders.add("Content-Type", ctype)
    ex.sendResponseHeaders(code, bytes.length)
    val out = ex.getResponseBody
    out.write(bytes)
    out.close()
  }

  private def field(json: String, key: String): Option[String] = {
    val rx = ("\"" + java.util.regex.Pattern.quote(key) + "\"\\s*:\\s*([0-9]+|\"[^\"]*\")").r
    rx.findFirstMatchIn(json).map(_.group(1).stripPrefix("\"").stripSuffix("\""))
  }

  private def esc(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")
}
