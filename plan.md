# Requirements from an earlier conversation with Perplexity

I want the following: A library in which I can "program" a text (like in LaTeX). However, it should be output format agnostic (so I can output to LaTeX, or HTML, etc.) and it should be based on a modern language (Scala, TypeScript, Java, etc. etc...) It should be extensible, i.e., it should be possible for me to write, e.g., a function "table_with_layout" that would produce different LaTeX/HTML/etc. text.

To illustrate: Say I want a function `formula(string)` that takes a formula in some custom input format, parses it, and emits when latex-rendering the formula as latex code, and when HTML rendering as math-ml or svg. Can I do that in these libraries. Please find alternative libraries if needed that support such a workflow.

An added note: such a  `formula` function might then also need to manage the list of packages included in LaTeX. And I might need to have the possibility with write a symbol index including all used variable in all formulas, etc.

Say I additionally want that when writing documents, I can have a fast live preview (either in the browser via HTML, or in PDF). The point is that it should not go through a lengthy recompilation cycle each time I change a letter, but should be fast (and automatic).

Say I use Laika. How about the following additional features?

- Possibility for conditionals. (I often write a fullversion/shortversion inside one document, using flags to switch around.) This should be possible.
- Multi-file structure (like \input or \include in LaTeX), should combine with the conditionals approach
- Defining macros (e.g, define a text block `myparagraph` and insert it where needed based on conditionals)
- Jump to source: From the previewer, on a given position, jump back into the source code to the right position. (Like is possible with PDF previewers and LaTeX synctex.)

# Task

Write a software doing this.

Set up an example file that demonstrates:
- Converting to LaTeX source
- Converting to PDF
- Converting to HTML
- Live editing with preview
- Conditionals
- Include of subfiles
- A function `formula` (syntax and name up to you). It should take a formula in LaTeX syntax and embed it in the result LaTeX/HTML (using MathJax)
- The possibility to define additional math macros (for the formulas) that get included both in LaTeX and in HTML in the MathJax-setup.
