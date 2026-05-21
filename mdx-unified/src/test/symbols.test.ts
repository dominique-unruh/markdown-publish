import { strict as assert } from "node:assert";
import { test } from "node:test";
import { extractSymbols } from "../core/formula.js";

test("extracts isolated single letters", () => {
  const syms = extractSymbols("T");
  assert.deepEqual(syms, ["T"]);
});

test("ignores greek letters", () => {
  const syms = extractSymbols("\\alpha + \\beta");
  assert.deepEqual(syms, []);
});

test("extracts unknown macros as \\name", () => {
  const syms = extractSymbols("\\norm{v}");
  assert.deepEqual(syms.sort(), ["\\norm", "v"]);
});

test("ignores letters inside subscripts and macro bodies", () => {
  const syms = extractSymbols("x_{ij} + \\frac{1}{n}").sort();
  assert.deepEqual(syms, ["n", "x"]);
});

test("ignores multi-letter identifiers", () => {
  const syms = extractSymbols("sin x");
  assert.deepEqual(syms, ["x"]);
});
