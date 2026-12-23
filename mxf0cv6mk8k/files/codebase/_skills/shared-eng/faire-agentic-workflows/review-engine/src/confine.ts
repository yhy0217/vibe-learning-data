import { realpathSync } from "node:fs";
import { isAbsolute, join, relative, resolve, sep } from "node:path";

export type Alias = { from: string; to: string };

export type Confinement = {
  cwd: string;
  roots: readonly string[];
  aliases?: readonly Alias[];
};

export class PathRefused extends Error {
  constructor(requested: string, reason: string) {
    super(`Path refused: ${requested} (${reason})`);
    this.name = "PathRefused";
  }
}

function realOrRefuse(requested: string, absolute: string): string {
  try {
    return realpathSync.native(absolute);
  } catch {
    throw new PathRefused(requested, "does not exist");
  }
}

export function isWithin(path: string, root: string): boolean {
  const rel = relative(root, path);
  return rel !== ".." && !rel.startsWith(`..${sep}`) && !isAbsolute(rel);
}

export function resolveRequested(requested: string, c: Confinement): string {
  const absolute = resolve(c.cwd, requested);
  const alias = c.aliases?.find((a) => isWithin(absolute, a.from));
  return alias === undefined
    ? absolute
    : join(alias.to, relative(alias.from, absolute));
}

export function confine(requested: string, c: Confinement): string {
  if (requested.includes("\0")) {
    throw new PathRefused(requested, "contains a NUL byte");
  }
  const real = realOrRefuse(requested, resolveRequested(requested, c));
  const root = c.roots
    .map((r) => realpathSync.native(r))
    .find((r) => isWithin(real, r));
  if (root === undefined) {
    throw new PathRefused(requested, "outside the allowed roots");
  }
  if (relative(root, real).split(sep).includes(".git")) {
    throw new PathRefused(requested, "inside a .git directory");
  }
  return real;
}

export function displayPath(real: string, c: Confinement): string {
  const cwd = realpathSync.native(c.cwd);
  return isWithin(real, cwd) ? relative(cwd, real) || "." : real;
}
