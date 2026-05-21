import { unified } from "unified";
import rehypeMathjax from "rehype-mathjax/chtml";
import rehypeStringify from "rehype-stringify";
import type { DocNode } from "../../core/doc.js";
import type { RenderContext } from "../../core/context.js";
import type { MdpubConfig } from "../../config/schema.js";
import { mathjaxMacros } from "../../core/macros/registry.js";
import { toHast } from "./hast.js";

const MATHJAX_FONT_URL =
  "https://cdn.jsdelivr.net/npm/mathjax@3/es5/output/chtml/fonts/woff-v2";

export function renderHtml(
  doc: DocNode,
  ctx: RenderContext,
  config: MdpubConfig,
): string {
  const root = toHast(doc, ctx);
  const macros = mathjaxMacros(ctx.macros.values());
  const processor = unified()
    .use(rehypeMathjax, {
      tex: { macros } as never,
      chtml: { fontURL: MATHJAX_FONT_URL },
    })
    .use(rehypeStringify, { allowDangerousHtml: true });
  const body = processor.stringify(processor.runSync(root) as typeof root);
  return assembleHtmlDocument(body, config);
}

function assembleHtmlDocument(body: string, config: MdpubConfig): string {
  const cssLinks = config.html.css
    .map((href) => `<link rel="stylesheet" href="${escapeAttr(href)}">`)
    .join("\n  ");
  return `<!doctype html>
<html lang="${escapeAttr(config.html.lang)}">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>${escapeAttr(config.html.title)}</title>
  ${cssLinks}
  <style>
    body { max-width: 48rem; margin: 2rem auto; font-family: system-ui, sans-serif; line-height: 1.55; padding: 0 1rem; }
    pre, code { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; }
    pre { padding: 0.6rem 0.8rem; background: #f4f4f4; border-radius: 4px; overflow-x: auto; }
    code:not(pre code) { padding: 0.1rem 0.3rem; background: #f4f4f4; border-radius: 3px; }
    table { border-collapse: collapse; }
    th, td { border: 1px solid #ddd; padding: 0.3rem 0.6rem; text-align: left; }
    .symbol-index { margin-top: 2rem; }
  </style>
</head>
<body>
${body}
</body>
</html>
`;
}

function escapeAttr(s: string): string {
  return s
    .replace(/&/g, "&amp;")
    .replace(/"/g, "&quot;")
    .replace(/</g, "&lt;");
}
