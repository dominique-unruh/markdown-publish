export type LatexConfig = {
  documentClass: string;
  classOptions: string[];
  packages: Array<string | [string, ...string[]]>;
  preamble: string;
  indent: string;
  lineWidth: number;
};

export type HtmlConfig = {
  mathjax: { input: "tex"; output: "chtml" | "svg" };
  css: string[];
  title: string;
  lang: string;
};

export type PreviewConfig = {
  port: number;
  editor: "emacs" | "vscode";
};

export type MdpubConfig = {
  latex: LatexConfig;
  html: HtmlConfig;
  preview: PreviewConfig;
  flags: string[];
};

export const defaultConfig: MdpubConfig = {
  latex: {
    documentClass: "scrartcl",
    classOptions: ["a4paper", "11pt"],
    packages: [["amsmath"], ["amssymb"], ["hyperref", "hidelinks"], ["graphicx"]],
    preamble: "",
    indent: "  ",
    lineWidth: 100,
  },
  html: {
    mathjax: { input: "tex", output: "chtml" },
    css: [],
    title: "Document",
    lang: "en",
  },
  preview: {
    port: 5173,
    editor: "emacs",
  },
  flags: [],
};

export function mergeConfig(base: MdpubConfig, override: Partial<MdpubConfig>): MdpubConfig {
  return {
    latex: { ...base.latex, ...override.latex },
    html: { ...base.html, ...override.html, mathjax: { ...base.html.mathjax, ...override.html?.mathjax } },
    preview: { ...base.preview, ...override.preview },
    flags: override.flags ?? base.flags,
  };
}
