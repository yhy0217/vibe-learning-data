import assert from "node:assert/strict";
import { mkdirSync, mkdtempSync, readFileSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { test } from "node:test";
import { promptHash } from "./findings.ts";
import {
  type SkillEntry,
  fourReadersPlan,
  isTestSkill,
  perSkillPlan,
  preferPiSkillFiles,
  readersPlan,
  skillDescription,
  splitReaderFindings,
} from "./plan.ts";

function skillDir() {
  const dir = mkdtempSync(join(tmpdir(), "review-plan-"));
  const skills: SkillEntry[] = [];
  for (const [id, frontmatter] of [
    ["review-logic-correctness", "description: Logic."],
    [
      "review-unit-tests",
      "description: >\n  Tests must\n  be able to fail.\nmetadata:\n  x: 1",
    ],
    ["review-retries", 'description: "Retries come from config."'],
  ]) {
    mkdirSync(join(dir, id));
    writeFileSync(
      join(dir, id, "SKILL.md"),
      `---\nname: ${id}\n${frontmatter}\n---\nBody\n`,
    );
    skills.push({ id, path: `${id}/SKILL.md`, triggered_by: [`file:${id}`] });
  }
  return { dir, skills };
}

test("skillDescription reads plain, quoted and folded descriptions", () => {
  const { dir } = skillDir();
  assert.equal(
    skillDescription(join(dir, "review-unit-tests/SKILL.md")),
    "Tests must be able to fail.",
  );
  assert.equal(
    skillDescription(join(dir, "review-retries/SKILL.md")),
    "Retries come from config.",
  );
});

test("today's plan is one lens per skill plus the breadth pass", () => {
  const { skills } = skillDir();
  assert.deepEqual(
    perSkillPlan(skills).map((l) => [l.lens.skill_id, l.operation]),
    [
      ["review-logic-correctness", "perform_reviews"],
      ["review-unit-tests", "perform_reviews"],
      ["review-retries", "perform_reviews"],
      ["cursor_review", "cursor_review"],
    ],
  );
});

test("the readers plan runs four lenses and indexes test and rule skills", () => {
  const { dir, skills } = skillDir();
  const plan = readersPlan(skills, dir, join(dir, "readers"));
  assert.deepEqual(
    plan.map((l) => [l.lens.skill_id, l.lens.sources]),
    [
      ["review-logic-correctness", undefined],
      ["cursor_review", undefined],
      ["reader-tests", ["review-unit-tests"]],
      ["reader-rules", ["review-retries"]],
    ],
  );
  const text = readFileSync(plan[2].skill?.path as string, "utf8");
  assert.match(
    text,
    /\| `review-unit-tests` \| `review-unit-tests\/SKILL.md` \| Tests must be able to fail\. \|/,
  );
});

test("the four-reader plan asks breaks-users-or-data twice, then the tests and rules readers", () => {
  const { dir, skills } = skillDir();
  const plan = fourReadersPlan(skills, dir, join(dir, "readers"));
  assert.deepEqual(
    plan.map((l) => [l.lens.skill_id, l.operation, l.lens.sources]),
    [
      ["reader-breaks-a", "perform_reviews", undefined],
      ["reader-breaks-b", "perform_reviews", undefined],
      ["reader-tests", "perform_reviews", ["review-unit-tests"]],
      ["reader-rules", "perform_reviews", ["review-retries"]],
    ],
  );
  for (const reader of plan.slice(0, 2)) {
    const text = readFileSync(reader.skill?.path as string, "utf8");
    assert.match(text, /Will this change break users or data\?/);
    assert.match(text, /`review-logic-correctness\/SKILL.md` \| Logic\. \|/);
    assert.doesNotMatch(text, /source_skill/);
    assert.deepEqual(reader.lens.triggered_by, [
      "index:review-logic-correctness",
    ]);
  }
  const withoutLogic = fourReadersPlan(
    skills.filter((s) => s.id !== "review-logic-correctness"),
    dir,
    join(dir, "readers-2"),
  );
  assert.deepEqual(
    withoutLogic.map((l) => l.lens.skill_id),
    ["reader-breaks-a", "reader-breaks-b", "reader-tests", "reader-rules"],
  );
  assert.doesNotMatch(
    readFileSync(withoutLogic[0].skill?.path as string, "utf8"),
    /\| id \|/,
  );
});

test("a reader's findings are split into one file per source skill", () => {
  const { dir, skills } = skillDir();
  const trace = {
    run_id: "r",
    lens: "reader-tests",
    model: "m",
    prompt_hash: promptHash("p"),
  };
  const finding = {
    file_path: "a.ts",
    line_range: [1, 1] as [number, number],
    problem_summary: "p",
    action: "a",
    confidence: 0.5,
    severity: 0.5,
    engine_trace: trace,
  };
  const file = {
    skill_id: "reader-tests",
    triggered_by: [],
    files_read: [],
    engine_trace: trace,
    findings: [{ ...finding, source_skill: "review-unit-tests" }],
  };
  const out = join(dir, "findings");
  mkdirSync(out);
  splitReaderFindings(file, skills, out);
  const split = JSON.parse(
    readFileSync(join(out, "review-unit-tests.json"), "utf8"),
  );
  assert.equal(split.skill_id, "review-unit-tests");
  assert.deepEqual(split.triggered_by, ["file:review-unit-tests"]);
  assert.throws(
    () =>
      splitReaderFindings(
        { ...file, findings: [{ ...finding, source_skill: "nope" }] },
        skills,
        out,
      ),
    /not in its index/,
  );
});

test("a skill is a test skill by its own name, not by the folders above it", () => {
  const skill = (id: string, path: string) => ({ id, path, triggered_by: [] });
  assert.equal(
    isTestSkill(skill("review-unit-tests", "review-unit-tests/SKILL.md")),
    true,
  );
  assert.equal(
    isTestSkill(skill("spec-testplan", "spec-testplan/SKILL.md")),
    true,
  );
  assert.equal(
    isTestSkill(skill("latest-api", "/work/skill-testing/latest-api/SKILL.md")),
    false,
  );
  assert.equal(
    isTestSkill(skill("attest-rules", "attest-rules/SKILL.md")),
    false,
  );
});

test("pi reads a skill's SKILL.pi.md from the skills root, never one in the checkout", () => {
  const root = mkdtempSync(join(tmpdir(), "review-plan-root-"));
  const checkout = mkdtempSync(join(tmpdir(), "review-plan-checkout-"));
  for (const [dir, id] of [
    [root, "review-logic-correctness"],
    [root, "review-retries"],
    [checkout, "repo-skill"],
  ] as const) {
    mkdirSync(join(dir, id));
    writeFileSync(join(dir, id, "SKILL.md"), "---\nname: x\n---\n");
  }
  writeFileSync(join(root, "review-logic-correctness", "SKILL.pi.md"), "pi");
  writeFileSync(join(checkout, "repo-skill", "SKILL.pi.md"), "from a PR");
  const entry = (id: string, path: string): SkillEntry => ({
    id,
    path,
    triggered_by: [],
  });
  const picked = preferPiSkillFiles(
    [
      entry(
        "review-logic-correctness",
        join(root, "review-logic-correctness/SKILL.md"),
      ),
      entry("review-retries", join(root, "review-retries/SKILL.md")),
      entry("repo-skill", "repo-skill/SKILL.md"),
    ],
    checkout,
    root,
  );
  assert.deepEqual(
    picked.map((s) => s.path),
    [
      join(root, "review-logic-correctness/SKILL.pi.md"),
      join(root, "review-retries/SKILL.md"),
      "repo-skill/SKILL.md",
    ],
  );
});
