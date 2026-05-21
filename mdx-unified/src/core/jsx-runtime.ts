import type { DocNode, ElementNode, FragmentNode, SourcePos } from "./doc.js";
import { isDocNode } from "./doc.js";

export type JsxChildren = JsxChild | JsxChild[];
export type JsxChild =
  | DocNode
  | string
  | number
  | boolean
  | null
  | undefined
  | JsxChild[];

export type JsxTag =
  | string
  | ((props: Record<string, unknown>) => DocNode | DocNode[] | JsxChild);

export const Fragment = Symbol.for("mdpub.fragment");

type JsxSource = { fileName?: string; lineNumber?: number; columnNumber?: number };

function toPos(source?: JsxSource): SourcePos | undefined {
  if (!source) return undefined;
  const line = source.lineNumber;
  const column = source.columnNumber;
  if (typeof line !== "number" || typeof column !== "number") return undefined;
  return { file: source.fileName, line, column };
}

function normaliseChild(child: JsxChild): DocNode[] {
  if (child === null || child === undefined || child === false || child === true) {
    return [];
  }
  if (Array.isArray(child)) {
    return child.flatMap(normaliseChild);
  }
  if (typeof child === "string") {
    return child.length === 0 ? [] : [{ type: "text", value: child }];
  }
  if (typeof child === "number") {
    return [{ type: "text", value: String(child) }];
  }
  if (isDocNode(child)) {
    if (child.type === "fragment") return child.children;
    return [child];
  }
  return [];
}

function collectChildren(propChildren: unknown): DocNode[] {
  if (propChildren === undefined) return [];
  if (Array.isArray(propChildren)) {
    return propChildren.flatMap((c) => normaliseChild(c as JsxChild));
  }
  return normaliseChild(propChildren as JsxChild);
}

export function jsx(
  tag: JsxTag | typeof Fragment,
  props: Record<string, unknown>,
  _key?: string | number,
  _isStaticChildren?: boolean,
  source?: JsxSource,
): DocNode {
  return jsxImpl(tag, props, source);
}

export const jsxs = jsx;
export const jsxDEV = jsx;

function jsxImpl(
  tag: JsxTag | typeof Fragment,
  rawProps: Record<string, unknown>,
  source?: JsxSource,
): DocNode {
  const props = { ...(rawProps ?? {}) };
  const childrenRaw = props.children;
  delete props.children;
  const childNodes = collectChildren(childrenRaw);
  const pos = toPos(source);

  if (tag === Fragment) {
    const f: FragmentNode = { type: "fragment", children: childNodes };
    if (pos) f.pos = pos;
    return f;
  }

  if (typeof tag === "function") {
    const result = tag({ ...props, children: childNodes });
    const arr = Array.isArray(result) ? result : [result];
    const normalised = arr.flatMap((r) => normaliseChild(r as JsxChild));
    if (normalised.length === 1) return normalised[0]!;
    const f: FragmentNode = { type: "fragment", children: normalised };
    if (pos) f.pos = pos;
    return f;
  }

  const el: ElementNode = {
    type: "element",
    tag,
    props,
    children: childNodes,
  };
  if (pos) el.pos = pos;
  return el;
}

declare global {
  namespace JSX {
    type Element = DocNode;
    interface IntrinsicElements {
      [tag: string]: Record<string, unknown>;
    }
    interface ElementChildrenAttribute {
      children: object;
    }
  }
}
