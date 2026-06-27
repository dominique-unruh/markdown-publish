import type { DocNode, ElementNode, MathNode } from "../../core/doc.js";
import type { RenderContext } from "../../core/context.js";
import { escapeText, escapeUrl } from "./escape.js";

export type LatexEmit = {
  inline?: string;
  block?: string;
};

const SECTION_LEVELS = ["section", "subsection", "subsubsection", "paragraph", "subparagraph"];

export function renderElement(
  node: ElementNode,
  ctx: RenderContext,
  renderChildren: (children: DocNode[]) => { inline: string; block: string },
): LatexEmit {
  const inner = renderChildren(node.children);
  const tag = node.tag.toLowerCase();

  switch (tag) {
    case "section": {
      const level = Math.max(1, Math.min(5, Number(node.props.level ?? 2)));
      const cmd = SECTION_LEVELS[level - 1] ?? "section";
      const title = String(node.props.title ?? "");
      const titleTex = escapeText(title);
      const headLine = `\\${cmd}{${titleTex}}`;
      const body = (inner.block || inner.inline).trim();
      return { block: body ? `${headLine}\n\n${body}` : headLine };
    }
    case "h1":
      return { block: `\\section{${inner.inline.trim()}}` };
    case "h2":
      return { block: `\\subsection{${inner.inline.trim()}}` };
    case "h3":
      return { block: `\\subsubsection{${inner.inline.trim()}}` };
    case "h4":
      return { block: `\\paragraph{${inner.inline.trim()}}` };
    case "h5":
    case "h6":
      return { block: `\\subparagraph{${inner.inline.trim()}}` };
    case "p":
    case "paragraph":
      return { block: inner.inline.trim() };
    case "em":
    case "i":
      return { inline: `\\emph{${inner.inline}}` };
    case "strong":
    case "b":
      return { inline: `\\textbf{${inner.inline}}` };
    case "code": {
      ctx.requiredPackages.add("verbatim");
      return { inline: `\\texttt{${escapeText(plainText(node.children))}}` };
    }
    case "pre": {
      const text = plainText(node.children);
      return {
        block: `\\begin{verbatim}\n${text}\n\\end{verbatim}`,
      };
    }
    case "ul": {
      const items = renderListItems(node.children, ctx, renderChildren);
      return { block: `\\begin{itemize}\n${items}\n\\end{itemize}` };
    }
    case "ol": {
      const items = renderListItems(node.children, ctx, renderChildren);
      return { block: `\\begin{enumerate}\n${items}\n\\end{enumerate}` };
    }
    case "li":
      return { block: `\\item ${(inner.block || inner.inline).trim()}` };
    case "a": {
      ctx.requiredPackages.add("hyperref");
      const href = String(node.props.href ?? "");
      return { inline: `\\href{${escapeUrl(href)}}{${inner.inline}}` };
    }
    case "img": {
      ctx.requiredPackages.add("graphicx");
      const src = String(node.props.src ?? "");
      const alt = String(node.props.alt ?? "");
      const block = alt
        ? `\\begin{figure}\n  \\centering\n  \\includegraphics{${src}}\n  \\caption{${escapeText(alt)}}\n\\end{figure}`
        : `\\includegraphics{${src}}`;
      return { block };
    }
    case "blockquote":
      return { block: `\\begin{quote}\n${(inner.block || inner.inline).trim()}\n\\end{quote}` };
    case "hr":
      return { block: `\\par\\noindent\\hrulefill\\par` };
    case "br":
      return { inline: "\\\\" };
    case "symbol-index": {
      const rows = [...ctx.symbols.values()].sort((a, b) =>
        a.symbol.localeCompare(b.symbol),
      );
      if (!rows.length) {
        return { block: "\\textit{(no symbols indexed)}" };
      }
      ctx.requiredPackages.add("longtable");
      const body = rows
        .map((r) => `${formatSymbol(r.symbol)} & ${escapeText(r.meaning ?? "")} \\\\`)
        .join("\n");
      return {
        block:
          `\\begin{longtable}{ll}\n` +
          `\\textbf{Symbol} & \\textbf{Meaning} \\\\\n` +
          `\\hline\n` +
          `${body}\n` +
          `\\end{longtable}`,
      };
    }
    default:
      return { inline: inner.inline, block: inner.block };
  }
}

function renderListItems(
  children: DocNode[],
  ctx: RenderContext,
  renderChildren: (children: DocNode[]) => { inline: string; block: string },
): string {
  const items: string[] = [];
  for (const child of children) {
    if (child.type === "element" && child.tag.toLowerCase() === "li") {
      const sub = renderChildren(child.children);
      const body = (sub.block || sub.inline).trim();
      items.push(`\\item ${body}`);
    } else if (child.type === "text" && !child.value.trim()) {
      // skip whitespace-only text
    }
  }
  return items.join("\n");
}

function formatSymbol(sym: string): string {
  if (sym.startsWith("\\")) {
    return `\\texttt{\\textbackslash{}${escapeText(sym.slice(1))}}`;
  }
  return `$${escapeText(sym)}$`;
}

function plainText(children: DocNode[]): string {
  return children
    .map((c) => {
      if (c.type === "text") return c.value;
      if (c.type === "element" || c.type === "fragment") return plainText(c.children);
      return "";
    })
    .join("");
}

export function renderMath(node: MathNode): LatexEmit {
  if (node.display) {
    const label = node.label ? `\\label{${node.label}}\n` : "";
    return { block: `\\begin{equation}\n${label}${node.latex}\n\\end{equation}` };
  }
  return { inline: `\\(${node.latex}\\)` };
}
