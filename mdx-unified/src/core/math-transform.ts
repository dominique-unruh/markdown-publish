import type { DocNode, ElementNode, MathNode } from "./doc.js";
import type { RenderContext } from "./context.js";
import { extractSymbols } from "./formula.js";
import { macroByName, registerMacroIntoContext } from "./macros/registry.js";

function classSet(v: unknown): Set<string> {
  const out = new Set<string>();
  if (Array.isArray(v)) {
    for (const c of v) if (typeof c === "string") out.add(c);
  } else if (typeof v === "string") {
    for (const c of v.split(/\s+/)) if (c) out.add(c);
  }
  return out;
}

function textContent(children: DocNode[]): string {
  let s = "";
  for (const c of children) {
    if (c.type === "text") s += c.value;
    else if (c.type === "element" || c.type === "fragment") s += textContent(c.children);
  }
  return s;
}

export function wrapMathNodes(node: DocNode): DocNode {
  switch (node.type) {
    case "fragment":
      return { ...node, children: node.children.map(wrapMathNodes) };
    case "include":
      return { ...node, resolved: (node.resolved ?? []).map(wrapMathNodes) };
    case "element": {
      const newChildren = node.children.map(wrapMathNodes);
      const updated: ElementNode = { ...node, children: newChildren };
      const tag = updated.tag.toLowerCase();

      if (tag === "code") {
        const cls = classSet(updated.props.className);
        if (cls.has("language-math")) {
          const display = cls.has("math-display");
          const latex = textContent(updated.children);
          const math: MathNode = {
            type: "math",
            latex,
            display,
            symbols: extractSymbols(latex).map((s) => ({ symbol: s })),
          };
          const ds = updated.props["data-start"];
          const de = updated.props["data-end"];
          if (typeof ds === "string") math.dataStart = ds;
          if (typeof de === "string") math.dataEnd = de;
          return math;
        }
      }
      if (
        tag === "pre" &&
        newChildren.length === 1 &&
        newChildren[0]!.type === "math" &&
        newChildren[0]!.display
      ) {
        const math = newChildren[0] as MathNode;
        if (!math.dataStart && typeof updated.props["data-start"] === "string") {
          math.dataStart = updated.props["data-start"];
        }
        if (!math.dataEnd && typeof updated.props["data-end"] === "string") {
          math.dataEnd = updated.props["data-end"];
        }
        return math;
      }
      return updated;
    }
    default:
      return node;
  }
}

export function collectMath(node: DocNode, ctx: RenderContext): void {
  switch (node.type) {
    case "math": {
      for (const sym of node.symbols) {
        if (!ctx.symbols.has(sym.symbol)) ctx.symbols.set(sym.symbol, sym);
      }
      for (const m of node.latex.matchAll(/\\([A-Za-z]+)/g)) {
        const macro = macroByName(m[1]!);
        if (macro) registerMacroIntoContext(ctx, macro);
      }
      return;
    }
    case "fragment":
      for (const c of node.children) collectMath(c, ctx);
      return;
    case "include":
      for (const c of node.resolved ?? []) collectMath(c, ctx);
      return;
    case "element":
      for (const c of node.children) collectMath(c, ctx);
      return;
  }
}
