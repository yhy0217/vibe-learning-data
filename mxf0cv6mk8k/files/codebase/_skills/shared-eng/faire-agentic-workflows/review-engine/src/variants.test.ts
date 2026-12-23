import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { test } from "node:test";
import { chooseModels } from "./models.ts";
import { BREADTH_ID, LOGIC_SKILL } from "./plan.ts";
import {
  VARIANT_NAMES,
  type VariantName,
  resolveVariant,
  variantModels,
} from "./variants.ts";

const KEYS = {
  ANTHROPIC_API_KEY: "a",
  OPENAI_API_KEY: "o",
  GEMINI_API_KEY: "g",
};

const SONNET = "anthropic/claude-sonnet-5-5";
const HAIKU = "anthropic/claude-haiku-5-5";
const SOL = "openai/gpt-6.2-sol";
const BACK = [
  "pick",
  "dedup",
  "grade",
  "conflict",
  "pool",
  "comments",
] as const;

function choose(name: VariantName) {
  return chooseModels(KEYS, variantModels(resolveVariant(name)));
}

function pair(c: { model: string; thinking?: string }) {
  return [c.model, c.thinking];
}

test("baseline is today's design: per-skill, Sonnet high lenses, Haiku medium back half, no verify", () => {
  const config = resolveVariant("baseline");
  assert.equal(config.plan, "per-skill");
  assert.deepEqual(config.steps, {});
  assert.equal(config.verify, undefined);
  const c = choose("baseline");
  assert.deepEqual(pair(c({ kind: "lens", id: "cursor_review" })), [
    SONNET,
    "high",
  ]);
  for (const kind of BACK)
    assert.deepEqual(pair(c({ kind, id: "x" })), [HAIKU, "medium"]);
  assert.throws(() => c({ kind: "verify", id: "verify_finding-0" }));
});

test("neon-medium runs every lens on Gemini 4 Neon at medium and keeps the back half", () => {
  const c = choose("neon-medium");
  assert.equal(resolveVariant("neon-medium").plan, "per-skill");
  for (const id of ["cursor_review", "review-retries"])
    assert.deepEqual(pair(c({ kind: "lens", id })), [
      "google/gemini-4-neon",
      "medium",
    ]);
  assert.deepEqual(c({ kind: "lens", id: "x" }).providerEnv, {
    GEMINI_API_KEY: "g",
  });
  for (const kind of BACK)
    assert.deepEqual(pair(c({ kind, id: "x" })), [HAIKU, "medium"]);
});

test("council-sol moves only the breadth pass to Sol at high, keeps the Haiku grader, and adds a Luna verifier", () => {
  const config = resolveVariant("council-sol");
  const c = choose("council-sol");
  assert.deepEqual(pair(c({ kind: "lens", id: "cursor_review" })), [
    SOL,
    "high",
  ]);
  assert.deepEqual(c({ kind: "lens", id: "cursor_review" }).providerEnv, {
    OPENAI_API_KEY: "o",
  });
  assert.deepEqual(pair(c({ kind: "lens", id: "review-retries" })), [
    SONNET,
    "high",
  ]);
  assert.deepEqual(pair(c({ kind: "grade", id: "grade_finding-0" })), [
    HAIKU,
    "medium",
  ]);
  assert.deepEqual(pair(c({ kind: "verify", id: "verify_finding-0" })), [
    "openai/gpt-6-luna",
    "medium",
  ]);
  assert.deepEqual(config.verify?.skip_raised_by, ["openai"]);
  assert.deepEqual(Object.keys(config.steps), ["cursor_review"]);
});

test("readers-cards runs the four-reader plan with the second breaks reader on Sol", () => {
  const config = resolveVariant("readers-cards");
  assert.equal(config.plan, "readers4");
  const c = choose("readers-cards");
  assert.deepEqual(pair(c({ kind: "lens", id: "reader-breaks-a" })), [
    SONNET,
    "high",
  ]);
  assert.deepEqual(pair(c({ kind: "lens", id: "reader-breaks-b" })), [
    SOL,
    "high",
  ]);
  for (const id of ["reader-tests", "reader-rules"])
    assert.deepEqual(pair(c({ kind: "lens", id })), [SONNET, "high"]);
  assert.equal(config.verify, undefined);
  assert.equal(config.rule_cards, true);
  assert.deepEqual(pair(c({ kind: "cards", id: "cards-review-retries" })), [
    HAIKU,
    "low",
  ]);
});

test("rule cards follow the back-half model, and only a plan with a rules reader cuts them", () => {
  const c = chooseModels(
    KEYS,
    variantModels(
      resolveVariant("readers-cards", {
        backModel: "anthropic/claude-sonnet-5",
      }),
    ),
  );
  assert.deepEqual(pair(c({ kind: "cards", id: "cards-x" })), [
    "anthropic/claude-sonnet-5",
    "low",
  ]);
  const perSkill = resolveVariant("readers-cards", { plan: "per-skill" });
  assert.equal(perSkill.rule_cards, undefined);
  assert.equal(perSkill.kinds.cards, undefined);
  for (const name of ["baseline", "neon-medium", "council-sol"] as const)
    assert.equal(resolveVariant(name).rule_cards, undefined);
});

test("explicit flags win over the variant, lens flags over its lens step overrides too", () => {
  const config = resolveVariant("council-sol", {
    plan: "readers",
    lensThinking: "low",
    backModel: "google/gemini-4-hydrogen",
    backThinking: "minimal",
  });
  assert.equal(config.plan, "readers");
  assert.deepEqual(config.kinds.lens, { model: SONNET, thinking: "low" });
  assert.deepEqual(config.steps.cursor_review, {
    kind: "lens",
    model: SOL,
    thinking: "low",
  });
  for (const kind of ["dedup", "grade", "conflict", "pool"] as const)
    assert.deepEqual(config.kinds[kind], {
      model: "google/gemini-4-hydrogen",
      thinking: "minimal",
    });
  assert.equal(config.kinds.pick?.thinking, "minimal");
  assert.deepEqual(config.kinds.verify, {
    model: "openai/gpt-6-luna",
    thinking: "medium",
  });

  const allLenses = resolveVariant("council-sol", {
    lensModel: "google/gemini-4-neon",
  });
  assert.deepEqual(allLenses.steps, {});
  assert.deepEqual(allLenses.kinds.lens, {
    model: "google/gemini-4-neon",
    thinking: "high",
  });
});

test("every variant resolves to registered models and a JSON-safe config", () => {
  for (const name of VARIANT_NAMES) {
    const config = resolveVariant(name);
    chooseModels(KEYS, variantModels(config));
    assert.deepEqual(JSON.parse(JSON.stringify(config)), config);
  }
});

test("every variant runs check_unresolved_comments on today's Haiku medium, as the CLI resolves it", () => {
  for (const name of VARIANT_NAMES) {
    const c = choose(name);
    assert.deepEqual(
      pair(c({ kind: "comments", id: "check_unresolved_comments" })),
      [HAIKU, "medium"],
      name,
    );
  }
});

test("the CLI exits 2 on an unknown variant and lists the names", () => {
  const cli = new URL("./cli.ts", import.meta.url).pathname;
  const run = spawnSync(process.execPath, [cli, "--variant", "best"], {
    encoding: "utf8",
  });
  assert.equal(run.status, 2);
  assert.match(
    run.stderr,
    /unknown --variant "best"; variants: baseline, baseline-pyramid, baseline-pyramid-values, baseline-pyramid-no-pr, baseline-pyramid-logic-control, pyramid-terra-logic-breadth, pyramid-terra-logic-breadth-bash, neon-medium, neon-pyramid, council-sol, readers-cards/,
  );
});

test("the pyramid variants are baseline and neon-medium with the pyramid prompt", () => {
  for (const [name, base, options] of [
    ["baseline-pyramid", "baseline", {}],
    ["baseline-pyramid-values", "baseline", { hunks: false }],
    ["baseline-pyramid-no-pr", "baseline", { inline_pr: false }],
    [
      "baseline-pyramid-logic-control",
      "baseline",
      { control_skills: ["review-logic-correctness"] },
    ],
    ["neon-pyramid", "neon-medium", {}],
  ] as const) {
    const { pyramid, ...rest } = resolveVariant(name);
    assert.deepEqual(pyramid, options);
    assert.deepEqual(rest, resolveVariant(base));
  }
  assert.equal(resolveVariant("baseline").pyramid, undefined);
});

test("pyramid-terra-logic-breadth is baseline-pyramid with the logic and breadth lenses on Terra", () => {
  const { steps, ...rest } = resolveVariant("pyramid-terra-logic-breadth");
  const { steps: none, ...base } = resolveVariant("baseline-pyramid");
  assert.deepEqual(rest, base);
  assert.deepEqual(none, {});
  const terra = {
    kind: "lens",
    model: "openai/gpt-6.1-terra",
    thinking: "medium",
  };
  assert.deepEqual(steps, { [LOGIC_SKILL]: terra, [BREADTH_ID]: terra });
});

test("pyramid-terra-logic-breadth-bash is pyramid-terra-logic-breadth plus Bash, and no other variant has Bash", () => {
  const { bash, ...rest } = resolveVariant("pyramid-terra-logic-breadth-bash");
  assert.equal(bash, true);
  assert.deepEqual(rest, resolveVariant("pyramid-terra-logic-breadth"));
  for (const name of VARIANT_NAMES)
    if (name !== "pyramid-terra-logic-breadth-bash")
      assert.ok(!("bash" in resolveVariant(name)), name);
});
