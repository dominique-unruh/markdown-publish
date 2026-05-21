import type { MathNode, SymbolEntry } from "./doc.js";
import { tryGetContext } from "./context.js";

export type FormulaOptions = {
  display?: boolean;
  label?: string;
  symbols?: Record<string, string>;
};

const SYMBOL_PATTERN = /\\([A-Za-z]+)/g;
const GREEK_AND_OPS = new Set([
  "alpha", "beta", "gamma", "delta", "epsilon", "varepsilon", "zeta", "eta",
  "theta", "vartheta", "iota", "kappa", "lambda", "mu", "nu", "xi", "pi", "varpi",
  "rho", "varrho", "sigma", "varsigma", "tau", "upsilon", "phi", "varphi",
  "chi", "psi", "omega",
  "Gamma", "Delta", "Theta", "Lambda", "Xi", "Pi", "Sigma", "Upsilon", "Phi",
  "Psi", "Omega",
  "infty", "partial", "nabla", "forall", "exists", "emptyset", "in", "notin",
  "subset", "supset", "subseteq", "supseteq", "cup", "cap", "setminus",
  "to", "rightarrow", "leftarrow", "mapsto", "Rightarrow", "Leftarrow",
  "leftrightarrow", "iff", "implies",
  "leq", "geq", "neq", "approx", "equiv", "sim", "simeq",
  "sum", "prod", "int", "oint", "cdot", "times", "pm", "mp",
  "mathbb", "mathcal", "mathbf", "mathfrak", "mathrm", "mathit", "mathsf",
  "frac", "sqrt", "binom",
  "left", "right", "big", "Big", "bigg", "Bigg",
  "begin", "end", "newcommand",
]);

function extractSymbols(latex: string): string[] {
  const stripped = stripMacroArgs(latex);
  const found = new Set<string>();
  SYMBOL_PATTERN.lastIndex = 0;
  let m: RegExpExecArray | null;
  while ((m = SYMBOL_PATTERN.exec(stripped)) !== null) {
    const name = m[1]!;
    if (GREEK_AND_OPS.has(name)) continue;
    found.add(`\\${name}`);
  }
  for (const tok of stripped.matchAll(/[A-Za-z]/g)) {
    const idx = tok.index ?? 0;
    const before = stripped[idx - 1] ?? "";
    const after = stripped[idx + 1] ?? "";
    if (/[A-Za-z]/.test(before) || /[A-Za-z]/.test(after)) continue;
    if (before === "\\") continue;
    found.add(tok[0]);
  }
  return [...found].sort();
}

function stripMacroArgs(s: string): string {
  let out = "";
  let i = 0;
  while (i < s.length) {
    if (s[i] === "\\" && /[A-Za-z]/.test(s[i + 1] ?? "")) {
      const start = i;
      i++;
      while (i < s.length && /[A-Za-z]/.test(s[i]!)) i++;
      out += s.slice(start, i);
    } else if (s[i] === "_" || s[i] === "^") {
      i++;
      if (s[i] === "{") {
        let depth = 1;
        i++;
        while (i < s.length && depth > 0) {
          if (s[i] === "{") depth++;
          else if (s[i] === "}") depth--;
          if (depth > 0) i++;
        }
        i++;
      } else {
        i++;
      }
    } else {
      out += s[i];
      i++;
    }
  }
  return out;
}

export function formula(src: string, opts: FormulaOptions = {}): MathNode {
  const display = opts.display ?? false;
  const symbolList: SymbolEntry[] = extractSymbols(src).map((symbol) => ({
    symbol,
    meaning: opts.symbols?.[symbol],
  }));

  const ctx = tryGetContext();
  if (ctx) {
    for (const entry of symbolList) {
      const existing = ctx.symbols.get(entry.symbol);
      if (existing && entry.meaning) {
        ctx.symbols.set(entry.symbol, { ...existing, meaning: entry.meaning });
      } else if (!existing) {
        ctx.symbols.set(entry.symbol, entry);
      }
    }
  }

  const node: MathNode = {
    type: "math",
    latex: src,
    display,
    symbols: symbolList,
  };
  if (opts.label) node.label = opts.label;
  return node;
}

export { extractSymbols };
