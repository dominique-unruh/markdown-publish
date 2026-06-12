package mdpub.preview

import cats.effect.{ IO, Resource }
import com.comcast.ip4s.{ Host, Port }
import laika.api.MarkupParser
import laika.format.Markdown
import laika.helium.Helium
import laika.io.model.{ FilePath, InputTree, InputTreeBuilder }
import laika.io.syntax.*
import laika.preview.{ ServerBuilder, ServerConfig }

import java.io.File

import mdpub.{ HtmlShell, MdpubBundle, MdpubConfig }
import mdpub.macros.MathMacroSet

/** Builds the Resource that runs Laika's built-in preview server (`ServerBuilder`).
  *
  *  We use Laika's HTTP server + file watcher + SSE refresh stream as-is. The only
  *  customisations are:
  *
  *  - **Theme**: a Helium with inline JS for the overlay script and inline JS for
  *    the MathJax config; plus an external script tag for MathJax itself.
  *    Both pieces of JS are injected into every rendered HTML page's `<head>`.
  *  - **Input**: the entry's parent directory is registered, so the watcher recurses
  *    through sub-includes (e.g. `sections/proof.md`). Each `.md` file is rendered
  *    as a separate page; users open `<entry>.html` and ignore siblings.
  *
  *  Editor RPC ("Ctrl+Shift+click → emacsclient") is **not** in this server. It
  *  runs as a separate [[OpenServer]] on a different port — laika-preview's route
  *  table is closed (`private[preview] class RouteBuilder`) so we can't add
  *  endpoints to it. The overlay JS knows both ports. */
object PreviewServer {

  /** Build the Laika preview server resource. Caller is responsible for the cats-effect
    * runtime. The returned `Resource[IO, _]` keeps the server alive while in scope.
    *
    * @param entry       the entry markdown file the overlay's POST target maps to
    * @param sidecarPort the port the [[OpenServer]] will listen on (baked into the
    *                    overlay script so the browser knows where to send the open-RPC) */
  def resource(
      entry: File,
      cfg: MdpubConfig,
      macros: MathMacroSet,
      sidecarPort: Int,
  ): Resource[IO, org.http4s.server.Server] = {
    val baseDir = entry.getAbsoluteFile.getParentFile
    val bundle  = new MdpubBundle(baseDir, macros)
    bundle.setEntryName(entry.getName)

    // MathJax 3 requires `window.MathJax = {…}` to be set BEFORE the MathJax script
    // loads, but Helium emits `externalJS` script tags *before* `inlineJS` blocks
    // regardless of call order. So we set the config and dynamically inject the
    // MathJax CDN script tag from the same inline block — guaranteeing the order.
    // `mdpubMacrosObject` is the lookup the overlay uses for the macro-click popup.
    val mathJaxBootstrap =
      s"""${macros.mathJaxConfig}
         |${macros.mdpubMacrosObject}
         |(function(){
         |  var s = document.createElement('script');
         |  s.src = ${jsString(cfg.html.mathjaxUrl)};
         |  s.async = true;
         |  document.head.appendChild(s);
         |})();""".stripMargin

    val theme = Helium.defaults
      .site.inlineJS(mathJaxBootstrap)
      .site.inlineJS(Overlay.scriptFor(sidecarPort))
      .build

    val parserBuilder = MarkupParser
      .of(Markdown)
      .using(Markdown.GitHubFlavor)
      .using(bundle)
      .withConfigValue("mdpub.flags", cfg.flags: Seq[String])

    val parserResource = parserBuilder.parallel[IO].withTheme(theme).build

    val inputs: InputTreeBuilder[IO] = InputTree[IO]
      .addDirectory(FilePath.fromJavaFile(baseDir))

    val port = Port.fromInt(cfg.preview.port).getOrElse(sys.error(s"bad port: ${cfg.preview.port}"))
    val host = Host.fromString("localhost").getOrElse(sys.error("bad host"))
    val serverConfig = ServerConfig.defaults.withPort(port).withHost(host).verbose

    ServerBuilder[IO](parserResource, inputs)
      .withConfig(serverConfig)
      .build
  }

  // HtmlShell is still used by the offline `build` command; kept available for callers.
  def _shellReference: HtmlShell.type = HtmlShell

  private def jsString(s: String): String =
    "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
