export type SourcePos = {
  file?: string;
  line: number;
  column: number;
  endLine?: number;
  endColumn?: number;
};

export type DocNode =
  | TextNode
  | ElementNode
  | MathNode
  | IncludeNode
  | RawNode
  | FragmentNode;

export type TextNode = {
  type: "text";
  value: string;
  pos?: SourcePos;
};

export type ElementNode = {
  type: "element";
  tag: string;
  props: Record<string, unknown>;
  children: DocNode[];
  pos?: SourcePos;
};

export type MathNode = {
  type: "math";
  latex: string;
  display: boolean;
  symbols: SymbolEntry[];
  label?: string;
  pos?: SourcePos;
  dataStart?: string;
  dataEnd?: string;
};

export type SymbolEntry = {
  symbol: string;
  meaning?: string;
};

export type IncludeNode = {
  type: "include";
  ref: string;
  resolved?: DocNode[];
  pos?: SourcePos;
};

export type RawNode = {
  type: "raw";
  target: "latex" | "html" | "both";
  value: string;
  pos?: SourcePos;
};

export type FragmentNode = {
  type: "fragment";
  children: DocNode[];
  pos?: SourcePos;
};

export function isDocNode(value: unknown): value is DocNode {
  return (
    typeof value === "object" &&
    value !== null &&
    "type" in value &&
    typeof (value as { type: unknown }).type === "string" &&
    [
      "text",
      "element",
      "math",
      "include",
      "raw",
      "fragment",
    ].includes((value as { type: string }).type)
  );
}

export function children(node: DocNode): DocNode[] {
  if (node.type === "element" || node.type === "fragment") return node.children;
  if (node.type === "include") return node.resolved ?? [];
  return [];
}
