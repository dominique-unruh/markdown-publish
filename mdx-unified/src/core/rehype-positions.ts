type AnyNode = {
  type: string;
  position?: { start: { line: number; column: number }; end: { line: number; column: number } };
  properties?: Record<string, unknown>;
  attributes?: Array<{ type: string; name?: string; value?: unknown }>;
  children?: AnyNode[];
};

export function rehypeInjectPositions() {
  return (tree: AnyNode, file: { path?: string }) => {
    const fileName = file?.path ?? "";
    walk(tree, fileName);
  };
}

function walk(node: AnyNode, fileName: string): void {
  if (!node || typeof node !== "object") return;
  if (node.position) {
    const start = `${fileName}:${node.position.start.line}:${node.position.start.column}`;
    const end = `${fileName}:${node.position.end.line}:${node.position.end.column}`;
    if (node.type === "element") {
      node.properties = node.properties ?? {};
      node.properties["data-start"] = start;
      node.properties["data-end"] = end;
    } else if (
      node.type === "mdxJsxFlowElement" ||
      node.type === "mdxJsxTextElement"
    ) {
      node.attributes = node.attributes ?? [];
      setAttr(node.attributes, "data-start", start);
      setAttr(node.attributes, "data-end", end);
    }
  }
  if (Array.isArray(node.children)) {
    for (const c of node.children) walk(c, fileName);
  }
}

function setAttr(
  attrs: Array<{ type: string; name?: string; value?: unknown }>,
  name: string,
  value: string,
): void {
  const found = attrs.find((a) => a.type === "mdxJsxAttribute" && a.name === name);
  if (found) found.value = value;
  else attrs.push({ type: "mdxJsxAttribute", name, value });
}
