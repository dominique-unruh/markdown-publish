import { spawn } from "node:child_process";
import { resolve } from "node:path";
import type { PreviewConfig } from "../config/schema.js";

export type EditorTarget = { file: string; line: number; column: number };

export interface EditorAdapter {
  name: string;
  open(target: EditorTarget): Promise<void>;
}

export class EmacsclientAdapter implements EditorAdapter {
  readonly name = "emacs";
  async open(target: EditorTarget): Promise<void> {
    if (!target.file) throw new Error("no file in jump target");
    const abs = resolve(target.file);
    const pos = `+${target.line}:${target.column}`;
    const proc = spawn("emacsclient", ["--no-wait", pos, abs], {
      stdio: ["ignore", "pipe", "pipe"],
    });
    let stderr = "";
    proc.stderr.on("data", (b) => (stderr += b.toString()));
    const code: number = await new Promise((resolveExit) => {
      proc.once("error", () => resolveExit(127));
      proc.once("exit", (c) => resolveExit(c ?? 1));
    });
    if (code !== 0) {
      throw new Error(`emacsclient exited ${code}: ${stderr.trim() || "no output"}`);
    }
  }
}

export class VSCodeAdapter implements EditorAdapter {
  readonly name = "vscode";
  async open(target: EditorTarget): Promise<void> {
    const abs = resolve(target.file);
    const arg = `${abs}:${target.line}:${target.column}`;
    spawn("code", ["--goto", arg], { detached: true, stdio: "ignore" }).unref();
  }
}

export function getAdapter(cfg: PreviewConfig): EditorAdapter {
  switch (cfg.editor) {
    case "vscode":
      return new VSCodeAdapter();
    case "emacs":
    default:
      return new EmacsclientAdapter();
  }
}

export async function openInEditor(target: EditorTarget, cfg: PreviewConfig): Promise<void> {
  const adapter = getAdapter(cfg);
  await adapter.open(target);
}
