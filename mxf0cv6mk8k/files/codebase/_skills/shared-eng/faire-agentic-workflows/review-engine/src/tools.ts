import { spawn } from "node:child_process";
import { readFileSync, realpathSync, statSync } from "node:fs";
import { basename, join, matchesGlob } from "node:path";
import { createInterface } from "node:readline";
import { type Confinement, confine, displayPath } from "./confine.ts";

export type ReadParams = { file_path: string; offset?: number; limit?: number };
export type SearchParams = { pattern: string; path?: string };

export const READ_DEFAULT_LIMIT = 2000;
export const READ_MAX_LINE_CHARS = 2000;
export const SEARCH_MAX_LINES = 250;

export class RipgrepMissing extends Error {
  constructor() {
    super("ripgrep (rg) is not on PATH; Grep and Glob need it installed");
    this.name = "RipgrepMissing";
  }
}

function positiveInt(
  name: string,
  value: number | undefined,
  fallback: number,
): number {
  if (value === undefined) return fallback;
  if (!Number.isInteger(value) || value < 1) {
    throw new Error(`${name} must be a positive integer, got ${value}`);
  }
  return value;
}

export function read(params: ReadParams, c: Confinement): string {
  const real = confine(params.file_path, c);
  if (statSync(real).isDirectory()) {
    throw new Error(
      `${params.file_path} is a directory; use Glob to list files`,
    );
  }
  const offset = positiveInt("offset", params.offset, 1);
  const limit = positiveInt("limit", params.limit, READ_DEFAULT_LIMIT);
  const lines = readFileSync(real, "utf8").split("\n");
  if (lines.at(-1) === "") lines.pop();
  if (lines.length === 0) return "(empty file)";
  if (offset > lines.length) {
    return `(offset ${offset} is past the end of the file, which has ${lines.length} lines)`;
  }
  return lines
    .slice(offset - 1, offset - 1 + limit)
    .map((line, i) => {
      const text =
        line.length > READ_MAX_LINE_CHARS
          ? `${line.slice(0, READ_MAX_LINE_CHARS)}…`
          : line;
      return `${String(offset + i).padStart(6)}\t${text}`;
    })
    .join("\n");
}

const RG_COMMON = [
  "--no-config",
  "--no-ignore-dot",
  "--hidden",
  "--color=never",
];

type RgLines = { lines: string[]; more: boolean };

function runRg(
  args: string[],
  cwd: string,
  keep: (line: string) => boolean = () => true,
): Promise<RgLines> {
  return new Promise((resolvePromise, reject) => {
    const child = spawn("rg", args, {
      cwd,
      env: { PATH: process.env.PATH ?? "" },
      stdio: ["ignore", "pipe", "pipe"],
    });
    const lines: string[] = [];
    let more = false;
    let stderr = "";
    child.stderr.setEncoding("utf8").on("data", (d: string) => (stderr += d));
    createInterface({ input: child.stdout }).on("line", (line) => {
      if (more || !keep(line)) return;
      if (lines.length < SEARCH_MAX_LINES) return void lines.push(line);
      more = true;
      child.kill();
    });
    child.on("error", (error: NodeJS.ErrnoException) =>
      reject(error.code === "ENOENT" ? new RipgrepMissing() : error),
    );
    child.on("close", (code) => {
      if (more || code === 0 || code === 1)
        return resolvePromise({ lines, more });
      reject(new Error(`rg failed (exit ${code}): ${stderr.trim()}`));
    });
  });
}

function searchDir(path: string | undefined, c: Confinement): string {
  return confine(path ?? c.cwd, c);
}

function stripDotSlash(line: string): string {
  return line.startsWith("./") ? line.slice(2) : line;
}

function capped({ lines, more }: RgLines): string {
  const shown = lines.join("\n");
  return more
    ? `${shown}\n(more lines not shown; narrow the pattern or path)`
    : shown;
}

// matchesGlob never lets * match a leading dot; rg's --glob did, so dotted
// components are swapped for a private-use character on both sides.
function undot(path: string): string {
  return path
    .split("/")
    .map((c) =>
      c.startsWith(".") && c !== "." && c !== ".." ? `\uE000${c.slice(1)}` : c,
    )
    .join("/");
}

// matchesGlob with wcmatch's DOTGLOB behaviour: * and ** also match dotted names.
export function matchesDotGlob(file: string, glob: string): boolean {
  return matchesGlob(undot(file), undot(glob));
}

function matchesPattern(file: string, pattern: string): boolean {
  const glob = undot(pattern);
  return (
    matchesGlob(undot(file), glob) ||
    (!pattern.includes("/") && matchesGlob(undot(basename(file)), glob))
  );
}

export async function grep(
  params: SearchParams,
  c: Confinement,
): Promise<string> {
  const target = displayPath(searchDir(params.path, c), c);
  const out = await runRg(
    [
      ...RG_COMMON,
      "--line-number",
      "--with-filename",
      "--no-heading",
      "--max-columns=500",
      "--max-columns-preview",
      "--glob=!.git",
      "--regexp",
      params.pattern,
      "--",
      target,
    ],
    realpathSync.native(c.cwd),
  );
  if (out.lines.length === 0) return "No matches found";
  return capped({ ...out, lines: out.lines.map(stripDotSlash) });
}

export async function glob(
  params: SearchParams,
  c: Confinement,
): Promise<string> {
  const dir = searchDir(params.path, c);
  if (!statSync(dir).isDirectory()) {
    throw new Error(`${params.path} is not a directory`);
  }
  const out = await runRg(
    [...RG_COMMON, "--files", "--sort=path", "--glob=!.git", "--", "."],
    dir,
    (line) => matchesPattern(stripDotSlash(line), params.pattern),
  );
  if (out.lines.length === 0) return "No files found";
  const shown = displayPath(dir, c);
  const files = out.lines
    .map(stripDotSlash)
    .map((f) => (shown === "." ? f : join(shown, f)))
    .sort();
  return capped({ ...out, lines: files });
}
