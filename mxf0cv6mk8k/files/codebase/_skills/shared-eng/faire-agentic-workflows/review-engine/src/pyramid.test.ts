import assert from "node:assert/strict";
import test from "node:test";
import {
  STAND_IN_SKILL,
  lensSystemPrompt,
  lineHunks,
  prContext,
  skillBrief,
} from "./pyramid.ts";
import type { SkillEntry } from "./plan.ts";

// A small stand-in for today's perform_reviews template.
function render(skill: SkillEntry): string {
  return [
    "You review code with one skill.",
    "",
    "## Skill",
    "",
    `Read the skill at: ${skill.path}`,
    `  - id: ${skill.id}`,
    `  - triggered_by: ${JSON.stringify(skill.triggered_by).replaceAll('","', '", "')}`,
    "",
    ...(skill.review_set
      ? [
          "## Scope",
          "",
          ...(skill.review_set as string[]).map((f) => `- ${f}`),
          "",
        ]
      : []),
    "## Output",
    "",
    `Write findings/${skill.id.replaceAll("/", "_")}.json`,
  ].join("\n");
}

const rules = render(STAND_IN_SKILL);

test("a skill with no conditional sections needs only its three values", () => {
  const skill = { id: "kotlin", path: "a/SKILL.md", triggered_by: ["x", "y"] };
  const brief = skillBrief(skill, rules, render(skill));
  assert.match(brief, /SKILL_PATH: `a\/SKILL.md`/);
  assert.match(brief, /TRIGGERED_BY: `\["x", "y"\]`/);
  assert.doesNotMatch(brief, /read differently/);
});

test("sections only some skills get, and values the stand-in cannot express, are spelled out", () => {
  const skill = {
    id: "team/kotlin",
    path: "a/SKILL.md",
    triggered_by: [],
    review_set: ["b.kt"],
  };
  const brief = skillBrief(skill, rules, render(skill));
  assert.match(brief, /rules add:\n\n> ## Scope\n>\n> - b\.kt/);
  assert.match(
    brief,
    /> Write findings\/team_kotlin\.json\n\ninstead of:\n\n> Write findings\/team\/kotlin\.json/,
  );
});

test("without hunks the brief gives only the skill's values", () => {
  const skill = {
    id: "team/kotlin",
    path: "a/SKILL.md",
    triggered_by: [],
    review_set: ["b.kt"],
  };
  const brief = skillBrief(skill, rules, render(skill), false);
  assert.match(brief, /SKILL_ID: `team\/kotlin`/);
  assert.doesNotMatch(brief, /read differently|instead of|b\.kt/);
  assert.match(brief, /Begin by reading the skill at `a\/SKILL.md`\.\n$/);
});

test("lineHunks reports nothing for identical text", () => {
  assert.deepEqual(lineHunks("a\nb", "a\nb"), []);
});

test("the PR context inlines files with a fence longer than any backtick run inside", () => {
  const out = prContext("dir", [{ name: "pr.diff", text: "+ ```code```\n" }]);
  assert.match(out, /## pr\.diff\n\n````\n\+ ```code```\n````/);
  assert.match(out, /do not Read them again/);
});

test("past the cap the largest files stay on disk and are named", () => {
  const out = prContext(
    "dir",
    [
      { name: "small.json", text: "{}" },
      { name: "big.diff", text: "x".repeat(50) },
    ],
    10,
  );
  assert.match(out, /Read them when the rules say to: `big\.diff`/);
  assert.match(out, /## small\.json/);
  assert.doesNotMatch(out, /## big\.diff/);
});

test("the lens system prompt runs from most shared to most specific", () => {
  const system = lensSystemPrompt("BASE", "RULES", "# This pull request\n");
  assert.ok(system.indexOf("BASE") < system.indexOf("RULES"));
  assert.ok(system.indexOf("RULES") < system.indexOf("# This pull request"));
});

test("without the PR context the lens system prompt ends with the rules", () => {
  assert.equal(
    lensSystemPrompt("BASE\n", "RULES\n", undefined),
    "BASE\n\n# Review rules\n\nRULES",
  );
});
