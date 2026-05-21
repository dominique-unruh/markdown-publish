import { tryGetContext } from "../context.js";

export type MathMacro = {
  name: string;
  arity: number;
  latex: string;
  requires?: string[];
  call: (...args: string[]) => string;
};

export type MathMacroSpec = {
  name: string;
  arity?: number;
  latex: string;
  requires?: string[];
};

const knownMacros = new Map<string, MathMacro>();

export function macroByName(name: string): MathMacro | undefined {
  return knownMacros.get(name);
}

export function mathMacro(spec: MathMacroSpec): MathMacro {
  const arity = spec.arity ?? 0;
  const macro: MathMacro = {
    name: spec.name,
    arity,
    latex: spec.latex,
    requires: spec.requires,
    call: (...args: string[]) => {
      registerMacro(macro);
      if (args.length !== arity) {
        throw new Error(
          `Math macro \\${spec.name} expects ${arity} arg(s), got ${args.length}`,
        );
      }
      if (arity === 0) return `\\${spec.name}`;
      return `\\${spec.name}{${args.join("}{")}}`;
    },
  };
  knownMacros.set(spec.name, macro);
  registerMacro(macro);
  return macro;
}

export function registerMacroIntoContext(
  ctx: {
    macros: Map<string, MathMacro>;
    requiredPackages: Set<string>;
  },
  macro: MathMacro,
): void {
  const existing = ctx.macros.get(macro.name);
  if (existing && (existing.latex !== macro.latex || existing.arity !== macro.arity)) {
    throw new Error(
      `Math macro \\${macro.name} redefined with conflicting body/arity`,
    );
  }
  ctx.macros.set(macro.name, macro);
  for (const pkg of macro.requires ?? []) ctx.requiredPackages.add(pkg);
}

export function defineMacro(macro: MathMacro): void {
  registerMacro(macro);
}

function registerMacro(macro: MathMacro): void {
  const ctx = tryGetContext();
  if (!ctx) return;
  const existing = ctx.macros.get(macro.name);
  if (existing && (existing.latex !== macro.latex || existing.arity !== macro.arity)) {
    throw new Error(
      `Math macro \\${macro.name} redefined with conflicting body/arity`,
    );
  }
  ctx.macros.set(macro.name, macro);
  for (const pkg of macro.requires ?? []) ctx.requiredPackages.add(pkg);
}

export function preambleNewcommands(macros: Iterable<MathMacro>): string[] {
  const out: string[] = [];
  for (const m of macros) {
    if (m.arity === 0) {
      out.push(`\\newcommand{\\${m.name}}{${m.latex}}`);
    } else {
      out.push(`\\newcommand{\\${m.name}}[${m.arity}]{${m.latex}}`);
    }
  }
  return out;
}

export function mathjaxMacros(macros: Iterable<MathMacro>): Record<string, string | [string, number]> {
  const out: Record<string, string | [string, number]> = {};
  for (const m of macros) {
    if (m.arity === 0) out[m.name] = m.latex;
    else out[m.name] = [m.latex, m.arity];
  }
  return out;
}
