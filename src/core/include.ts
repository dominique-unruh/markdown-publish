import { resolve, dirname } from "node:path";
import type { DocNode, IncludeNode } from "./doc.js";
import { compileMdx } from "../pipeline.js";
import type { RenderContext } from "./context.js";
import { withContext } from "./context.js";

export async function resolveIncludes(
  node: DocNode,
  ctx: RenderContext,
): Promise<DocNode> {
  if (node.type === "include") {
    const absPath = resolve(ctx.baseDir, node.ref);
    const child = await withContext(
      { ...ctx, baseDir: dirname(absPath) },
      async () => {
        const sub = await compileMdx(absPath);
        return resolveIncludes(sub, { ...ctx, baseDir: dirname(absPath) });
      },
    );
    const resolved: IncludeNode = { ...node, resolved: [child] };
    return resolved;
  }
  if (node.type === "element" || node.type === "fragment") {
    const newChildren = await Promise.all(
      node.children.map((c) => resolveIncludes(c, ctx)),
    );
    return { ...node, children: newChildren } as DocNode;
  }
  return node;
}
