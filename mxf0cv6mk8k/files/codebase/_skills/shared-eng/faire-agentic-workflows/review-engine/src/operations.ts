import { mkdirSync, rmSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import type { StepUsage } from "./cost.ts";
import { BREADTH_ID, type SkillEntry } from "./plan.ts";
import type { PostingReport } from "./posting.ts";
import type {
  FailedRun,
  ReviewResult,
  ScriptStep,
  StepRecord,
} from "./review.ts";

// What post_ai_reviewer_operations.py reads from faire-agent's `--output`
// dump, keyed by the ids of the operations in code-review-orchestrator.yaml.
// The launcher posts it; the engine only writes it.
type Op = Record<string, unknown>;

export type OperationsDump = {
  finished_at: string;
  operations: Record<string, Op>;
};

type MergedSkill = {
  id: string;
  review_model?: string;
  path?: string;
  triggered_by?: string[];
};

export type OperationsFiles = {
  dump: OperationsDump;
  // One entry per perform_reviews iteration, in the same order; absent when
  // no lens ran as perform_reviews.
  skills?: { merged_skills: MergedSkill[] };
};

export type RunContext = {
  target: "pr" | "sha";
  // The skills compute_review_sets.py returned, before pi swaps in its own
  // skill files: the ids, paths and triggers production would record.
  picked: SkillEntry[];
  posting?: PostingReport;
  timedOut?: boolean;
  // Each orchestrator operation's declared outputs. Unknown (undefined), a
  // script op carries none of its output.
  declared?: Record<string, string[]>;
  // The lens ids the plan meant to run, so lenses a failed run never reached
  // count as failed iterations, as production counts its planned items.
  plannedLenses?: string[];
};

// faire-agent keeps only an operation's declared outputs and merges them over
// its own keys. Of the keys the poster reads, production's scripts declare
// only `skipped`; the rest stay the engine's even if an operation declared
// one.
const ENGINE_KEYS = new Set([
  "success",
  "skip_reason",
  "error",
  "duration_ms",
  "total_cost_usd",
  "input_tokens",
  "cached_input_tokens",
  "output_tokens",
  "iteration_count",
  "iterations",
  "successful",
  "failed",
  "verification_attempts",
  "content",
  "operation_id",
  "engine",
  "variant",
]);

const SINGLE_OPS: Partial<Record<StepRecord["kind"], string>> = {
  pick: "select_context_skills",
  dedup: "apply_dedup_filter",
  conflict: "resolve_conflicts",
  comments: "check_unresolved_comments",
};

function fanOutOp(step: StepRecord): string | undefined {
  if (step.kind === "lens")
    return step.step === BREADTH_ID ? undefined : "perform_reviews";
  if (step.kind === "grade") return "grade_finding";
  if (step.kind in SINGLE_OPS) return undefined;
  return `engine:${step.kind}`;
}

function singleOp(step: StepRecord): string {
  return step.kind === "lens" ? BREADTH_ID : (SINGLE_OPS[step.kind] as string);
}

function scriptOutput(
  op: string,
  output: Record<string, unknown> | undefined,
  declared: Record<string, string[]> | undefined,
): Op {
  const keep = new Set(declared?.[op] ?? []);
  return Object.fromEntries(
    Object.entries(output ?? {}).filter(
      ([key]) => keep.has(key) && !ENGINE_KEYS.has(key),
    ),
  );
}

function tokens(usage: StepUsage): Op {
  return {
    ...(usage.usd === null ? {} : { total_cost_usd: usage.usd }),
    input_tokens: usage.input,
    cached_input_tokens: usage.cache_read,
    output_tokens: usage.output,
    cache_write_tokens: usage.cache_write,
    cache_write_1h_tokens: usage.cache_write_1h,
  };
}

function modelOp(step: StepRecord, common: Op): Op {
  return {
    success: step.status === "ok",
    skipped: false,
    ...(step.error === undefined ? {} : { error: step.error }),
    duration_ms: step.duration_ms,
    ...tokens(step.usage),
    ...(step.timed_out === true ? { timed_out: true } : {}),
    ...step.outputs,
    ...common,
    step: step.step,
    // A lens whose prompt could not be built never chose a model.
    ...(step.model === "" ? {} : { model: step.model }),
    prompt_hash: step.prompt_hash,
    ...(step.thinking === undefined ? {} : { thinking: step.thinking }),
    ...(step.retried_after === undefined
      ? {}
      : { retried_after: step.retried_after }),
  };
}

function sumUsage(steps: StepRecord[]): StepUsage {
  const sum = (key: Exclude<keyof StepUsage, "usd">) =>
    steps.reduce((total, s) => total + s.usage[key], 0);
  return {
    input: sum("input"),
    cache_read: sum("cache_read"),
    cache_write: sum("cache_write"),
    cache_write_1h: sum("cache_write_1h"),
    output: sum("output"),
    usd: steps.some((s) => s.usage.usd === null)
      ? null
      : steps.reduce((total, s) => total + (s.usage.usd as number), 0),
  };
}

// Iterations run concurrently, so the parent's duration is wall time from
// the first start to the last end, as faire-agent's parallel loop records it.
// `planned` counts items that never ran: they are failed iterations with no
// row, as in production.
function fanOutParent(steps: StepRecord[], planned: number, common: Op): Op {
  const count = Math.max(planned, steps.length);
  const successful = steps.filter((s) => s.status === "ok").length;
  const start = Math.min(...steps.map((s) => s.started_at_ms));
  const end = Math.max(...steps.map((s) => s.started_at_ms + s.duration_ms));
  return {
    success: successful === count,
    skipped: false,
    duration_ms: steps.length === 0 ? 0 : end - start,
    ...tokens(sumUsage(steps)),
    timed_out: steps.some((s) => s.timed_out === true),
    iteration_count: count,
    successful,
    failed: count - successful,
    iterations: steps.map((s) => {
      const { skipped: _, ...iteration } = modelOp(s, common);
      return iteration;
    }),
    ...common,
  };
}

// Today's loops run in input order: skills in compute_review_sets.py's order
// and findings by idx. A lens that is not a picked skill (a reader) follows.
function inLoopOrder(op: string, steps: StepRecord[], picked: SkillEntry[]) {
  const rank = (s: StepRecord): number => {
    if (op === "grade_finding") return Number(s.step.split("-").pop());
    if (op !== "perform_reviews") return 0;
    const at = picked.findIndex((p) => p.id === s.step);
    return at === -1 ? picked.length : at;
  };
  return steps
    .map((s, i) => ({ s, i, r: rank(s) }))
    .sort((a, b) => a.r - b.r || a.i - b.i)
    .map(({ s }) => s);
}

function postingOps(ctx: RunContext, common: Op) {
  return (ctx.posting?.steps ?? []).map((step): [string, Op] => {
    if (step.outcome === "skipped" || step.outcome === "not_run") {
      // faire-agent's reason for an operation its `when:` left out.
      return [
        step.op,
        {
          success: true,
          skipped: true,
          skip_reason: "condition_false",
          duration_ms: 0,
          ...common,
          ...(step.reason === undefined ? {} : { reason: step.reason }),
        },
      ];
    }
    return [
      step.op,
      {
        success: step.outcome === "ok",
        skipped: false,
        ...(step.error === undefined ? {} : { error: step.error }),
        duration_ms: step.duration_ms ?? 0,
        ...(step.timed_out === true ? { timed_out: true } : {}),
        ...scriptOutput(step.op, step.output, ctx.declared),
        ...common,
      },
    ];
  });
}

function scriptOps(
  steps: ScriptStep[],
  declared: RunContext["declared"],
  common: Op,
) {
  return steps.map((step): [string, Op] => [
    step.op,
    {
      success: step.status === "ok",
      skipped: false,
      ...(step.error === undefined ? {} : { error: step.error }),
      duration_ms: step.duration_ms,
      ...(step.timed_out === true ? { timed_out: true } : {}),
      ...scriptOutput(step.op, step.output, declared),
      ...common,
    },
  ]);
}

function runOp(record: ReviewResult | FailedRun, ctx: RunContext, common: Op) {
  const ok = record.status === "ok";
  return {
    success: ok,
    skipped: false,
    ...(ok ? {} : { error: record.error }),
    duration_ms: Math.max(
      0,
      Date.parse(record.finished_at) - Date.parse(record.started_at),
    ),
    ...common,
    status: record.status,
    mode: record.mode,
    target: ctx.target,
    timed_out: ctx.timedOut === true,
    ...(ok
      ? {
          review_state: record.review_state,
          plan: record.plan,
          failed_lenses: record.failed_lenses,
          approval: record.approval,
        }
      : {}),
    cost_usd: record.cost.usd,
    unpriced_steps: record.cost.unpriced_steps,
  };
}

export function operationsFiles(
  record: ReviewResult | FailedRun,
  ctx: RunContext,
): OperationsFiles {
  const common: Op = {
    engine: "pi",
    ...(record.variant === undefined ? {} : { variant: record.variant }),
  };
  const operations: Record<string, Op> = Object.fromEntries(
    scriptOps(record.script_steps, ctx.declared, common),
  );
  const loops = new Map<string, StepRecord[]>();
  for (const step of record.steps) {
    const op = fanOutOp(step);
    if (op === undefined) operations[singleOp(step)] = modelOp(step, common);
    else loops.set(op, [...(loops.get(op) ?? []), step]);
  }
  const plannedReviews = (ctx.plannedLenses ?? []).filter(
    (id) => id !== BREADTH_ID,
  ).length;
  let lenses: StepRecord[] | undefined;
  for (const [op, steps] of loops) {
    const ordered = inLoopOrder(op, steps, ctx.picked);
    if (op === "perform_reviews") lenses = ordered;
    operations[op] = fanOutParent(
      ordered,
      op === "perform_reviews" ? plannedReviews : 0,
      common,
    );
  }
  // The run stopped after planning its lenses and before any recorded a step.
  if (lenses === undefined && plannedReviews > 0) {
    operations.perform_reviews = {
      ...fanOutParent([], plannedReviews, common),
      timed_out: ctx.timedOut === true,
    };
  }
  for (const [op, entry] of postingOps(ctx, common)) operations[op] = entry;
  operations["engine:run"] = runOp(record, ctx, common);

  const dump = { finished_at: record.finished_at, operations };
  if (lenses === undefined) return { dump };
  return {
    dump,
    skills: {
      merged_skills: lenses.map((lens) => {
        const skill = ctx.picked.find((p) => p.id === lens.step);
        return {
          id: lens.step,
          ...(lens.model === "" ? {} : { review_model: lens.model }),
          ...(skill === undefined
            ? {}
            : { path: skill.path, triggered_by: skill.triggered_by }),
        };
      }),
    },
  };
}

export function writeOperationsFiles(
  artifactDir: string,
  files: OperationsFiles,
): void {
  const dir = join(artifactDir, "engine");
  mkdirSync(dir, { recursive: true });
  const skillsPath = join(dir, "operations_skills.json");
  if (files.skills === undefined) rmSync(skillsPath, { force: true });
  else writeFileSync(skillsPath, `${JSON.stringify(files.skills, null, 2)}\n`);
  writeFileSync(
    join(dir, "operations.json"),
    `${JSON.stringify(files.dump, null, 2)}\n`,
  );
}
