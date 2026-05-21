#!/usr/bin/env node
import { cac } from "cac";
import { mkdir, writeFile } from "node:fs/promises";
import { dirname, resolve, basename } from "node:path";
import { build } from "./pipeline.js";
import { loadConfig } from "./config/load.js";
import { buildPdf } from "./render/pdf.js";
import { startPreviewServer } from "./preview/server.js";

const cli = cac("mdpub");

type BuildOpts = {
  out: string;
  flag?: string | string[];
  html: boolean;
  latex: boolean;
  pdf?: boolean;
};

type PreviewOpts = {
  port: number | string;
  flag?: string | string[];
};

cli
  .command("build <entry>", "Build HTML and/or LaTeX from an MDX entry")
  .option("--out <dir>", "Output directory", { default: "out" })
  .option("--flag <flag>", "Conditional flag (repeatable)", { type: [String] })
  .option("--html", "Emit HTML", { default: true })
  .option("--latex", "Emit LaTeX (.tex)", { default: true })
  .option("--pdf", "Emit PDF via latexmk")
  .action(async (entry: string, opts: BuildOpts) => {
    const entryAbs = resolve(entry);
    const baseDir = dirname(entryAbs);
    const outDir = resolve(opts.out);
    await mkdir(outDir, { recursive: true });
    const { config } = await loadConfig(baseDir);
    const flags: string[] = Array.isArray(opts.flag) ? opts.flag : opts.flag ? [opts.flag] : [];
    const name = basename(entry, ".mdx");

    if (opts.html) {
      const r = await build({ entry: entryAbs, target: "html", flags, config, baseDir });
      const file = resolve(outDir, `${name}.html`);
      await writeFile(file, r.output, "utf8");
      console.log(`[html] ${file}`);
    }
    if (opts.latex || opts.pdf) {
      const r = await build({ entry: entryAbs, target: "latex", flags, config, baseDir });
      const file = resolve(outDir, `${name}.tex`);
      await writeFile(file, r.output, "utf8");
      console.log(`[latex] ${file}`);
      if (opts.pdf) {
        const pdf = await buildPdf({ tex: r.output, outDir, jobName: name });
        console.log(`[pdf]   ${pdf.pdfPath}`);
      }
    }
  });

cli
  .command("preview <entry>", "Live preview HTML with hot reload")
  .option("--port <n>", "Port", { default: 5173 })
  .option("--flag <flag>", "Conditional flag (repeatable)", { type: [String] })
  .action(async (entry: string, opts: PreviewOpts) => {
    const entryAbs = resolve(entry);
    const baseDir = dirname(entryAbs);
    const { config } = await loadConfig(baseDir);
    const flags: string[] = Array.isArray(opts.flag) ? opts.flag : opts.flag ? [opts.flag] : [];
    await startPreviewServer({
      entry: entryAbs,
      baseDir,
      port: Number(opts.port),
      flags,
      config,
    });
  });

cli.help();
cli.parse();
