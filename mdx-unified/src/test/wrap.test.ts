import { strict as assert } from "node:assert";
import { test } from "node:test";
import { softWrap } from "../render/latex/wrap.js";

test("does not break inside \\(...\\)", () => {
  const out = softWrap(
    "We define an operator \\(T\\) acting on vectors \\(\\norm{v}\\) in \\(\\R\\).",
    100,
  );
  assert.ok(!/\\\s+\(/.test(out), "no spaces between \\\\ and (");
});

test("leaves environment blocks alone", () => {
  const out = softWrap(
    "\\begin{equation}\n  a + b = c\n\\end{equation}",
    20,
  );
  assert.equal(out, "\\begin{equation}\n  a + b = c\n\\end{equation}");
});

test("preserves paragraph separators", () => {
  const out = softWrap("first paragraph\n\nsecond paragraph", 80);
  assert.match(out, /first paragraph\n\nsecond paragraph/);
});
