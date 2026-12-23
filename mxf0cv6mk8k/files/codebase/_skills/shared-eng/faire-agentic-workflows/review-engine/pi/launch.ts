import { spawn } from "node:child_process";
import {
  existsSync,
  lstatSync,
  mkdirSync,
  readFileSync,
  realpathSync,
  rmSync,
  writeFileSync,
} from "node:fs";
import { isAbsolute, join, relative, resolve, sep } from "node:path";
import { fileURLToPath } from "node:url";
import { isWithin } from "../src/confine.ts";
import {
  type FindingsFile,
  type Lens,
  findingsPath,
  promptHash,
} from "../src/findings.ts";
import {
  type StepUsage,
  usageFromEvents,
  usageFromStdout,
} from "../src/cost.ts";
import { type Thinking, assertProviderEnv } from "../src/models.ts";
import { parseSelection } from "../src/selection-file.ts";
import type { CardsTarget, RunConfig } from "../src/run-config.ts";

const EXTENSION = fileURLToPath(new URL("./faire-review.ts", import.meta.url));

export const TOOL_NAMES = ["Read", "Grep", "Glob", "Write", "submit_findings"];
export const WRITER_TOOL_NAMES = ["Read", "Grep", "Glob", "Write"];
export const PICKER_TOOL_NAMES = ["Read", "Write"];
export const BASH_TOOL_NAME = "Bash";

const DEFAULT_TIMEOUT_MS = 20 * 60 * 1000;

export const AGENT_SETTINGS = {
  defaultProjectTrust: "never",
  cacheWarming: "off",
  compaction: { enabled: false },
  // pi's default (3 retries, 2s base) gives up after 14s, inside the one-minute
  // window of Anthropic's org rate limit. This waits about 3 minutes in total.
  retry: {
    enabled: true,
    maxRetries: 6,
    baseDelayMs: 5000,
    maxAgentDelayMs: 60_000,
  },
};

export type ReviewerLaunch = {
  piBin: string;
  checkout: string;
  skillsRoot: string;
  artifactDir: string;
  artifactAlias: string;
  jobDir: string;
  runId: string;
  model: string;
  lens: Lens;
  systemPrompt: string;
  prompt: string;
  providerEnv: Record<string, string>;
  extraExtensions?: string[];
  timeoutMs?: number;
  thinking?: Thinking;
  signal?: AbortSignal;
  selectionPath?: string;
  writes?: string[];
  cards?: CardsTarget;
  // Offer the sandboxed Bash tool. Only a lens gets it; picker and writer
  // steps ignore it.
  bash?: true;
  // Called once, when the first model reply ends.
  onFirstReply?: () => void;
};

export type StepRun = {
  events: Record<string, unknown>[];
  stderr: string;
  usage: StepUsage;
};

export type PickerRun = StepRun & {
  selectionPath: string;
  selection: { skills: Record<string, unknown>[] };
};

export type ReviewerRun = StepRun & {
  findingsPath: string;
  findings: FindingsFile;
};

export class ReviewerFailed extends Error {
  usage?: StepUsage;
  // Stopped by its own timeout, not by the review or the model.
  timedOut: boolean;

  constructor(
    reason: string,
    stderr: string,
    usage?: StepUsage,
    timedOut = false,
  ) {
    super(`pi reviewer failed: ${reason}\n${stderr.slice(-4000)}`);
    this.name = "ReviewerFailed";
    this.usage = usage;
    this.timedOut = timedOut;
  }
}

function offersBash(launch: ReviewerLaunch): boolean {
  return (
    launch.bash === true &&
    launch.selectionPath === undefined &&
    launch.writes === undefined
  );
}

function toolNames(launch: ReviewerLaunch): string[] {
  if (launch.selectionPath !== undefined) return PICKER_TOOL_NAMES;
  if (launch.writes !== undefined) return WRITER_TOOL_NAMES;
  return offersBash(launch) ? [...TOOL_NAMES, BASH_TOOL_NAME] : TOOL_NAMES;
}

export function piArgs(
  launch: ReviewerLaunch,
  sessionDir: string,
  agentDir: string,
): string[] {
  return [
    "--mode",
    "json",
    "--no-extensions",
    "-e",
    EXTENSION,
    ...(launch.extraExtensions ?? []).flatMap((e) => ["-e", e]),
    "--no-builtin-tools",
    "--tools",
    toolNames(launch).join(","),
    "--no-context-files",
    "--no-skills",
    "--no-prompt-templates",
    "--no-themes",
    "--no-mcp",
    "--no-approve",
    "--offline",
    "--agent-dir",
    agentDir,
    "--session-dir",
    sessionDir,
    "--model",
    launch.model,
    ...(launch.thinking === undefined ? [] : ["--thinking", launch.thinking]),
    "--",
    launch.prompt,
  ];
}

export class UnsafeLayout extends Error {
  constructor(reason: string) {
    super(`refusing to launch the reviewer: ${reason}`);
    this.name = "UnsafeLayout";
  }
}

function refuseRepoSymlinks(path: string, checkout: string, what: string) {
  if (!isWithin(path, checkout)) return;
  let current = checkout;
  for (const part of relative(checkout, path).split(sep).filter(Boolean)) {
    current = join(current, part);
    if (lstatSync(current, { throwIfNoEntry: false })?.isSymbolicLink())
      throw new UnsafeLayout(`${what} goes through the symlink ${current}`);
  }
}

type Layout = {
  checkout: string;
  roots: string[];
  artifactDir: string;
  jobDir: string;
};

function resolveLayout(launch: ReviewerLaunch): Layout {
  const checkout = realpathSync.native(launch.checkout);
  const artifactDir = resolve(launch.artifactDir);
  const jobDir = resolve(launch.jobDir);
  for (const [what, dir] of [
    ["the artifact folder", artifactDir],
    ["the job folder", jobDir],
  ] as const) {
    if (isWithin(dir, checkout) || isWithin(dir, resolve(launch.checkout)))
      throw new UnsafeLayout(`${what} ${dir} is inside the checkout`);
  }
  for (const repo of [checkout, resolve(launch.checkout)])
    refuseRepoSymlinks(resolve(launch.skillsRoot), repo, "the skills root");
  mkdirSync(join(artifactDir, "findings"), { recursive: true });
  mkdirSync(jobDir, { recursive: true });

  const layout = {
    checkout,
    roots: [checkout, launch.skillsRoot, artifactDir].map((r) =>
      realpathSync.native(r),
    ),
    artifactDir: realpathSync.native(artifactDir),
    jobDir: realpathSync.native(jobDir),
  };
  if (isWithin(layout.artifactDir, checkout))
    throw new UnsafeLayout(`the artifact folder resolves into the checkout`);
  const findings = join(layout.artifactDir, "findings");
  if (realpathSync.native(findings) !== findings)
    throw new UnsafeLayout(`${findings} is a symlink`);
  for (const root of layout.roots) {
    if (isWithin(layout.jobDir, root))
      throw new UnsafeLayout(
        `the job folder is inside the allowed root ${root}`,
      );
  }
  return layout;
}

function selectionPathIn(layout: Layout, requested: string): string {
  const path = join(layout.artifactDir, requested);
  if (isAbsolute(requested) || !isWithin(path, layout.artifactDir))
    throw new UnsafeLayout(
      `the selection path ${requested} must be relative to the artifact folder`,
    );
  return path;
}

function writesIn(
  layout: Layout,
  artifactDir: string,
  writes: string[],
): string[] {
  return writes.map((path) => {
    const rel = relative(resolve(artifactDir), resolve(path));
    const real = join(layout.artifactDir, rel);
    if (!isAbsolute(path) || rel === "" || !isWithin(real, layout.artifactDir))
      throw new UnsafeLayout(
        `the step's output ${path} must be a file in the artifact folder`,
      );
    return real;
  });
}

function prepareJobDir(
  launch: ReviewerLaunch,
  layout: Layout,
): {
  configPath: string;
  sessionDir: string;
  agentDir: string;
  home: string;
  workDir: string;
} {
  const agentDir = join(layout.jobDir, "agent");
  const sessionDir = join(layout.jobDir, "sessions");
  const home = join(layout.jobDir, "home");
  // pi reads and migrates .pi/ in its working folder before any flag or
  // trust setting applies, so it never runs in the checkout.
  const workDir = join(layout.jobDir, "cwd");
  rmSync(workDir, { recursive: true, force: true });
  for (const dir of [agentDir, sessionDir, home, workDir])
    mkdirSync(dir, { recursive: true });
  writeFileSync(
    join(agentDir, "settings.json"),
    JSON.stringify(AGENT_SETTINGS),
  );

  const config: RunConfig = {
    checkout: layout.checkout,
    roots: layout.roots,
    aliases: [
      {
        from: resolve(layout.checkout, launch.artifactAlias),
        to: layout.artifactDir,
      },
    ],
    artifactDir: layout.artifactDir,
    lens: launch.lens,
    trace: {
      run_id: launch.runId,
      lens: launch.lens.skill_id,
      model: launch.model,
      prompt_hash: promptHash(launch.prompt),
    },
    systemPrompt: launch.systemPrompt,
    ...(launch.selectionPath === undefined
      ? {}
      : { output: selectionPathIn(layout, launch.selectionPath) }),
    ...(launch.writes === undefined
      ? {}
      : { writes: writesIn(layout, launch.artifactDir, launch.writes) }),
    ...(launch.cards === undefined ? {} : { cards: launch.cards }),
    ...(offersBash(launch) ? { bash: true as const } : {}),
  };
  const configPath = join(layout.jobDir, "run-config.json");
  writeFileSync(configPath, JSON.stringify(config));
  return { configPath, sessionDir, agentDir, home, workDir };
}

function parseEvents(
  stdout: string,
  stderr: string,
): Record<string, unknown>[] {
  return stdout
    .split("\n")
    .filter((line) => line.trim() !== "")
    .map((line) => {
      try {
        return JSON.parse(line) as Record<string, unknown>;
      } catch {
        throw new ReviewerFailed(
          `stdout line is not JSON: ${line.slice(0, 200)}`,
          stderr,
        );
      }
    });
}

const EGRESS_CA_VARS = ["NODE_EXTRA_CA_CERTS", "SSL_CERT_FILE"];

function egressCaEnv(): Record<string, string> {
  return Object.fromEntries(
    EGRESS_CA_VARS.flatMap((name) => {
      const value = process.env[name];
      return value ? [[name, value]] : [];
    }),
  );
}

function isAssistantMessageEnd(line: string): boolean {
  if (!line.includes('"message_end"')) return false;
  try {
    const event = JSON.parse(line) as {
      type?: string;
      message?: { role?: string };
    };
    return event.type === "message_end" && event.message?.role === "assistant";
  } catch {
    return false;
  }
}

async function runPi(launch: ReviewerLaunch, layout: Layout): Promise<StepRun> {
  const { configPath, sessionDir, agentDir, home, workDir } = prepareJobDir(
    launch,
    layout,
  );
  const env = {
    ...launch.providerEnv,
    ...egressCaEnv(),
    PATH: process.env.PATH ?? "",
    HOME: home,
    FAIRE_REVIEW_ENGINE_CONFIG: configPath,
  };
  launch.signal?.throwIfAborted();

  const child = spawn(launch.piBin, piArgs(launch, sessionDir, agentDir), {
    cwd: workDir,
    env,
    stdio: ["ignore", "pipe", "pipe"],
    detached: true,
  });
  let stdout = "";
  let stderr = "";
  let replied = launch.onFirstReply === undefined;
  let scanned = 0;
  child.stdout.setEncoding("utf8").on("data", (chunk: string) => {
    stdout += chunk;
    if (replied) return;
    const end = stdout.lastIndexOf("\n");
    if (end < scanned) return;
    const lines = stdout.slice(scanned, end).split("\n");
    scanned = end + 1;
    if (lines.some(isAssistantMessageEnd)) {
      replied = true;
      launch.onFirstReply?.();
    }
  });
  child.stderr
    .setEncoding("utf8")
    .on("data", (chunk: string) => (stderr += chunk));
  const kill = () => {
    try {
      process.kill(-(child.pid as number), "SIGKILL");
    } catch {
      child.kill("SIGKILL");
    }
  };
  const timeoutMs = launch.timeoutMs ?? DEFAULT_TIMEOUT_MS;
  let stopped: string | undefined;
  let timedOut = false;
  const timer = setTimeout(() => {
    timedOut = true;
    stopped = `timed out after ${timeoutMs} ms`;
    kill();
  }, timeoutMs);
  const onAbort = () => {
    stopped = `stopped: ${String(launch.signal?.reason)}`;
    kill();
  };
  launch.signal?.addEventListener("abort", onAbort, { once: true });
  const code = await new Promise<number | null>((resolvePromise, reject) => {
    child.on("error", reject);
    child.on("close", resolvePromise);
  }).finally(() => {
    clearTimeout(timer);
    launch.signal?.removeEventListener("abort", onAbort);
  });

  const fail = (reason: string) => {
    let usage: StepUsage | undefined;
    try {
      usage = usageFromStdout(stdout);
    } catch {
      usage = undefined;
    }
    return new ReviewerFailed(reason, stderr, usage, timedOut);
  };
  if (stopped !== undefined) throw fail(stopped);
  if (code !== 0) throw fail(`exit code ${code}`);
  const events = parseEvents(stdout, stderr);
  const usage = usageFromEvents(events);
  const settled = events.findLast((e) => e.type === "agent_settled");
  if (settled === undefined) throw fail("no agent_settled event");
  if (settled.aborted === true) throw fail("run aborted");
  const last = events.findLast(
    (e) =>
      e.type === "message_end" &&
      (e.message as { role?: string } | undefined)?.role === "assistant",
  );
  const lastMessage = last?.message as
    | { stopReason?: string; errorMessage?: unknown }
    | undefined;
  const stopReason = lastMessage?.stopReason;
  if (stopReason === "error" || stopReason === "aborted") {
    const detail =
      typeof lastMessage?.errorMessage === "string"
        ? `: ${lastMessage.errorMessage.slice(0, 500)}`
        : "";
    throw fail(`model stopped with ${stopReason}${detail}`);
  }
  return { events, stderr, usage };
}

export async function launchReviewer(
  launch: ReviewerLaunch,
): Promise<ReviewerRun> {
  assertProviderEnv(launch.model, launch.providerEnv);
  const layout = resolveLayout(launch);
  const findings = findingsPath(layout.artifactDir, launch.lens.skill_id);
  rmSync(findings, { force: true });
  const step = await runPi(launch, layout);
  if (!existsSync(findings))
    throw new ReviewerFailed(
      "the reviewer never wrote its findings (Write or submit_findings)",
      step.stderr,
      step.usage,
    );
  return {
    ...step,
    findingsPath: findings,
    findings: JSON.parse(readFileSync(findings, "utf8")) as FindingsFile,
  };
}

export async function launchSkillPicker(
  launch: ReviewerLaunch & { selectionPath: string },
): Promise<PickerRun> {
  assertProviderEnv(launch.model, launch.providerEnv);
  const layout = resolveLayout(launch);
  const selectionPath = selectionPathIn(layout, launch.selectionPath);
  rmSync(selectionPath, { force: true });
  const step = await runPi(launch, layout);
  if (!existsSync(selectionPath))
    throw new ReviewerFailed(
      "the picker never wrote its selection",
      step.stderr,
      step.usage,
    );
  try {
    return {
      ...step,
      selectionPath,
      selection: parseSelection(readFileSync(selectionPath, "utf8")),
    };
  } catch (error) {
    throw new ReviewerFailed(
      `the picker's selection is invalid: ${(error as Error).message}`,
      step.stderr,
      step.usage,
    );
  }
}

export async function launchStep(launch: ReviewerLaunch): Promise<StepRun> {
  assertProviderEnv(launch.model, launch.providerEnv);
  return runPi(launch, resolveLayout(launch));
}
