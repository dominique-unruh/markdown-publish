import type { DocNode } from "../../core/doc.js";
import type { RenderContext } from "../../core/context.js";
import type { MdpubConfig } from "../../config/schema.js";
import { renderElement, renderMath } from "./elements.js";
import { escapeText } from "./escape.js";
import { buildPreamble } from "./preamble.js";
import { softWrap } from "./wrap.js";

type Emit = { inline: string; block: string };

function emit(node: DocNode, ctx: RenderContext): Emit {
  switch (node.type) {
    case "text":
      return { inline: escapeText(node.value), block: "" };
    case "math": {
      const m = renderMath(node);
      return { inline: m.inline ?? "", block: m.block ?? "" };
    }
    case "raw":
      if (node.target === "html") return { inline: "", block: "" };
      return { inline: node.value, block: node.value };
    case "fragment":
      return emitChildren(node.children, ctx);
    case "include":
      return emitChildren(node.resolved ?? [], ctx);
    case "element": {
      const e = renderElement(node, ctx, (children) => emitChildren(children, ctx));
      return { inline: e.inline ?? "", block: e.block ?? "" };
    }
  }
}

function emitChildren(children: DocNode[], ctx: RenderContext): Emit {
  const inlineParts: string[] = [];
  const blockParts: string[] = [];
  for (const child of children) {
    const e = emit(child, ctx);
    if (e.block) {
      if (inlineParts.length) {
        blockParts.push(inlineParts.join(""));
        inlineParts.length = 0;
      }
      blockParts.push(e.block);
    } else if (e.inline) {
      inlineParts.push(e.inline);
    }
  }
  if (inlineParts.length) blockParts.push(inlineParts.join(""));
  return {
    inline: blockParts.join(" "),
    block: blockParts.join("\n\n"),
  };
}

export async function renderLatex(
  doc: DocNode,
  ctx: RenderContext,
  config: MdpubConfig,
): Promise<string> {
  const body = emit(doc, ctx).block;
  const preamble = buildPreamble(ctx, config);
  const wrapped = softWrap(body, config.latex.lineWidth);
  return `${preamble}\n\n\\begin{document}\n\n${wrapped}\n\n\\end{document}\n`;
}
