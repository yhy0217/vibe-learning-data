import assert from "node:assert/strict";
import { existsSync, mkdtempSync, readFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { test } from "node:test";
import { emptyUsage, runCost } from "./cost.ts";
import {
  type RunContext,
  operationsFiles,
  writeOperationsFiles,
} from "./operations.ts";
import type { SkillEntry } from "./plan.ts";
import type { PostingReport } from "./posting.ts";
import type {
  FailedRun,
  ReviewResult,
  ScriptStep,
  StepRecord,
} from "./review.ts";

function step(
  kind: StepRecord["kind"],
  id: string,
  extra: Partial<StepRecord> = {},
): StepRecord {
  return {
    step: id,
    kind,
    model: "anthropic/claude-sonnet-5-5",
    prompt_hash: `sha256:${id}`,
    thinking: "high",
    status: "ok",
    usage: {
      input: 10,
      cache_read: 4,
      cache_write: 2,
      cache_write_1h: 1,
      output: 3,
      usd: 0.25,
    },
    started_at_ms: 1_000,
    duration_ms: 100,
    ...extra,
  };
}

const PICKED: SkillEntry[] = [
  {
    id: "review-a",
    path: ".claude/skills/review-a/SKILL.md",
    triggered_by: ["file:a/**"],
  },
  {
    id: "review-b",
    path: ".claude/skills/review-b/SKILL.md",
    triggered_by: ["always"],
  },
];

function okRecord(extra: Partial<ReviewResult> = {}): ReviewResult {
  const steps = extra.steps ?? [];
  return {
    run_id: "run-1",
    status: "ok",
    mode: "shadow",
    started_at: "2026-12-07T19:00:00.000Z",
    finished_at: "2026-12-07T19:01:30.500Z",
    pr: 7,
    review_state: "reviewed",
    artifact_dir: "/tmp/a",
    checkout_copy: "/tmp/c",
    plan: "per-skill",
    failed_lenses: [],
    steps,
    script_steps: [],
    pools: [],
    approval: { approve: true, reasons: [] },
    cost: runCost(steps),
    ...extra,
  };
}

function failedRecord(extra: Partial<FailedRun> = {}): FailedRun {
  const steps = extra.steps ?? [];
  return {
    run_id: "run-1",
    status: "failed",
    mode: "production",
    started_at: "2026-12-07T19:00:00.000Z",
    finished_at: "2026-12-07T19:00:02.000Z",
    error: "merge_findings.py failed (exit 2):\nbroken",
    steps,
    script_steps: [],
    cost: runCost(steps),
    ...extra,
  };
}

const DECLARED = {
  write_dedup_findings: ["surviving_count", "skipped", "success", "engine"],
  merge_findings: ["surviving_count"],
  approve_pr: ["run_mode", "approved", "skipped"],
};

const CTX: RunContext = { target: "pr", picked: PICKED, declared: DECLARED };

test("each model step kind lands under production's operation id", () => {
  const { dump } = operationsFiles(
    okRecord({
      steps: [
        step("pick", "select_context_skills"),
        step("lens", "cursor_review"),
        step("dedup", "apply_dedup_filter"),
        step("conflict", "resolve_conflicts"),
        step("comments", "check_unresolved_comments"),
      ],
    }),
    CTX,
  );
  assert.deepEqual(Object.keys(dump.operations), [
    "select_context_skills",
    "cursor_review",
    "apply_dedup_filter",
    "resolve_conflicts",
    "check_unresolved_comments",
    "engine:run",
  ]);
  assert.deepEqual(dump.operations.apply_dedup_filter, {
    success: true,
    skipped: false,
    duration_ms: 100,
    total_cost_usd: 0.25,
    input_tokens: 10,
    cached_input_tokens: 4,
    output_tokens: 3,
    cache_write_tokens: 2,
    cache_write_1h_tokens: 1,
    engine: "pi",
    step: "apply_dedup_filter",
    model: "anthropic/claude-sonnet-5-5",
    prompt_hash: "sha256:apply_dedup_filter",
    thinking: "high",
  });
  assert.equal(dump.finished_at, "2026-12-07T19:01:30.500Z");
});

test("lenses are one perform_reviews fan-out in the picked skills' order, with the sum of their usage and their wall-clock span", () => {
  const files = operationsFiles(
    okRecord({
      variant: "pyramid",
      steps: [
        step("lens", "reader-rules", { started_at_ms: 1_000, duration_ms: 50 }),
        step("lens", "review-b", { started_at_ms: 1_200, duration_ms: 300 }),
        step("lens", "review-a", {
          started_at_ms: 1_100,
          duration_ms: 50,
          status: "failed",
          error: "lens timed out",
          retried_after: "refused",
        }),
      ],
    }),
    CTX,
  );
  const parent = files.dump.operations.perform_reviews;
  assert.equal(parent.success, false);
  assert.equal(parent.duration_ms, 500, "1000 to 1500, not the 400 summed");
  assert.equal(parent.iteration_count, 3);
  assert.equal(parent.successful, 2);
  assert.equal(parent.failed, 1);
  assert.equal(parent.total_cost_usd, 0.75);
  assert.equal(parent.input_tokens, 30);
  assert.equal(parent.cached_input_tokens, 12);
  assert.equal(parent.output_tokens, 9);
  assert.equal(parent.cache_write_tokens, 6);
  assert.equal(parent.engine, "pi");
  assert.equal(parent.variant, "pyramid");
  const iterations = parent.iterations as Record<string, unknown>[];
  assert.deepEqual(
    iterations.map((it) => it.step),
    ["review-a", "review-b", "reader-rules"],
  );
  assert.equal(iterations[0].success, false);
  assert.equal(iterations[0].error, "lens timed out");
  assert.equal(iterations[0].retried_after, "refused");
  assert.equal(iterations[0].variant, "pyramid");
  for (const it of iterations) {
    assert.ok(!("skipped" in it) && !("iterations" in it));
    assert.ok(!("iteration_count" in it));
  }

  assert.deepEqual(files.skills, {
    merged_skills: [
      {
        id: "review-a",
        review_model: "anthropic/claude-sonnet-5-5",
        path: ".claude/skills/review-a/SKILL.md",
        triggered_by: ["file:a/**"],
      },
      {
        id: "review-b",
        review_model: "anthropic/claude-sonnet-5-5",
        path: ".claude/skills/review-b/SKILL.md",
        triggered_by: ["always"],
      },
      { id: "reader-rules", review_model: "anthropic/claude-sonnet-5-5" },
    ],
  });
});

test("graded findings are one grade_finding fan-out by idx, and pi-only steps are engine:<kind> fan-outs", () => {
  const { dump, skills } = operationsFiles(
    okRecord({
      steps: [
        step("grade", "grade_finding-10"),
        step("grade", "grade_finding-2"),
        step("verify", "verify_finding-2"),
        step("cards", "cards-review-a"),
        step("pool", "pool-security"),
      ],
    }),
    CTX,
  );
  assert.deepEqual(
    (dump.operations.grade_finding.iterations as { step: string }[]).map(
      (it) => it.step,
    ),
    ["grade_finding-2", "grade_finding-10"],
  );
  for (const op of ["engine:verify", "engine:cards", "engine:pool"])
    assert.equal(dump.operations[op].iteration_count, 1, op);
  assert.equal(skills, undefined, "no lens, no skills file");
});

test("a fan-out with an unpriced iteration has no parent cost, and an unpriced step none of its own", () => {
  const { dump } = operationsFiles(
    okRecord({
      steps: [
        step("grade", "grade_finding-0"),
        step("grade", "grade_finding-1", { usage: emptyUsage(null) }),
        step("pick", "select_context_skills", {
          usage: { ...emptyUsage(null), input: 7 },
        }),
      ],
    }),
    CTX,
  );
  const grade = dump.operations.grade_finding;
  assert.ok(!("total_cost_usd" in grade));
  assert.equal(grade.input_tokens, 10);
  const [priced, unpriced] = grade.iterations as Record<string, unknown>[];
  assert.equal(priced.total_cost_usd, 0.25);
  assert.ok(!("total_cost_usd" in unpriced));
  assert.ok(!("total_cost_usd" in dump.operations.select_context_skills));
  assert.equal(dump.operations.select_context_skills.input_tokens, 7);
  assert.deepEqual(dump.operations["engine:run"].unpriced_steps, [
    "grade_finding-1",
    "select_context_skills",
  ]);
});

test("script steps keep only their declared output, and never over the engine's own keys except skipped", () => {
  const scripts: ScriptStep[] = [
    {
      op: "write_dedup_findings",
      script: "apply_filter_decisions",
      status: "ok",
      duration_ms: 40,
      output: {
        surviving_count: 2,
        success: false,
        error: "not mine",
        duration_ms: 1,
        iterations: [],
        engine: "other",
        skip_reason: "nope",
        skipped: true,
        title: "the PR's title, which production never sends",
      },
    },
    {
      op: "write_conflict_findings",
      script: "apply_filter_decisions",
      status: "ok",
      duration_ms: 6,
      output: { surviving_count: 1 },
    },
    {
      op: "merge_findings",
      script: "merge_findings",
      status: "failed",
      duration_ms: 5,
      error: "merge_findings.py failed (exit 2):\nbroken",
    },
  ];
  const { dump } = operationsFiles(
    failedRecord({ script_steps: scripts }),
    CTX,
  );
  assert.deepEqual(dump.operations.write_dedup_findings, {
    success: true,
    skipped: true,
    duration_ms: 40,
    surviving_count: 2,
    engine: "pi",
  });
  assert.deepEqual(dump.operations.merge_findings, {
    success: false,
    skipped: false,
    error: "merge_findings.py failed (exit 2):\nbroken",
    duration_ms: 5,
    engine: "pi",
  });
  assert.deepEqual(
    dump.operations.write_conflict_findings,
    { success: true, skipped: false, duration_ms: 6, engine: "pi" },
    "an operation that declares nothing gets no output",
  );

  const unread = operationsFiles(failedRecord({ script_steps: scripts }), {
    ...CTX,
    declared: undefined,
  }).dump.operations.write_dedup_findings;
  assert.deepEqual(
    unread,
    { success: true, skipped: false, duration_ms: 40, engine: "pi" },
    "with the declared outputs unread, no output key at all",
  );
});

test("posting steps: ok keeps the script's output, failed its error, and skipped or not run is a skipped row", () => {
  const posting: PostingReport = {
    mode: "swarm",
    planned_as: "swarm",
    state: "reviewed",
    steps: [
      {
        op: "approve_pr",
        script: "approve_pr",
        args: {},
        outcome: "ok",
        output: {
          approved: true,
          skipped: false,
          run_mode: "swarm",
          reviewer: "faire-review",
        },
        duration_ms: 30,
      },
      {
        op: "post_swarm_task",
        script: "post_swarm_task",
        args: {},
        outcome: "failed",
        error: "post_swarm_task.py failed (exit 1)",
        duration_ms: 12,
      },
      {
        op: "post_github_comments",
        script: "post_github_comments",
        args: {},
        outcome: "skipped",
        reason: "post_swarm_task queued the findings",
      },
      {
        op: "record_review_completion",
        script: "record_review_completion",
        args: {},
        outcome: "not_run",
        reason: "shadow mode posts nothing",
      },
    ],
  };
  const { dump } = operationsFiles(okRecord(), { ...CTX, posting });
  assert.deepEqual(dump.operations.approve_pr, {
    success: true,
    skipped: false,
    duration_ms: 30,
    approved: true,
    run_mode: "swarm",
    engine: "pi",
  });
  assert.deepEqual(dump.operations.post_swarm_task, {
    success: false,
    skipped: false,
    error: "post_swarm_task.py failed (exit 1)",
    duration_ms: 12,
    engine: "pi",
  });
  for (const [op, reason] of [
    ["post_github_comments", "post_swarm_task queued the findings"],
    ["record_review_completion", "shadow mode posts nothing"],
  ])
    assert.deepEqual(dump.operations[op], {
      success: true,
      skipped: true,
      skip_reason: "condition_false",
      duration_ms: 0,
      engine: "pi",
      reason,
    });
});

test("engine:run records the whole run, ok or failed", () => {
  const ok = operationsFiles(
    okRecord({
      variant: "pyramid",
      failed_lenses: ["review-a"],
      approval: { approve: false, reasons: ["failed lens: review-a"] },
      steps: [step("lens", "review-a")],
    }),
    { ...CTX, target: "sha" },
  ).dump.operations["engine:run"];
  assert.deepEqual(ok, {
    success: true,
    skipped: false,
    duration_ms: 90_500,
    engine: "pi",
    variant: "pyramid",
    status: "ok",
    mode: "shadow",
    target: "sha",
    timed_out: false,
    review_state: "reviewed",
    plan: "per-skill",
    failed_lenses: ["review-a"],
    approval: { approve: false, reasons: ["failed lens: review-a"] },
    cost_usd: 0.25,
    unpriced_steps: [],
  });

  const failed = operationsFiles(failedRecord(), {
    ...CTX,
    timedOut: true,
  }).dump.operations["engine:run"];
  assert.deepEqual(failed, {
    success: false,
    skipped: false,
    error: "merge_findings.py failed (exit 2):\nbroken",
    duration_ms: 2_000,
    engine: "pi",
    status: "failed",
    mode: "production",
    target: "pr",
    timed_out: true,
    cost_usd: 0,
    unpriced_steps: [],
  });
});

test("a run with no model step writes only its scripts and engine:run, and drops an earlier skills file", () => {
  const dir = mkdtempSync(join(tmpdir(), "operations-"));
  const withLens = operationsFiles(
    okRecord({ steps: [step("lens", "review-a")] }),
    CTX,
  );
  writeOperationsFiles(dir, withLens);
  assert.ok(existsSync(join(dir, "engine/operations_skills.json")));

  const none = operationsFiles(
    okRecord({
      review_state: "same_head",
      plan: "none",
      script_steps: [
        {
          op: "synthesize_same_head_findings",
          script: "synthesize_same_head_findings",
          status: "ok",
          duration_ms: 3,
          output: { findings_count: 0 },
        },
      ],
    }),
    CTX,
  );
  writeOperationsFiles(dir, none);
  assert.ok(!existsSync(join(dir, "engine/operations_skills.json")));
  const written = JSON.parse(
    readFileSync(join(dir, "engine/operations.json"), "utf8"),
  );
  assert.deepEqual(Object.keys(written.operations), [
    "synthesize_same_head_findings",
    "engine:run",
  ]);
  assert.equal(written.operations["engine:run"].plan, "none");
});

test("planned lenses that never ran are failed iterations with no row, and a timeout marks the step and its parent", () => {
  const files = operationsFiles(
    failedRecord({
      steps: [
        step("lens", "review-a"),
        step("lens", "review-b", {
          status: "failed",
          error: "pi reviewer failed: timed out after 3000 ms",
          timed_out: true,
        }),
        step("lens", "cursor_review"),
      ],
    }),
    {
      ...CTX,
      plannedLenses: ["review-a", "review-b", "reader-rules", "cursor_review"],
    },
  );
  const parent = files.dump.operations.perform_reviews;
  assert.equal(parent.iteration_count, 3, "the breadth lens is its own op");
  assert.equal(parent.successful, 1);
  assert.equal(parent.failed, 2);
  assert.equal(parent.success, false);
  assert.equal(parent.timed_out, true);
  const iterations = parent.iterations as Record<string, unknown>[];
  assert.equal(iterations.length, 2);
  assert.equal(files.skills?.merged_skills.length, iterations.length);
  assert.ok(!("timed_out" in iterations[0]));
  assert.equal(iterations[1].timed_out, true);
  assert.ok(!("timed_out" in files.dump.operations.cursor_review));
});

test("lenses that were planned and never recorded a step are a failed perform_reviews with no iterations", () => {
  const files = operationsFiles(failedRecord({ steps: [] }), {
    ...CTX,
    timedOut: true,
    plannedLenses: ["review-a", "review-b", "cursor_review"],
  });
  const parent = files.dump.operations.perform_reviews;
  assert.equal(parent.success, false);
  assert.equal(parent.iteration_count, 2);
  assert.equal(parent.successful, 0);
  assert.equal(parent.failed, 2);
  assert.equal(parent.duration_ms, 0);
  assert.equal(parent.timed_out, true);
  assert.deepEqual(parent.iterations, []);
  assert.equal(files.skills, undefined);

  const none = operationsFiles(failedRecord({ steps: [] }), {
    ...CTX,
    plannedLenses: ["cursor_review"],
  });
  assert.ok(!("perform_reviews" in none.dump.operations));
});

test("a lens that never chose a model has no model and no review_model", () => {
  const files = operationsFiles(
    failedRecord({
      steps: [
        step("lens", "review-a", {
          model: "",
          prompt_hash: "",
          status: "failed",
          error: "the rendered prompt does not name x",
        }),
      ],
    }),
    CTX,
  );
  const [iteration] = files.dump.operations.perform_reviews
    .iterations as Record<string, unknown>[];
  assert.ok(!("model" in iteration));
  assert.deepEqual(files.skills?.merged_skills, [
    {
      id: "review-a",
      path: ".claude/skills/review-a/SKILL.md",
      triggered_by: ["file:a/**"],
    },
  ]);
});

test("a model step's known outputs and a timed-out script land on their ops", () => {
  const { dump } = operationsFiles(
    failedRecord({
      steps: [
        step("pick", "select_context_skills", {
          outputs: { selected_count: 2 },
        }),
        step("comments", "check_unresolved_comments", {
          outputs: { unresolved_count: 1 },
        }),
      ],
      script_steps: [
        {
          op: "merge_findings",
          script: "merge_findings",
          status: "failed",
          duration_ms: 5,
          error: "aborted",
          timed_out: true,
        },
      ],
    }),
    CTX,
  );
  assert.equal(dump.operations.select_context_skills.selected_count, 2);
  assert.equal(dump.operations.check_unresolved_comments.unresolved_count, 1);
  assert.equal(dump.operations.merge_findings.timed_out, true);
});
