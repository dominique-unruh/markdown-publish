import type { MdpubConfig } from "@mdpub/core";

const config: Partial<MdpubConfig> = {
  latex: {
    documentClass: "scrartcl",
    classOptions: ["a4paper", "11pt"],
    packages: [["amsmath"], ["amssymb"], ["hyperref", "hidelinks"], ["graphicx"]],
    preamble: String.raw`\setlength{\parskip}{0.5em}`,
    indent: "  ",
    lineWidth: 100,
  },
  html: {
    mathjax: { input: "tex", output: "chtml" },
    css: [],
    title: "Sample Paper",
    lang: "en",
  },
  preview: {
    port: 5173,
    editor: "emacs",
  },
};

export default config;
