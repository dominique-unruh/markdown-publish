import { mathMacro } from "@mdpub/core";

export const norm = mathMacro({
  name: "norm",
  arity: 1,
  latex: String.raw`\lVert#1\rVert`,
});

export const Real = mathMacro({
  name: "R",
  arity: 0,
  latex: String.raw`\mathbb{R}`,
});

export const expect = mathMacro({
  name: "E",
  arity: 1,
  latex: String.raw`\mathbb{E}\!\left[#1\right]`,
});
