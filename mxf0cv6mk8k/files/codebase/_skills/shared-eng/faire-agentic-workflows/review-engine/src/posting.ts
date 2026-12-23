import { mkdirSync, writeFileSync } from "node:fs";
import { dirname } from "node:path";
import { type Env, type Python, runScript } from "./scripts.ts";

const MODES = ["local", "shadow", "production", "swarm"] as const;
export type Mode = (typeof MODES)[number];

export const GITHUB_TOKEN_VARS = [
  "GH_TOKEN",
  "GITHUB_TOKEN",
  "GH_ENTERPRISE_TOKEN",
  "GITHUB_ENTERPRISE_TOKEN",
] as const;
const PR_BOT_KEY = "PR_BOT_API_KEY";

export class PostingRefused extends Error {
  constructor(message: string) {
    super(message);
    this.name = "PostingRefused";
  }
}

class PostingFailed extends Error {
  constructor(op: string, cause: Error) {
    super(`posting step ${op} failed: ${cause.message}`);
    this.name = "PostingFailed";
  }
}

export function posts(mode: Mode): boolean {
  return mode === "production" || mode === "swarm";
}

const plannedAs = (mode: Mode) => (mode === "swarm" ? "swarm" : "production");

// Production and swarm post only with an explicit flag, a PR and the
// faire-review App token. Every other mode refuses to start if it can see a
// GitHub token at all.
export function checkPostingGuard(guard: {
  mode: string;
  allowPosting: boolean;
  pr: number | undefined;
  env: Env;
}): Mode {
  const { mode, allowPosting, pr, env } = guard;
  if (!(MODES as readonly string[]).includes(mode)) {
    throw new PostingRefused(
      `mode must be one of ${MODES.join(", ")}, not ${JSON.stringify(mode)}`,
    );
  }
  if (posts(mode)) {
    if (!allowPosting) {
      throw new PostingRefused(
        `--mode ${mode} posts to the PR; pass --allow-posting to confirm`,
      );
    }
    if (pr === undefined) {
      throw new PostingRefused(
        `--mode ${mode} posts to a PR, so it needs --pr`,
      );
    }
    if (!env.GH_TOKEN) {
      throw new PostingRefused(
        `--mode ${mode} needs GH_TOKEN (the faire-review App installation token)`,
      );
    }
    return mode as Mode;
  }
  if (allowPosting) {
    throw new PostingRefused(
      `--allow-posting needs --mode production or swarm; ${mode} posts nothing`,
    );
  }
  const seen = GITHUB_TOKEN_VARS.filter((name) => env[name]);
  if (seen.length > 0) {
    throw new PostingRefused(
      `${mode} mode must not see a GitHub token; unset ${seen.join(", ")}`,
    );
  }
  return mode as Mode;
}

// What today's scripts get as their environment. A mode that posts nothing
// also drops the PR Bot key, so no script it runs can reach PR Bot either.
export function scriptEnv(mode: Mode, env: Env): Env {
  if (posts(mode)) return { ...env };
  const out = { ...env };
  for (const name of [...GITHUB_TOKEN_VARS, PR_BOT_KEY]) delete out[name];
  return out;
}

export type ReviewState =
  | "reviewed"
  | "same_head"
  | "reemission"
  | "rebase_of_reviewed";

export type PostingContext = {
  mode: Mode;
  state: ReviewState;
  repo: string;
  pr: number;
  runId: string;
  failedSkills: number;
  findingTypeBadges: boolean;
  apiBaseUrl?: string;
  at: (name: string) => string;
};

type PostingStep = {
  op: string;
  script: string;
  args: Record<string, string>;
  outcome: "ok" | "failed" | "skipped" | "not_run";
  reason?: string;
  output?: Record<string, unknown>;
  error?: string;
  duration_ms?: number;
  timed_out?: true;
};

export type PostingReport = {
  mode: Mode;
  planned_as: "production" | "swarm";
  state: ReviewState;
  steps: PostingStep[];
};

type Planned = {
  op: string;
  script?: string;
  args: Record<string, string>;
  onError: "continue" | "stop";
  timeoutMs?: number;
  when?: { ok: (done: PostingStep[]) => boolean; otherwise: string };
};

// A mode that posts nothing is planned as production, so its posting.json
// shows exactly what production would have run.
export function postingPlan(ctx: PostingContext): Planned[] {
  const as = plannedAs(ctx.mode);
  const { at, repo } = ctx;
  const pr = String(ctx.pr);
  const pathArgs = (names: Record<string, string>) =>
    Object.fromEntries(Object.entries(names).map(([k, v]) => [k, at(v)]));
  const completion: Planned = {
    op: "record_review_completion",
    args: {
      repo,
      "pr-number": pr,
      ...pathArgs({ "pr-summary": "pr_summary.json" }),
      "run-mode": as,
    },
    onError: "continue",
  };
  if (ctx.state === "rebase_of_reviewed") return [];
  if (ctx.state === "reemission") {
    return [
      {
        op: "reemit_same_head_review",
        args: {
          repo,
          "pr-number": pr,
          ...pathArgs({ "pr-summary": "pr_summary.json" }),
          "run-mode": as,
        },
        onError: "stop",
      },
      completion,
    ];
  }
  const approve: Planned = {
    op: "approve_pr",
    args: {
      ...pathArgs({
        "surviving-findings": "conflict/surviving_findings.json",
        "unresolved-comments": "comments/unresolved_comments.json",
        "pr-comments": "pr_comments.json",
        "pr-summary": "pr_summary.json",
      }),
      "failed-skills": String(ctx.failedSkills),
      repo,
      "pr-number": pr,
      "run-mode": as,
      ...pathArgs({
        summaries: "summaries/summaries.json",
        "skills-path": "selected_skills_with_review_sets.json",
      }),
    },
    onError: "stop",
  };
  if (ctx.state === "same_head") return [approve, completion];

  const findings = pathArgs({
    "surviving-findings": "conflict/surviving_findings.json",
    "filtered-findings": "conflict/filtered_findings.json",
    "pr-summary": "pr_summary.json",
  });
  const swarmFailed = (done: PostingStep[]) =>
    done.find((s) => s.op === "post_swarm_task")?.outcome === "failed";
  return [
    {
      op: "post_summary_comments",
      args: {
        ...pathArgs({
          summaries: "summaries/summaries.json",
          "pr-summary": "pr_summary.json",
        }),
        repo,
        "pr-number": pr,
        "run-mode": as,
        "skills-path": at("selected_skills_with_review_sets.json"),
      },
      onError: "continue",
    },
    {
      op: "post_ai_reviewer_findings",
      args: {
        ...findings,
        repo,
        "pr-number": pr,
        "run-mode": as === "swarm" ? "shadow" : as,
        ...(ctx.apiBaseUrl ? { "api-base-url": ctx.apiBaseUrl } : {}),
        "run-id": ctx.runId,
      },
      onError: "continue",
    },
    ...(as === "production" && ctx.findingTypeBadges
      ? [
          {
            op: "label_finding_types",
            script: "score_findings_shadow",
            args: {
              "question-set": "finding_type",
              ...pathArgs({
                "surviving-findings": "conflict/surviving_findings.json",
                "pr-summary": "pr_summary.json",
                "pr-diff": "pr.diff",
                "scores-out": "finding_types/finding_types.json",
              }),
            },
            onError: "continue" as const,
            timeoutMs: 30_000,
          },
        ]
      : []),
    ...(as === "swarm"
      ? [
          {
            op: "post_swarm_task",
            args: {
              ...pathArgs({
                "surviving-findings": "conflict/surviving_findings.json",
                "pr-summary": "pr_summary.json",
              }),
              "pr-number": pr,
            },
            onError: "continue" as const,
          },
        ]
      : []),
    {
      op: "post_github_comments",
      args: {
        ...findings,
        repo,
        "pr-number": pr,
        "run-mode": "production",
        ...pathArgs({
          "skills-path": "selected_skills_with_review_sets.json",
          summaries: "summaries/summaries.json",
          "finding-types": "finding_types/finding_types.json",
        }),
      },
      onError: "stop",
      ...(as === "swarm"
        ? {
            when: {
              ok: swarmFailed,
              otherwise: "post_swarm_task queued the findings",
            },
          }
        : {}),
    },
    approve,
    completion,
  ];
}

type Runner = {
  python: Python;
  cwd: string;
  signal: AbortSignal;
  env: Env;
  now?: () => number;
};

export function postingReport(ctx: PostingContext): PostingReport {
  return {
    mode: ctx.mode,
    planned_as: plannedAs(ctx.mode),
    state: ctx.state,
    steps: [],
  };
}

// Steps are added to `report` as they run, so a caller that passes its own
// still has the steps that ran when posting stops part way.
export async function runPosting(
  ctx: PostingContext,
  runner: Runner,
  report: PostingReport = postingReport(ctx),
): Promise<PostingReport> {
  const now = runner.now ?? Date.now;
  const out = ctx.at("engine/posting.json");
  const save = () => {
    mkdirSync(dirname(out), { recursive: true });
    writeFileSync(out, `${JSON.stringify(report, null, 2)}\n`);
  };
  for (const planned of postingPlan(ctx)) {
    const step: PostingStep = {
      op: planned.op,
      script: planned.script ?? planned.op,
      args: planned.args,
      outcome: "not_run",
    };
    report.steps.push(step);
    if (!posts(ctx.mode)) {
      step.reason = `${ctx.mode} mode posts nothing`;
      continue;
    }
    if (planned.when !== undefined && !planned.when.ok(report.steps)) {
      step.outcome = "skipped";
      step.reason = planned.when.otherwise;
      continue;
    }
    runner.signal.throwIfAborted();
    const signal =
      planned.timeoutMs === undefined
        ? runner.signal
        : AbortSignal.any([
            runner.signal,
            AbortSignal.timeout(planned.timeoutMs),
          ]);
    const start = now();
    try {
      step.output = await runScript(
        runner.python,
        step.script,
        planned.args,
        runner.cwd,
        signal,
        runner.env,
      );
      step.outcome = "ok";
    } catch (error) {
      step.outcome = "failed";
      step.error = (error as Error).message;
      // Its own timeout, or the whole review's (ReviewTimedOut).
      if (
        signal.aborted &&
        ["TimeoutError", "ReviewTimedOut"].includes(
          (signal.reason as Error | undefined)?.name ?? "",
        )
      )
        step.timed_out = true;
      if (planned.onError === "stop") {
        throw new PostingFailed(planned.op, error as Error);
      }
    } finally {
      step.duration_ms = Math.max(0, Math.round(now() - start));
      save();
    }
  }
  save();
  return report;
}
