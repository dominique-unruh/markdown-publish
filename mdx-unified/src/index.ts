export type {
  DocNode,
  TextNode,
  ElementNode,
  MathNode,
  IncludeNode,
  RawNode,
  FragmentNode,
  SourcePos,
  SymbolEntry,
} from "./core/doc.js";

export { Section, When, Unless, If, Raw, Include, SymbolIndex } from "./core/components.js";
export { formula } from "./core/formula.js";
export { mathMacro, defineMacro } from "./core/macros/registry.js";
export type { MathMacro, MathMacroSpec } from "./core/macros/registry.js";

export { compileMdx, renderHtml, renderLatex } from "./pipeline.js";
export type { BuildOptions, BuildResult } from "./pipeline.js";
export type { MdpubConfig } from "./config/schema.js";
