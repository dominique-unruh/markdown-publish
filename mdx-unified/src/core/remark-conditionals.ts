import { parseExpressionAt } from "acorn";

type AnyNode = {
  type: string;
  name?: string;
  value?: string;
  attributes?: unknown;
  children?: AnyNode[];
  position?: unknown;
  data?: { directiveLabel?: boolean; [k: string]: unknown };
};

const DIRECTIVE_KINDS = new Set([
  "containerDirective",
  "leafDirective",
  "textDirective",
]);

export function remarkConditionals() {
  return (tree: AnyNode) => walk(tree);
}

function walk(node: AnyNode): void {
  if (!node || !Array.isArray(node.children)) return;
  for (let i = 0; i < node.children.length; i++) {
    const c = node.children[i]!;
    walk(c);
    if (DIRECTIVE_KINDS.has(c.type) && (c.name === "if" || c.name === "unless")) {
      const replacement = transformDirective(c);
      if (replacement) node.children[i] = replacement;
    }
  }
}

function transformDirective(c: AnyNode): AnyNode | null {
  const labelChild = (c.children ?? []).find((ch) => ch.data?.directiveLabel);
  let condSource: string | null = null;
  if (labelChild) condSource = extractText(labelChild).trim();
  else {
    const attrs = c.attributes as Record<string, string> | undefined;
    if (attrs && typeof attrs.cond === "string") condSource = attrs.cond.trim();
  }
  if (!condSource) {
    throw new Error(
      `:::${c.name}: condition missing — write \`:::${c.name}[cond]\` or \`:::${c.name}{cond="..."}\``,
    );
  }

  const wrapped = c.name === "unless" ? `!(${condSource})` : condSource;
  let estreeProgram;
  try {
    const expr = parseExpressionAt(wrapped, 0, {
      ecmaVersion: 2022,
      sourceType: "module",
    });
    estreeProgram = {
      type: "Program",
      sourceType: "module",
      body: [{ type: "ExpressionStatement", expression: expr }],
    };
  } catch (err) {
    throw new Error(
      `:::${c.name}[${condSource}]: invalid JS expression — ${(err as Error).message}`,
    );
  }

  const innerChildren = (c.children ?? []).filter((ch) => !ch.data?.directiveLabel);

  return {
    type: "mdxJsxFlowElement",
    name: "If",
    attributes: [
      {
        type: "mdxJsxAttribute",
        name: "cond",
        value: {
          type: "mdxJsxAttributeValueExpression",
          value: wrapped,
          data: { estree: estreeProgram },
        },
      },
    ],
    children: innerChildren,
    position: c.position,
  } as AnyNode;
}

function extractText(node: AnyNode): string {
  if (node.type === "text") return node.value ?? "";
  if (Array.isArray(node.children)) {
    return node.children.map(extractText).join("");
  }
  return "";
}
