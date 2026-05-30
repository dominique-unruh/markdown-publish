import { readFile } from "node:fs/promises";
import { dirname, resolve } from "node:path";
import { pathToFileURL } from "node:url";
import { evaluate } from "@mdx-js/mdx";
import type { DocNode, FragmentNode } from "./core/doc.js";
import { isDocNode } from "./core/doc.js";
import { Fragment, jsx, jsxs, jsxDEV } from "./core/jsx-runtime.js";
import { If } from "./core/components.js";
import remarkMath from "remark-math";
import remarkDirective from "remark-directive";
import { rehypeInjectPositions } from "./core/rehype-positions.js";
import { remarkWrapExpressions } from "./core/wrap-expressions.js";
import { remarkConditionals } from "./core/remark-conditionals.js";
import { wrapMathNodes, collectMath } from "./core/math-transform.js";
import { createContext, withContext } from "./core/context.js";
import type { RenderContext, RenderTarget } from "./core/context.js";
import { renderHtml as renderHtmlFromDoc } from "./render/html/index.js";
import { renderLatex as renderLatexFromDoc } from "./render/latex/index.js";
import { resolveIncludes } from "./core/include.js";
import { defaultConfig } from "./config/schema.js";
import type { MdpubConfig } from "./config/schema.js";

export type BuildOptions = {
  entry: string;
  target: RenderTarget;
  flags?: Iterable<string>;
  config?: MdpubConfig;
  baseDir?: string;
};

export type BuildResult = {
  output: string;
  doc: DocNode;
  context: RenderContext;
};

export type ComponentMap = Record<string, (props: Record<string, unknown>) => unknown>;

const runtime = {
  Fragment,
  jsx,
  jsxs,
  jsxDEV,
} as const;

const DEFAULT_COMPONENTS: ComponentMap = {
  If: If as unknown as (props: Record<string, unknown>) => unknown,
};

export async function compileMdx(
  entryPath: string,
  components?: ComponentMap,
): Promise<DocNode> {
  const absPath = resolve(entryPath);
  const source = await readFile(absPath, "utf8");
  return compileMdxSource(source, absPath, components);
}

export async function compileMdxSource(
  source: string,
  filePath: string,
  components?: ComponentMap,
): Promise<DocNode> {
  const mergedComponents = { ...DEFAULT_COMPONENTS, ...components };
  const evaluateOpts = {
    ...runtime,
    development: true,
    baseUrl: pathToFileURL(filePath).href,
    remarkPlugins: [remarkMath, remarkDirective, remarkConditionals, remarkWrapExpressions],
    rehypePlugins: [rehypeInjectPositions],
  } as Parameters<typeof evaluate>[1];
  const mod = await evaluate({ value: source, path: filePath }, evaluateOpts);
  const MDXContent = mod.default as (props: { components?: ComponentMap }) => unknown;
  const result = MDXContent({ components: mergedComponents });
  return normalise(result, filePath);
}

function normalise(value: unknown, file: string): DocNode {
  if (value === null || value === undefined) {
    return { type: "fragment", children: [] };
  }
  if (Array.isArray(value)) {
    const flat = value.flatMap((v) => {
      const node = normalise(v, file);
      return node.type === "fragment" ? node.children : [node];
    });
    return { type: "fragment", children: flat } satisfies FragmentNode;
  }
  if (typeof value === "string") return { type: "text", value };
  if (typeof value === "number") return { type: "text", value: String(value) };
  if (isDocNode(value)) return value;
  throw new Error(`Unexpected MDX output node: ${typeof value}`);
}

export async function build(opts: BuildOptions): Promise<BuildResult> {
  const config = opts.config ?? defaultConfig;
  const baseDir = opts.baseDir ?? dirname(resolve(opts.entry));
  const ctx = createContext({
    target: opts.target,
    flags: opts.flags ?? [],
    baseDir,
  });
  const doc = await withContextAsync(ctx, () => compileMdx(opts.entry));
  const resolved = await resolveIncludes(doc, ctx);
  const processed = wrapMathNodes(resolved);
  collectMath(processed, ctx);
  const output =
    opts.target === "html"
      ? renderHtmlFromDoc(processed, ctx, config)
      : await renderLatexFromDoc(processed, ctx, config);
  return { output, doc: processed, context: ctx };
}

async function withContextAsync<T>(ctx: RenderContext, fn: () => Promise<T>): Promise<T> {
  return withContext(ctx, fn) as Promise<T>;
}

export async function renderHtml(opts: Omit<BuildOptions, "target">): Promise<BuildResult> {
  return build({ ...opts, target: "html" });
}

export async function renderLatex(opts: Omit<BuildOptions, "target">): Promise<BuildResult> {
  return build({ ...opts, target: "latex" });
}
