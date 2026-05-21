const TEXT_ESCAPES: Record<string, string> = {
  "\\": "\\textbackslash{}",
  "&": "\\&",
  "%": "\\%",
  "$": "\\$",
  "#": "\\#",
  "_": "\\_",
  "{": "\\{",
  "}": "\\}",
  "~": "\\textasciitilde{}",
  "^": "\\textasciicircum{}",
};

export function escapeText(s: string): string {
  let out = "";
  for (const ch of s) {
    out += TEXT_ESCAPES[ch] ?? ch;
  }
  return out;
}

export function escapeUrl(s: string): string {
  return s.replace(/[%#\\]/g, (m) => `\\${m}`);
}
