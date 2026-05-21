export function softWrap(text: string, width: number): string {
  if (width <= 0) return text;
  const paragraphs = text.split(/\n{2,}/);
  return paragraphs
    .map((para) => wrapParagraph(para, width))
    .join("\n\n");
}

function wrapParagraph(para: string, width: number): string {
  if (/^\s*\\begin\{[^}]+\}/.test(para)) return para;
  if (/^\s*\\(documentclass|usepackage|newcommand|section|subsection|subsubsection|paragraph|subparagraph|item|hline|hrulefill|par|noindent|caption|label)\b/.test(para))
    return para;
  const atoms = atomise(para);
  const out: string[] = [];
  let line = "";
  for (const atom of atoms) {
    if (!line) {
      line = atom;
      continue;
    }
    if (line.length + 1 + atom.length <= width) {
      line += " " + atom;
    } else {
      out.push(line);
      line = atom;
    }
  }
  if (line) out.push(line);
  return out.join("\n");
}

function atomise(s: string): string[] {
  const atoms: string[] = [];
  let i = 0;
  while (i < s.length) {
    while (i < s.length && /\s/.test(s[i]!)) i++;
    if (i >= s.length) break;
    const start = i;
    if (s[i] === "$") {
      i++;
      while (i < s.length && s[i] !== "$") i++;
      if (i < s.length) i++;
      while (i < s.length && !/\s/.test(s[i]!)) i++;
    } else if (s[i] === "\\" && s[i + 1] === "(") {
      i += 2;
      while (i < s.length - 1 && !(s[i] === "\\" && s[i + 1] === ")")) i++;
      i = Math.min(s.length, i + 2);
      while (i < s.length && !/\s/.test(s[i]!)) i++;
    } else if (s[i] === "\\" && s[i + 1] === "[") {
      i += 2;
      while (i < s.length - 1 && !(s[i] === "\\" && s[i + 1] === "]")) i++;
      i = Math.min(s.length, i + 2);
    } else if (s[i] === "\\") {
      i++;
      while (i < s.length && /[A-Za-z]/.test(s[i]!)) i++;
      while (i < s.length && s[i] === "{") {
        i = consumeBraces(s, i);
      }
      while (i < s.length && !/\s/.test(s[i]!)) i++;
    } else {
      while (
        i < s.length &&
        !/\s/.test(s[i]!) &&
        s[i] !== "$" &&
        !(s[i] === "\\" && (s[i + 1] === "(" || s[i + 1] === "["))
      )
        i++;
    }
    atoms.push(s.slice(start, i));
  }
  return atoms;
}

function consumeBraces(s: string, start: number): number {
  let depth = 0;
  let i = start;
  while (i < s.length) {
    if (s[i] === "{") depth++;
    else if (s[i] === "}") {
      depth--;
      if (depth === 0) return i + 1;
    } else if (s[i] === "\\") {
      i++;
    }
    i++;
  }
  return i;
}
