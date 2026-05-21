import { spawn } from "node:child_process";
import { writeFile, mkdir, readFile } from "node:fs/promises";
import { existsSync } from "node:fs";
import { basename, dirname, join, resolve } from "node:path";

export type PdfResult = {
  pdfPath: string;
  texPath: string;
  log?: string;
};

export type PdfError = {
  message: string;
  log: string;
  texPath: string;
};

export async function buildPdf(opts: {
  tex: string;
  outDir: string;
  jobName?: string;
}): Promise<PdfResult> {
  const job = opts.jobName ?? "main";
  const outDir = resolve(opts.outDir);
  await mkdir(outDir, { recursive: true });
  const texPath = join(outDir, `${job}.tex`);
  await writeFile(texPath, opts.tex, "utf8");

  const tool = (await hasBinary("latexmk")) ? "latexmk" : "pdflatex";
  const args =
    tool === "latexmk"
      ? ["-pdf", "-interaction=nonstopmode", "-halt-on-error", "-synctex=1", basename(texPath)]
      : ["-interaction=nonstopmode", "-halt-on-error", "-synctex=1", basename(texPath)];

  const proc = spawn(tool, args, { cwd: outDir });
  let stdout = "";
  let stderr = "";
  proc.stdout.on("data", (b) => (stdout += b.toString()));
  proc.stderr.on("data", (b) => (stderr += b.toString()));
  const code: number = await new Promise((resolveExit, rejectExit) => {
    proc.once("error", rejectExit);
    proc.once("exit", (c) => resolveExit(c ?? 1));
  });

  const logPath = join(outDir, `${job}.log`);
  const log = existsSync(logPath) ? await readFile(logPath, "utf8") : stdout + "\n" + stderr;
  const pdfPath = join(outDir, `${job}.pdf`);
  if (code !== 0 || !existsSync(pdfPath)) {
    const summary = summariseLog(log);
    const err: PdfError = { message: summary, log, texPath };
    throw Object.assign(new Error(`${tool} failed: ${summary}`), err);
  }
  return { pdfPath, texPath, log };
}

async function hasBinary(name: string): Promise<boolean> {
  return new Promise((resolveExit) => {
    const p = spawn("sh", ["-c", `command -v ${name}`]);
    p.once("exit", (c) => resolveExit(c === 0));
    p.once("error", () => resolveExit(false));
  });
}

function summariseLog(log: string): string {
  const lines = log.split("\n");
  const errIdx = lines.findIndex((l) => l.startsWith("! "));
  if (errIdx === -1) return "no LaTeX error message extracted; see full log";
  return lines
    .slice(errIdx, Math.min(errIdx + 6, lines.length))
    .join("\n");
}
