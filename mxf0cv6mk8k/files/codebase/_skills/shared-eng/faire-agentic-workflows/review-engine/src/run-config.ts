import { readFileSync } from "node:fs";
import type { Alias } from "./confine.ts";
import type { EngineTrace, Lens } from "./findings.ts";

export type CardsTarget = { skillPath: string; skillFile: string };

export type RunConfig = {
  checkout: string;
  roots: string[];
  aliases: Alias[];
  artifactDir: string;
  lens: Lens;
  trace: EngineTrace;
  systemPrompt: string;
  writes?: string[];
  cards?: CardsTarget;
  output?: string;
  // Offer the sandboxed Bash tool.
  bash?: true;
};

export function loadRunConfig(path: string | undefined): RunConfig {
  if (path === undefined || path === "") {
    throw new Error("FAIRE_REVIEW_ENGINE_CONFIG is not set");
  }
  const config = JSON.parse(readFileSync(path, "utf8")) as RunConfig;
  for (const key of ["checkout", "artifactDir", "systemPrompt"] as const) {
    if (typeof config[key] !== "string" || config[key] === "") {
      throw new Error(`${path}: ${key} must be a non-empty string`);
    }
  }
  if (!Array.isArray(config.roots) || config.roots.length === 0) {
    throw new Error(`${path}: roots must list at least one directory`);
  }
  if (!Array.isArray(config.aliases)) {
    throw new Error(`${path}: aliases must be a list`);
  }
  return config;
}
