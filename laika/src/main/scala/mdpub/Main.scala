package mdpub

import cats.effect.{ IO, Resource }
import cats.effect.unsafe.implicits.global
import mainargs.{ Flag, ParserForMethods, arg, main }

import java.io.File
import java.nio.file.Files

import mdpub.macros.MathMacroSet
import mdpub.preview.{ Editors, OpenServer, PreviewServer }

object Main {

  @main
  def build(
      @arg(name = "entry") entry: String,
      @arg(name = "out")   outDir: String     = "out",
      @arg(name = "flag")  flags:  Seq[String] = Nil,
      @arg(name = "pdf")   pdf:    Flag       = Flag(),
      @arg(name = "html")  htmlOnly: Flag     = Flag(),
      @arg(name = "tex")   texOnly:  Flag     = Flag(),
  ): Unit = {
    val (entryFile, cfg, macros) = setup(entry, flags)
    val targets: Set[String] =
      if (htmlOnly.value && !texOnly.value)      Set("html")
      else if (texOnly.value && !htmlOnly.value) Set("latex")
      else                                       Set("html", "latex")

    val build = Pipeline.run(entryFile, cfg, macros, targets)
    val outF  = new File(outDir)
    if (!outF.exists()) outF.mkdirs()
    val stem  = entryFile.getName.replaceFirst("\\.[^.]+$", "")

    build.htmlOut.foreach { html =>
      val out = new File(outF, s"$stem.html")
      Files.writeString(out.toPath, html)
      println(s"[html]  ${out.getAbsolutePath}")
    }
    build.latexOut.foreach { tex =>
      val out = new File(outF, s"$stem.tex")
      Files.writeString(out.toPath, tex)
      println(s"[latex] ${out.getAbsolutePath}")
      if (pdf.value) runLatexmk(out, outF)
    }
  }

  @main
  def preview(
      @arg(name = "entry") entry: String,
      @arg(name = "port")  port:  Int = -1,
      @arg(name = "flag")  flags: Seq[String] = Nil,
      @arg(name = "open-port", doc = "port for the editor-RPC sidecar (default: previewPort+1)")
        openPort: Int = -1,
  ): Unit = {
    val (entryFile, cfg0, macros) = setup(entry, flags)
    val cfg = if (port > 0) cfg0.copy(preview = cfg0.preview.copy(port = port)) else cfg0
    val sidecarPort = if (openPort > 0) openPort else cfg.preview.port + 1
    val editor      = Editors.fromName(cfg.preview.editor)

    val sidecar = new OpenServer(entryFile, editor, sidecarPort)
    val sidecarHandle = sidecar.start()
    System.err.println(s"[mdpub] editor RPC at http://localhost:$sidecarPort/open")

    val laikaServer: Resource[IO, org.http4s.server.Server] =
      PreviewServer.resource(entryFile, cfg, macros, sidecarPort)

    val stem = entryFile.getName.replaceFirst("\\.[^.]+$", "")
    val program = laikaServer.use { srv =>
      val addr = srv.address
      System.err.println(s"[mdpub] preview at http://${addr.getHostString}:${addr.getPort}/$stem.html")
      IO.never
    }

    try program.unsafeRunSync()
    finally sidecar.stop(sidecarHandle)
  }

  // ---- shared setup --------------------------------------------------------

  private def setup(entry: String, flags: Seq[String]): (File, MdpubConfig, MathMacroSet) = {
    val entryFile = new File(entry).getAbsoluteFile
    if (!entryFile.exists()) sys.error(s"entry not found: ${entryFile.getAbsolutePath}")
    val baseDir   = entryFile.getParentFile
    val cfgFile   = new File(baseDir, "mdpub.conf")
    val cfg0      = MdpubConfig.load(cfgFile)
    val cfg       = if (flags.isEmpty) cfg0 else cfg0.copy(flags = cfg0.flags ++ flags)
    val macros    = MathMacroSet.loadHocon(new File(baseDir, "math-macros.conf"))
    (entryFile, cfg, macros)
  }

  private def runLatexmk(tex: File, outDir: File): Unit = {
    val res = os.proc("latexmk", "-pdf", "-interaction=nonstopmode",
                      s"-output-directory=${outDir.getAbsolutePath}", tex.getAbsolutePath)
      .call(check = false, stdout = os.Inherit, stderr = os.Inherit, cwd = os.Path(outDir.getAbsolutePath))
    if (res.exitCode == 0) {
      val pdf = new File(outDir, tex.getName.replaceFirst("\\.tex$", ".pdf"))
      println(s"[pdf]   ${pdf.getAbsolutePath}")
    } else {
      System.err.println(s"[pdf]   latexmk exit ${res.exitCode}")
    }
  }

  def main(args: Array[String]): Unit = {
    if (args.isEmpty) {
      System.err.println("usage: mdpub (build|preview) <entry> [...]")
      sys.exit(2)
    }
    ParserForMethods(this).runOrExit(args.toIndexedSeq)
  }
}
