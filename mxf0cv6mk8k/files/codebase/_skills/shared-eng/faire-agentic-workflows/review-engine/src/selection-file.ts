import { mkdirSync, realpathSync, writeFileSync } from "node:fs";
import { dirname } from "node:path";
import { type Confinement, resolveRequested } from "./confine.ts";
import type { EngineTrace } from "./findings.ts";

export class InvalidSelection extends Error {
  constructor(reason: string) {
    super(`Invalid skill selection: ${reason}`);
    this.name = "InvalidSelection";
  }
}

export function parseSelection(content: string): {
  skills: Record<string, unknown>[];
} {
  let parsed: unknown;
  try {
    parsed = JSON.parse(content);
  } catch {
    throw new InvalidSelection("content is not JSON");
  }
  const skills = (parsed as { skills?: unknown } | null)?.skills;
  if (!Array.isArray(skills))
    throw new InvalidSelection('expected {"skills": [...]}');
  for (const skill of skills) {
    const entry = skill as Record<string, unknown> | null;
    if (
      typeof entry?.id !== "string" ||
      entry.id === "" ||
      typeof entry.path !== "string" ||
      !Array.isArray(entry.triggered_by)
    )
      throw new InvalidSelection("every skill needs id, path and triggered_by");
  }
  return { skills: skills as Record<string, unknown>[] };
}

export function writeSelectionFile(
  request: { file_path: string; content: string },
  config: { confinement: Confinement; output: string; trace: EngineTrace },
): string {
  if (resolveRequested(request.file_path, config.confinement) !== config.output)
    throw new InvalidSelection(
      `Write is limited to ${config.output}, got ${request.file_path}`,
    );
  const selection = parseSelection(request.content);
  const dir = dirname(config.output);
  mkdirSync(dir, { recursive: true });
  if (realpathSync.native(dir) !== dir)
    throw new Error(`${dir} is not a real directory path; refusing to write`);
  writeFileSync(
    config.output,
    `${JSON.stringify({ ...selection, engine_trace: config.trace }, null, 2)}\n`,
    { encoding: "utf8", flag: "wx" },
  );
  return config.output;
}
