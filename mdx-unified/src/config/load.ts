import { pathToFileURL } from "node:url";
import { existsSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { defaultConfig, mergeConfig } from "./schema.js";
import type { MdpubConfig } from "./schema.js";

const CONFIG_NAMES = ["mdpub.config.ts", "mdpub.config.js", "mdpub.config.mjs"];

export async function loadConfig(startDir: string): Promise<{ config: MdpubConfig; file?: string }> {
  let dir = resolve(startDir);
  for (let i = 0; i < 16; i++) {
    for (const name of CONFIG_NAMES) {
      const candidate = resolve(dir, name);
      if (existsSync(candidate)) {
        const mod = await import(pathToFileURL(candidate).href);
        const userConfig: Partial<MdpubConfig> = mod.default ?? mod;
        return { config: mergeConfig(defaultConfig, userConfig), file: candidate };
      }
    }
    const parent = dirname(dir);
    if (parent === dir) break;
    dir = parent;
  }
  return { config: defaultConfig };
}
