import { lstatSync, mkdirSync, realpathSync, writeFileSync } from "node:fs";
import { dirname } from "node:path";
import { type Confinement, PathRefused, resolveRequested } from "./confine.ts";

export type WriteParams = { file_path: string; content: string };

export type WriteAllowlist = {
  confinement: Confinement;
  paths: readonly string[];
};

function isSymlink(path: string): boolean {
  try {
    return lstatSync(path).isSymbolicLink();
  } catch {
    return false;
  }
}

export function write(params: WriteParams, allow: WriteAllowlist): string {
  const target = resolveRequested(params.file_path, allow.confinement);
  if (!allow.paths.includes(target)) {
    throw new PathRefused(
      params.file_path,
      "this step may write only its own output files",
    );
  }
  try {
    JSON.parse(params.content);
  } catch (error) {
    throw new Error(
      `content is not valid JSON (${(error as Error).message}); write the JSON document itself, not markdown`,
    );
  }
  mkdirSync(dirname(target), { recursive: true });
  if (realpathSync.native(dirname(target)) !== dirname(target)) {
    throw new PathRefused(params.file_path, "its directory is a symlink");
  }
  if (isSymlink(target)) {
    throw new PathRefused(params.file_path, "it is a symlink");
  }
  writeFileSync(target, params.content, "utf8");
  return target;
}
