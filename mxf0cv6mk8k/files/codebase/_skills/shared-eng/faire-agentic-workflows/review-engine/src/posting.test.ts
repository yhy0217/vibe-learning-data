import assert from "node:assert/strict";
import { existsSync, mkdtempSync, readFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { test } from "node:test";
import {
  type PostingContext,
  PostingRefused,
  checkPostingGuard,
  postingPlan,
  postingReport,
  runPosting,
  scriptEnv,
} from "./posting.ts";

const TOKEN = { GH_TOKEN: "ghs_test" };

function context(extra: Partial<PostingContext> = {}): PostingContext {
  const dir = mkdtempSync(join(tmpdir(), "posting-"));
  return {
    mode: "production",
    state: "reviewed",
    repo: "backend",
    pr: 42,
    runId: "run-1",
    failedSkills: 0,
    findingTypeBadges: true,
    at: (name) => join(dir, name),
    ...extra,
  };
}

test("production and swarm post only with --allow-posting, a PR and GH_TOKEN", () => {
  for (const mode of ["production", "swarm"]) {
    assert.throws(
      () => checkPostingGuard({ mode, allowPosting: false, pr: 1, env: TOKEN }),
      /pass --allow-posting/,
    );
    assert.throws(
      () =>
        checkPostingGuard({
          mode,
          allowPosting: true,
          pr: undefined,
          env: TOKEN,
        }),
      /needs --pr/,
    );
    assert.throws(
      () => checkPostingGuard({ mode, allowPosting: true, pr: 1, env: {} }),
      /needs GH_TOKEN/,
    );
    assert.equal(
      checkPostingGuard({ mode, allowPosting: true, pr: 1, env: TOKEN }),
      mode,
    );
  }
});

test("a mode that posts nothing refuses a GitHub token and --allow-posting", () => {
  for (const mode of ["shadow", "local"]) {
    for (const name of ["GH_TOKEN", "GITHUB_TOKEN"]) {
      assert.throws(
        () =>
          checkPostingGuard({
            mode,
            allowPosting: false,
            pr: 1,
            env: { [name]: "t" },
          }),
        (e: Error) =>
          e instanceof PostingRefused && e.message.includes(`unset ${name}`),
      );
    }
    assert.throws(
      () => checkPostingGuard({ mode, allowPosting: true, pr: 1, env: {} }),
      /posts nothing/,
    );
    assert.equal(
      checkPostingGuard({ mode, allowPosting: false, pr: 1, env: {} }),
      mode,
    );
  }
  assert.throws(
    () =>
      checkPostingGuard({ mode: "dry", allowPosting: false, pr: 1, env: {} }),
    /mode must be one of/,
  );
});

test("scripts in a mode that posts nothing get no GitHub token or PR Bot key", () => {
  const env = {
    PATH: "/bin",
    GH_TOKEN: "a",
    GITHUB_TOKEN: "b",
    PR_BOT_API_KEY: "c",
  };
  assert.deepEqual(scriptEnv("shadow", env), { PATH: "/bin" });
  assert.deepEqual(scriptEnv("production", env), env);
});

test("production posts in today's order", () => {
  assert.deepEqual(
    postingPlan(context()).map((p) => p.op),
    [
      "post_summary_comments",
      "post_ai_reviewer_findings",
      "label_finding_types",
      "post_github_comments",
      "approve_pr",
      "record_review_completion",
    ],
  );
  assert.ok(
    !postingPlan(context({ findingTypeBadges: false })).some(
      (p) => p.op === "label_finding_types",
    ),
  );
});

test("swarm queues a task, posts inline comments only if that fails, and sends findings telemetry as shadow", () => {
  const plan = postingPlan(context({ mode: "swarm" }));
  assert.deepEqual(
    plan.map((p) => p.op),
    [
      "post_summary_comments",
      "post_ai_reviewer_findings",
      "post_swarm_task",
      "post_github_comments",
      "approve_pr",
      "record_review_completion",
    ],
  );
  const byOp = Object.fromEntries(plan.map((p) => [p.op, p]));
  assert.equal(byOp.post_ai_reviewer_findings.args["run-mode"], "shadow");
  assert.equal(byOp.post_github_comments.args["run-mode"], "production");
  assert.equal(byOp.approve_pr.args["run-mode"], "swarm");
  const comments = byOp.post_github_comments.when;
  assert.ok(comments !== undefined);
  assert.equal(
    comments.ok([
      {
        op: "post_swarm_task",
        script: "post_swarm_task",
        args: {},
        outcome: "failed",
      },
    ]),
    true,
  );
  assert.equal(
    comments.ok([
      {
        op: "post_swarm_task",
        script: "post_swarm_task",
        args: {},
        outcome: "ok",
      },
    ]),
    false,
  );
});

test("a same-head run only retakes approval, and a re-emission reposts the old state", () => {
  assert.deepEqual(
    postingPlan(context({ state: "same_head" })).map((p) => p.op),
    ["approve_pr", "record_review_completion"],
  );
  assert.deepEqual(
    postingPlan(context({ state: "reemission" })).map((p) => p.op),
    ["reemit_same_head_review", "record_review_completion"],
  );
});

test("a rebase of the newest reviewed commit plans no posting, as today", () => {
  assert.deepEqual(postingPlan(context({ state: "rebase_of_reviewed" })), []);
});

test("approve_pr gets the failed-skill count and the unresolved comments file", () => {
  const ctx = context({ failedSkills: 2 });
  const approve = postingPlan(ctx).find((p) => p.op === "approve_pr");
  assert.equal(approve?.args["failed-skills"], "2");
  assert.equal(
    approve?.args["unresolved-comments"],
    ctx.at("comments/unresolved_comments.json"),
  );
});

test("shadow runs no posting command and writes production's plan to posting.json", async () => {
  const ctx = context({ mode: "shadow" });
  const report = await runPosting(ctx, {
    python: ["/nonexistent/python"],
    cwd: tmpdir(),
    signal: new AbortController().signal,
    env: {},
  });
  assert.equal(report.planned_as, "production");
  assert.ok(report.steps.length > 0);
  for (const step of report.steps) {
    assert.equal(step.outcome, "not_run");
    assert.equal(step.reason, "shadow mode posts nothing");
    assert.ok(!("duration_ms" in step));
  }
  assert.ok(existsSync(ctx.at("engine/posting.json")));
  assert.deepEqual(
    JSON.parse(readFileSync(ctx.at("engine/posting.json"), "utf8")),
    report,
  );
});

// Stands in for python: $1 is the script path, and stdout is its summary.
const FAKE_PYTHON = [
  "sh",
  "-c",
  'case "$1" in *record_review_completion*) echo nope >&2; exit 1;; esac; echo \'{"posted": 1}\'',
  "sh",
];

test("a posting step that ran records its duration, whether it passed or failed", async () => {
  let clock = 0;
  const report = await runPosting(context({ state: "reemission" }), {
    python: FAKE_PYTHON,
    cwd: tmpdir(),
    signal: new AbortController().signal,
    env: {},
    now: () => (clock += 7),
  });
  assert.deepEqual(
    report.steps.map((s) => [s.op, s.outcome, s.duration_ms]),
    [
      ["reemit_same_head_review", "ok", 7],
      ["record_review_completion", "failed", 7],
    ],
  );
  assert.deepEqual(report.steps[0].output, { posted: 1 });
  assert.match(report.steps[1].error ?? "", /nope/);
});

test("a report the caller passes in keeps the steps that ran when posting stops", async () => {
  const ctx = context({ state: "reemission" });
  const report = postingReport(ctx);
  await assert.rejects(
    runPosting(
      ctx,
      {
        python: ["sh", "-c", "echo nope >&2; exit 1", "sh"],
        cwd: tmpdir(),
        signal: new AbortController().signal,
        env: {},
      },
      report,
    ),
    /posting step reemit_same_head_review failed/,
  );
  assert.deepEqual(
    report.steps.map((s) => [s.op, s.outcome]),
    [["reemit_same_head_review", "failed"]],
  );
});

test("a posting step stopped by the whole review's timeout is marked timed out", async () => {
  const ctx = context();
  const report = postingReport(ctx);
  const controller = new AbortController();
  const reason = Object.assign(new Error("the whole review timed out"), {
    name: "ReviewTimedOut",
  });
  setTimeout(() => controller.abort(reason), 100);
  await assert.rejects(
    runPosting(
      ctx,
      {
        python: ["sh", "-c", "sleep 5", "sh"],
        cwd: tmpdir(),
        signal: controller.signal,
        env: {},
      },
      report,
    ),
  );
  assert.equal(report.steps[0].outcome, "failed");
  assert.equal(report.steps[0].timed_out, true);
});
