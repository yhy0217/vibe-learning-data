import assert from "node:assert/strict";
import { tmpdir } from "node:os";
import test from "node:test";
import { type ScriptStep, mapLimit, script, warmGroup } from "./review.ts";
import { ScriptFailed } from "./scripts.ts";

test("mapLimit refuses a concurrency that would run nothing", async () => {
  for (const limit of [0, -1, Number.NaN, 1.5])
    await assert.rejects(
      mapLimit([1], limit, async (n) => n),
      /concurrency/,
    );
  assert.deepEqual(await mapLimit([1, 2, 3], 2, async (n) => n * 2), [2, 4, 6]);
});

// Stands in for python: $1 is the script path, and stdout is its summary.
const FAKE_PYTHON = [
  "sh",
  "-c",
  'case "$1" in *merge_findings*) echo broken >&2; exit 2;; esac; echo \'{"count": 3}\'',
  "sh",
];

test("each script is recorded in call order under its operation, and a failed one is recorded, then rethrown", async () => {
  let clock = 1_000;
  const scriptSteps: ScriptStep[] = [];
  const run = {
    python: FAKE_PYTHON,
    checkout: tmpdir(),
    signal: new AbortController().signal,
    env: process.env,
    scriptSteps,
    now: () => (clock += 5),
  };
  assert.deepEqual(await script(run, "collect_summaries", {}), { count: 3 });
  await script(run, "apply_filter_decisions", {}, "write_dedup_findings");
  await assert.rejects(
    script(run, "merge_findings", {}),
    (e: Error) => e instanceof ScriptFailed && /broken/.test(e.message),
  );
  assert.deepEqual(
    scriptSteps.map(({ error, ...rest }) => rest),
    [
      {
        op: "collect_summaries",
        script: "collect_summaries",
        status: "ok",
        duration_ms: 5,
        output: { count: 3 },
      },
      {
        op: "write_dedup_findings",
        script: "apply_filter_decisions",
        status: "ok",
        duration_ms: 5,
        output: { count: 3 },
      },
      {
        op: "merge_findings",
        script: "merge_findings",
        status: "failed",
        duration_ms: 5,
      },
    ],
  );
  assert.equal(scriptSteps[0].error, undefined);
  assert.match(
    scriptSteps[2].error ?? "",
    /merge_findings\.py failed \(exit 2\):\nbroken/,
  );
});

test("a script whose stdout is not a JSON summary is recorded without that stdout", async () => {
  const scriptSteps: ScriptStep[] = [];
  const run = {
    python: ["sh", "-c", "echo 'PR title: secret plans'", "sh"],
    checkout: tmpdir(),
    signal: new AbortController().signal,
    env: process.env,
    scriptSteps,
    now: () => 0,
  };
  await assert.rejects(
    script(run, "collect_summaries", {}),
    (e: Error) =>
      e instanceof ScriptFailed &&
      /stdout is not a JSON summary \(23 bytes\)/.test(e.message) &&
      !e.message.includes("secret"),
  );
  assert.doesNotMatch(scriptSteps[0].error ?? "", /secret/);
});

test("the warm group is the pyramid lenses on the variant's lens model", () => {
  const plan = ["logic", "kotlin", "sql", "breadth"].map((skill_id) => ({
    lens: { skill_id },
  }));
  const shares = (spec: (typeof plan)[number]) =>
    spec.lens.skill_id !== "breadth";
  const ids = (steps: Record<string, { model: string }>) =>
    warmGroup(plan, shares, "a/sonnet", steps).map((s) => s.lens.skill_id);
  assert.deepEqual(ids({}), ["logic", "kotlin", "sql"]);
  assert.deepEqual(ids({ logic: { model: "o/terra" } }), ["kotlin", "sql"]);
  assert.deepEqual(
    ids({ logic: { model: "a/sonnet" } }),
    ["logic", "kotlin", "sql"],
    "a lens that differs only in effort shares the cache",
  );
  assert.deepEqual(ids({ breadth: { model: "o/terra" } }), [
    "logic",
    "kotlin",
    "sql",
  ]);
});
