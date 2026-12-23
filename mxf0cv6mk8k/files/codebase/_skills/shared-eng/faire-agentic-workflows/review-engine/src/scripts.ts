import { execFile } from "node:child_process";
import { join } from "node:path";

export const WORKFLOWS_DIR = new URL("../../", import.meta.url).pathname;
export const SCRIPTS_DIR = join(WORKFLOWS_DIR, "pr-ops/reviews/scripts");
export const RENDER_PROMPT = new URL(
  "../scripts/render_prompt.py",
  import.meta.url,
).pathname;
export const DECLARED_OUTPUTS = new URL(
  "../scripts/declared_outputs.py",
  import.meta.url,
).pathname;

export const DEFAULT_PYTHON = [
  "uv",
  "run",
  "--frozen",
  "--project",
  WORKFLOWS_DIR,
  "python",
];

export class ScriptFailed extends Error {
  constructor(script: string, code: number | string | null, stderr: string) {
    super(`${script} failed (exit ${code}):\n${stderr.slice(-4000)}`);
    this.name = "ScriptFailed";
  }
}

export type Python = readonly string[];

export type Env = Record<string, string | undefined>;

export function runPython(
  python: Python,
  script: string,
  args: string[],
  cwd: string,
  signal?: AbortSignal,
  env?: Env,
): Promise<string> {
  const [command, ...prefix] = python;
  return new Promise((resolvePromise, reject) => {
    execFile(
      command,
      [...prefix, script, ...args],
      { cwd, encoding: "utf8", maxBuffer: 64 * 1024 * 1024, signal, env },
      (error, stdout, stderr) => {
        if (error) reject(new ScriptFailed(script, error.code ?? null, stderr));
        else resolvePromise(stdout);
      },
    );
  });
}

function jsonSummary(script: string, stdout: string): Record<string, unknown> {
  const text = stdout.trim();
  if (text === "") return {};
  const start = text.startsWith("{") ? 0 : text.lastIndexOf("\n{") + 1;
  try {
    return JSON.parse(text.slice(start)) as Record<string, unknown>;
  } catch {
    // Stdout can hold PR content, so it goes to this job's log only, never
    // into the error that run.json and the operation telemetry record.
    console.error(`${script} stdout (last 4000 chars):\n${text.slice(-4000)}`);
    throw new ScriptFailed(
      script,
      0,
      `stdout is not a JSON summary (${Buffer.byteLength(stdout)} bytes)`,
    );
  }
}

export async function runScript(
  python: Python,
  name: string,
  args: Record<string, string>,
  cwd: string,
  signal?: AbortSignal,
  env?: Env,
): Promise<Record<string, unknown>> {
  const script = join(SCRIPTS_DIR, `${name}.py`);
  const argv = Object.entries(args).flatMap(([k, v]) => [`--${k}`, v]);
  return jsonSummary(
    name,
    await runPython(python, script, argv, cwd, signal, env),
  );
}
