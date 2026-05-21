type AnyNode = {
  type: string;
  name?: string;
  attributes?: Array<{ type: string; name?: string; value?: unknown }>;
  position?: { start: { line: number; column: number }; end: { line: number; column: number } };
  children?: AnyNode[];
};

export function remarkWrapExpressions() {
  return (tree: AnyNode, file: { path?: string }) => {
    const fileName = file?.path ?? "";
    walk(tree, fileName);
  };
}

function walk(node: AnyNode, fileName: string): void {
  if (!node || typeof node !== "object") return;
  if (Array.isArray(node.children)) {
    for (const c of node.children) walk(c, fileName);
    node.children = node.children.map((c) => maybeWrap(c, fileName));
  }
}

function maybeWrap(c: AnyNode, fileName: string): AnyNode {
  if (
    (c.type !== "mdxTextExpression" && c.type !== "mdxFlowExpression") ||
    !c.position
  ) {
    return c;
  }
  const start = `${fileName}:${c.position.start.line}:${c.position.start.column}`;
  const end = `${fileName}:${c.position.end.line}:${c.position.end.column}`;
  const isFlow = c.type === "mdxFlowExpression";
  return {
    type: isFlow ? "mdxJsxFlowElement" : "mdxJsxTextElement",
    name: "mdpub-expr",
    attributes: [
      { type: "mdxJsxAttribute", name: "data-start", value: start },
      { type: "mdxJsxAttribute", name: "data-end", value: end },
    ],
    children: [c],
    position: c.position,
  };
}
