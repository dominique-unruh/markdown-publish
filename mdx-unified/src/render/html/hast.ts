import type { Root, Element, ElementContent, Properties } from "hast";
import type { DocNode, ElementNode, MathNode } from "../../core/doc.js";
import type { RenderContext } from "../../core/context.js";

function el(
  tagName: string,
  properties: Properties,
  children: ElementContent[],
): Element {
  return { type: "element", tagName, properties, children };
}

function carryPositionProps(src: Record<string, unknown>, dest: Properties): void {
  for (const k of ["data-start", "data-end"] as const) {
    const v = src[k];
    if (typeof v === "string") dest[k] = v;
  }
}

function text(value: string): ElementContent {
  return { type: "text", value };
}

export function toHast(doc: DocNode, ctx: RenderContext): Root {
  const root: Root = { type: "root", children: [] };
  pushAll(doc, ctx, root.children as ElementContent[]);
  return root;
}

function pushAll(node: DocNode, ctx: RenderContext, out: ElementContent[]): void {
  for (const r of renderNode(node, ctx)) out.push(r);
}

function renderNode(node: DocNode, ctx: RenderContext): ElementContent[] {
  switch (node.type) {
    case "text":
      return [text(node.value)];
    case "math":
      return [renderMath(node)];
    case "raw":
      if (node.target === "latex") return [];
      return [{ type: "raw", value: node.value } as unknown as ElementContent];
    case "fragment":
      return node.children.flatMap((c) => renderNode(c, ctx));
    case "include":
      return (node.resolved ?? []).flatMap((c) => renderNode(c, ctx));
    case "element":
      return [renderElement(node, ctx)];
  }
}

function renderElement(node: ElementNode, ctx: RenderContext): Element {
  const children = node.children.flatMap((c) => renderNode(c, ctx));
  const tag = node.tag.toLowerCase();
  switch (tag) {
    case "mdpub-expr": {
      const props: Properties = { className: ["mdpub-expr"] };
      carryPositionProps(node.props, props);
      return el("span", props, children);
    }
    case "section": {
      const level = Math.max(1, Math.min(6, Number(node.props.level ?? 2)));
      const title = String(node.props.title ?? "");
      const sectionProps: Properties = {};
      carryPositionProps(node.props, sectionProps);
      const heading = el(`h${level}`, {}, [text(title)]);
      return el("section", sectionProps, [heading, ...children]);
    }
    case "symbol-index":
      return renderSymbolIndex(ctx, node.props);
    case "img": {
      const props: Properties = {};
      if (typeof node.props.src === "string") props.src = node.props.src;
      if (typeof node.props.alt === "string") props.alt = node.props.alt;
      carryPositionProps(node.props, props);
      return el("img", props, []);
    }
    case "a": {
      const props: Properties = {};
      if (typeof node.props.href === "string") props.href = node.props.href;
      carryPositionProps(node.props, props);
      return el("a", props, children);
    }
    default: {
      const props: Properties = sanitiseProps(node.props);
      return el(tag, props, children);
    }
  }
}

function sanitiseProps(raw: Record<string, unknown>): Properties {
  const out: Properties = {};
  for (const [k, v] of Object.entries(raw)) {
    if (v == null) continue;
    if (typeof v === "string" || typeof v === "number" || typeof v === "boolean") {
      out[k] = v;
    } else if (Array.isArray(v) && v.every((x) => typeof x === "string" || typeof x === "number")) {
      out[k] = v as (string | number)[];
    }
  }
  return out;
}

function renderMath(node: MathNode): Element {
  const cls = node.display
    ? ["language-math", "math-display"]
    : ["language-math", "math-inline"];
  const code = el("code", { className: cls }, [text(node.latex)]);
  const inner = node.display ? el("pre", {}, [code]) : code;
  if (node.dataStart || node.dataEnd) {
    const wrapProps: Properties = { className: ["mdpub-expr"] };
    if (node.dataStart) wrapProps["data-start"] = node.dataStart;
    if (node.dataEnd) wrapProps["data-end"] = node.dataEnd;
    return el("span", wrapProps, [inner]);
  }
  return inner;
}

function renderSymbolIndex(
  ctx: RenderContext,
  sourceProps: Record<string, unknown>,
): Element {
  const wrapperProps: Properties = { className: ["symbol-index"], id: "symbols" };
  carryPositionProps(sourceProps, wrapperProps);
  const rows = [...ctx.symbols.values()];
  if (!rows.length) {
    return el("section", wrapperProps, [el("p", {}, [text("(no symbols indexed)")])]);
  }
  const header = el("tr", {}, [
    el("th", {}, [text("Symbol")]),
    el("th", {}, [text("Meaning")]),
  ]);
  const body = rows.map((r) =>
    el("tr", {}, [
      el("td", {}, [
        el("code", { className: ["language-math", "math-inline"] }, [text(r.symbol.replace(/^\\/, ""))]),
      ]),
      el("td", {}, [text(r.meaning ?? "")]),
    ]),
  );
  return el(wrapperProps.className ? "section" : "section", wrapperProps, [
    el("h2", {}, [text("Symbol Index")]),
    el("table", {}, [el("thead", {}, [header]), el("tbody", {}, body)]),
  ]);
}
