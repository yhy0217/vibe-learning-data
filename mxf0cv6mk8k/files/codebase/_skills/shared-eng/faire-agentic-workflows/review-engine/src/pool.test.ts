import assert from "node:assert/strict";
import { mkdtempSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { test } from "node:test";
import {
  type PoolResult,
  approval,
  parsePoolReview,
  poolResultFromFiles,
} from "./pool.ts";

function pool(outcome: PoolResult["outcome"]): PoolResult {
  return { subject: "all", outcome, why: "", decisions: [] };
}

test("approval needs every lane at pass or skipped and no failed lens", () => {
  assert.deepEqual(approval([pool("pass"), pool("skipped")], []), {
    approve: true,
    reasons: [],
  });
  assert.deepEqual(approval([pool("changes_needed")], []), {
    approve: false,
    reasons: ["all: changes_needed"],
  });
  assert.deepEqual(approval([pool("pass")], ["review-retries"]), {
    approve: false,
    reasons: ["lens failed: review-retries"],
  });
});

test("a failed breadth pass does not withhold approval, as in today's pipeline", () => {
  assert.deepEqual(approval([pool("pass")], ["cursor_review"]), {
    approve: true,
    reasons: [],
  });
  assert.deepEqual(
    approval([pool("pass")], ["cursor_review", "review-retries"]),
    {
      approve: false,
      reasons: ["lens failed: review-retries"],
    },
  );
});

test("a pool's decisions keep survivors and give each dropped finding its reason", () => {
  const dir = mkdtempSync(join(tmpdir(), "review-pool-"));
  const surviving = join(dir, "surviving.json");
  const filtered = join(dir, "filtered.json");
  writeFileSync(
    surviving,
    JSON.stringify({
      findings: [{ id: "a", skill_id: "s", grader_reason: "Real." }],
    }),
  );
  writeFileSync(
    filtered,
    JSON.stringify({
      findings: [
        {
          id: "b",
          skill_id: "s",
          grading_outcome: "filtered_dedup",
          dedup_reason: "Same as a.",
        },
        {
          id: "c",
          skill_id: "t",
          grading_outcome: "filtered_threshold",
          filter_reason: "out_of_diff_range",
        },
      ],
    }),
  );
  const result = poolResultFromFiles("all", surviving, filtered);
  assert.equal(result.outcome, "changes_needed");
  assert.deepEqual(result.decisions, [
    { id: "a", skill_id: "s", keep: true, reason: "Real." },
    { id: "b", skill_id: "s", keep: false, reason: "dedup_reason: Same as a." },
    {
      id: "c",
      skill_id: "t",
      keep: false,
      reason: "filter_reason: out_of_diff_range",
    },
  ]);
});

test("a pool review must decide every finding once, with a reason", () => {
  const findings = [
    { id: "a", skill_id: "s" },
    { id: "b", skill_id: "t" },
  ];
  const ok = parsePoolReview(
    {
      outcome: "changes_needed",
      why: "One real problem.",
      decisions: [
        { idx: 0, keep: true, reason: "Real." },
        { idx: 1, keep: false, reason: "Style only." },
      ],
    },
    "tests",
    findings,
  );
  assert.deepEqual(
    ok.decisions.map((d) => [d.id, d.keep]),
    [
      ["a", true],
      ["b", false],
    ],
  );
  assert.throws(
    () =>
      parsePoolReview(
        {
          outcome: "pass",
          why: "Fine.",
          decisions: [
            { idx: 0, keep: true, reason: "Real." },
            { idx: 0, keep: false, reason: "x" },
          ],
        },
        "tests",
        findings,
      ),
    /finding 0 is decided twice; finding 1 has no decision; outcome is pass but a finding is kept/,
  );
  assert.throws(
    () =>
      parsePoolReview(
        { outcome: "maybe", why: "", decisions: [] },
        "tests",
        [],
      ),
    /outcome must be one of pass, changes_needed, needs_sme, skipped; why must be a sentence/,
  );
});
