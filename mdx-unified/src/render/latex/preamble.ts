import type { MdpubConfig } from "../../config/schema.js";
import type { RenderContext } from "../../core/context.js";
import { preambleNewcommands } from "../../core/macros/registry.js";

export function buildPreamble(ctx: RenderContext, config: MdpubConfig): string {
  const lines: string[] = [];
  const { documentClass, classOptions, packages, preamble } = config.latex;
  const opts = classOptions.length ? `[${classOptions.join(",")}]` : "";
  lines.push(`\\documentclass${opts}{${documentClass}}`);

  const allPackages: Array<string | [string, ...string[]]> = [...packages];
  for (const pkg of ctx.requiredPackages) {
    if (!packageListed(allPackages, pkg)) allPackages.push(pkg);
  }
  for (const pkg of allPackages) {
    if (typeof pkg === "string") {
      lines.push(`\\usepackage{${pkg}}`);
    } else {
      const [name, ...opts] = pkg;
      if (opts.length === 0) lines.push(`\\usepackage{${name}}`);
      else lines.push(`\\usepackage[${opts.join(",")}]{${name}}`);
    }
  }

  const macros = preambleNewcommands(ctx.macros.values());
  if (macros.length) {
    lines.push("");
    lines.push("% --- math macros ---");
    lines.push(...macros);
  }

  if (preamble.trim()) {
    lines.push("");
    lines.push("% --- user preamble ---");
    lines.push(preamble.trim());
  }

  return lines.join("\n");
}

function packageListed(
  list: Array<string | [string, ...string[]]>,
  name: string,
): boolean {
  return list.some((p) => (typeof p === "string" ? p === name : p[0] === name));
}
