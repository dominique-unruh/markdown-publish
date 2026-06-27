import { AsyncLocalStorage } from "node:async_hooks";
import type { MathMacro } from "./macros/registry.js";
import type { SymbolEntry } from "./doc.js";

export type RenderTarget = "html" | "latex";

export type RenderContext = {
  target: RenderTarget;
  flags: Set<string>;
  macros: Map<string, MathMacro>;
  symbols: Map<string, SymbolEntry>;
  requiredPackages: Set<string>;
  baseDir: string;
};

export function createContext(opts: {
  target: RenderTarget;
  flags?: Iterable<string>;
  baseDir: string;
}): RenderContext {
  return {
    target: opts.target,
    flags: new Set(opts.flags ?? []),
    macros: new Map(),
    symbols: new Map(),
    requiredPackages: new Set(),
    baseDir: opts.baseDir,
  };
}

const storage = new AsyncLocalStorage<RenderContext>();

export function withContext<T>(ctx: RenderContext, fn: () => T): T {
  return storage.run(ctx, fn);
}

export function getContext(): RenderContext {
  const ctx = storage.getStore();
  if (!ctx) {
    throw new Error(
      "No render context active. Components must be evaluated inside withContext().",
    );
  }
  return ctx;
}

export function tryGetContext(): RenderContext | null {
  return storage.getStore() ?? null;
}
