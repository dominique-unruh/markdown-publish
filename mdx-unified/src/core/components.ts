import type { DocNode, ElementNode, FragmentNode, IncludeNode, RawNode } from "./doc.js";
import { tryGetContext } from "./context.js";

type ChildrenProp = { children?: DocNode | DocNode[] };

function asChildren(children?: DocNode | DocNode[]): DocNode[] {
  if (children === undefined) return [];
  return Array.isArray(children) ? children : [children];
}

export function Section(
  props: { title?: string; level?: number } & ChildrenProp & Record<string, unknown>,
): ElementNode {
  const { title, level, children, ...rest } = props;
  return {
    type: "element",
    tag: "section",
    props: { title: title ?? "", level: level ?? 2, ...rest },
    children: asChildren(children as DocNode | DocNode[] | undefined),
  };
}

export function When(props: { flag: string } & ChildrenProp): DocNode {
  const ctx = tryGetContext();
  const active = ctx?.flags.has(props.flag) ?? false;
  const kids = active ? asChildren(props.children) : [];
  const f: FragmentNode = { type: "fragment", children: kids };
  return f;
}

export function Unless(props: { flag: string } & ChildrenProp): DocNode {
  const ctx = tryGetContext();
  const active = ctx?.flags.has(props.flag) ?? false;
  const kids = active ? [] : asChildren(props.children);
  const f: FragmentNode = { type: "fragment", children: kids };
  return f;
}

export function If(props: { cond: unknown } & ChildrenProp): DocNode {
  const kids = props.cond ? asChildren(props.children) : [];
  const f: FragmentNode = { type: "fragment", children: kids };
  return f;
}

export function Raw(props: { target?: "latex" | "html" | "both"; value: string }): RawNode {
  return { type: "raw", target: props.target ?? "both", value: props.value };
}

export function Include(props: { src: string }): IncludeNode {
  return { type: "include", ref: props.src };
}

export function SymbolIndex(props: ChildrenProp & Record<string, unknown> = {}): ElementNode {
  const { children: _children, ...rest } = props;
  return { type: "element", tag: "symbol-index", props: rest, children: [] };
}
