import { readFileSync } from "node:fs";
import { join } from "node:path";
import type { Outcome } from "./pool.ts";

const PAGE_SCHEMA_VERSION = 1;

const OUTCOMES: Outcome[] = ["needs_sme", "changes_needed", "pass", "skipped"];

export type PageLane = {
  subject: string;
  outcome: Outcome;
  why: string;
  kept: number;
  dropped: number;
};

export type PageTrace = {
  run_id: string;
  lens: string;
  model: string;
  prompt_hash: string;
};

export type PageFinding = {
  id: string;
  lane: string;
  file: string;
  line_start: number | null;
  line_end: number | null;
  text: string;
  action: string | null;
  lens: string;
  engine_trace: PageTrace | null;
};

export type PageDropped = {
  id: string;
  lane: string;
  file: string;
  line_start: number | null;
  line_end: number | null;
  text: string;
  lens: string;
  reason: string;
};

export type PageTokens = {
  input: number;
  output: number;
  cache_read: number;
  cache_write: number;
  cache_write_1h: number;
};

export type PageSkill = PageTokens & {
  id: string;
  model: string;
  status: "ok" | "failed";
  usd: number | null;
};

export type Page = {
  schema_version: typeof PAGE_SCHEMA_VERSION;
  pr: {
    repo: string;
    number: number | null;
    title: string;
    author: string;
    url: string | null;
    base_sha: string;
    head_sha: string;
    additions: number | null;
    deletions: number | null;
  };
  run: {
    run_id: string;
    plan: string;
    approve: boolean;
    approval_reasons: string[];
  };
  lanes: PageLane[];
  findings: PageFinding[];
  dropped: PageDropped[];
  skills: PageSkill[];
  cost: PageTokens & { usd: number; unpriced_steps: string[] };
};

type Json = Record<string, unknown>;

function readJson(root: string, name: string): Json {
  const path = join(root, name);
  try {
    return JSON.parse(readFileSync(path, "utf8")) as Json;
  } catch (error) {
    throw new Error(
      `${path}: ${(error as Error).message}; is this a finished engine artifact folder?`,
    );
  }
}

function str(value: unknown, fallback = ""): string {
  return typeof value === "string" ? value : fallback;
}

function num(value: unknown): number | null {
  return typeof value === "number" && Number.isFinite(value) ? value : null;
}

function list(value: unknown, where: string): Json[] {
  if (!Array.isArray(value)) throw new Error(`${where} must be a list`);
  return value as Json[];
}

function strings(value: unknown, where: string): string[] {
  if (value === undefined) return [];
  if (!Array.isArray(value) || !value.every((v) => typeof v === "string")) {
    throw new Error(`${where} must be a list of strings`);
  }
  return value;
}

function outcome(value: unknown, subject: string): Outcome {
  if (!OUTCOMES.includes(value as Outcome)) {
    throw new Error(
      `engine/run.json pool ${subject} has outcome ${String(value)}`,
    );
  }
  return value as Outcome;
}

const DROP_REASONS = [
  "pool_reason",
  "conflict_reason",
  "skill_contravention_reason",
  "grader_reason",
  "dedup_reason",
  "filter_reason",
  "grading_outcome",
];

function dropReason(f: Json): string {
  const key = DROP_REASONS.find((k) => typeof f[k] === "string" && f[k] !== "");
  return key === undefined ? "dropped" : `${key}: ${f[key] as string}`;
}

function where(f: Json): Pick<PageFinding, "file" | "line_start" | "line_end"> {
  const range = Array.isArray(f.line_range) ? f.line_range : [];
  return {
    file: str(f.file_path),
    line_start: num(range[0]),
    line_end: num(range[1] ?? range[0]),
  };
}

function trace(f: Json): PageTrace | null {
  const t = f.engine_trace as Json | undefined;
  if (typeof t !== "object" || t === null) return null;
  return {
    run_id: str(t.run_id),
    lens: str(t.lens),
    model: str(t.model),
    prompt_hash: str(t.prompt_hash),
  };
}

function text(f: Json): string {
  return str(f.problem_summary) || str(f.description) || "(no text)";
}

function tokens(u: Json): PageTokens {
  return {
    input: num(u.input) ?? 0,
    output: num(u.output) ?? 0,
    cache_read: num(u.cache_read) ?? 0,
    cache_write: num(u.cache_write) ?? 0,
    cache_write_1h: num(u.cache_write_1h) ?? 0,
  };
}

function laneOf(f: Json): string {
  return str(f.pool, "all");
}

function byWorstOutcome(a: PageLane, b: PageLane): number {
  return OUTCOMES.indexOf(a.outcome) - OUTCOMES.indexOf(b.outcome);
}

// One finished engine artifact folder in, one page JSON out. The folder is
// the tree runReview leaves: engine/run.json, pr_summary.json and the
// conflict/ stage with the kept and dropped findings.
export function buildPage(artifactDir: string, repo: string): Page {
  const run = readJson(artifactDir, "engine/run.json");
  if (run.status !== "ok") {
    throw new Error(
      `engine/run.json says the review ${str(run.status, "has no status")}; only a finished review has a page`,
    );
  }
  const pr = readJson(artifactDir, "pr_summary.json");
  const kept = list(
    readJson(artifactDir, "conflict/surviving_findings.json").findings,
    "conflict/surviving_findings.json findings",
  );
  const dropped = list(
    readJson(artifactDir, "conflict/filtered_findings.json").findings,
    "conflict/filtered_findings.json findings",
  );
  const approval = (run.approval ?? {}) as Json;

  const findings = kept.map(
    (f): PageFinding => ({
      id: str(f.id),
      lane: laneOf(f),
      ...where(f),
      text: text(f),
      action: str(f.action) || null,
      lens: str(f.skill_id),
      engine_trace: trace(f),
    }),
  );
  const droppedOut = dropped.map(
    (f): PageDropped => ({
      id: str(f.id),
      lane: laneOf(f),
      ...where(f),
      text: text(f),
      lens: str(f.skill_id),
      reason: dropReason(f),
    }),
  );
  const lanes = list(run.pools, "engine/run.json pools")
    .map(
      (p): PageLane => ({
        subject: str(p.subject),
        outcome: outcome(p.outcome, str(p.subject)),
        why: str(p.why),
        kept: findings.filter((f) => f.lane === p.subject).length,
        dropped: droppedOut.filter((f) => f.lane === p.subject).length,
      }),
    )
    .sort(byWorstOutcome);
  const steps = list(run.steps, "engine/run.json steps");
  const cost = (run.cost ?? {}) as Json;

  return {
    schema_version: PAGE_SCHEMA_VERSION,
    pr: {
      repo,
      number: num(pr.number),
      title: str(pr.title),
      author: str(pr.author),
      url: typeof pr.url === "string" ? pr.url : null,
      base_sha: str(pr.base_sha),
      head_sha: str(pr.head_sha),
      additions: num(pr.additions),
      deletions: num(pr.deletions),
    },
    run: {
      run_id: str(run.run_id),
      plan: str(run.plan),
      approve: approval.approve === true,
      approval_reasons: strings(
        approval.reasons,
        "engine/run.json approval.reasons",
      ),
    },
    lanes,
    findings,
    dropped: droppedOut,
    skills: steps
      .filter((s) => s.kind === "lens")
      .map((s) => {
        const usage = (s.usage ?? {}) as Json;
        return {
          id: str(s.step),
          model: str(s.model),
          status: s.status === "ok" ? "ok" : "failed",
          usd: num(usage.usd),
          ...tokens(usage),
        };
      }),
    cost: {
      ...tokens(cost),
      usd: num(cost.usd) ?? 0,
      unpriced_steps: strings(
        cost.unpriced_steps,
        "engine/run.json cost.unpriced_steps",
      ),
    },
  };
}
