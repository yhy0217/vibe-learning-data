// Runs whole reviews on the real pi binary (PI_BIN) with pi's faux provider,
// and today's scripts as commands. No model is called.
import assert from "node:assert/strict";
import { execFile, execFileSync } from "node:child_process";
import {
  existsSync,
  mkdirSync,
  mkdtempSync,
  readFileSync,
  readdirSync,
  realpathSync,
  rmSync,
  writeFileSync,
} from "node:fs";
import { createServer } from "node:http";
import type { AddressInfo } from "node:net";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { test } from "node:test";
import { cardsKey } from "../src/cards.ts";
import { findingsStem, validateFindingsFile } from "../src/findings.ts";
import type { DecisionClient, DecisionRequest } from "../src/decisions.ts";
import { type ChooseModel, todayEffort } from "../src/models.ts";
import type { SkillEntry } from "../src/plan.ts";
import { GITHUB_TOKEN_VARS } from "../src/posting.ts";
import {
  DECLARED_OUTPUTS,
  DEFAULT_PYTHON,
  SCRIPTS_DIR,
} from "../src/scripts.ts";
import {
  type ReviewOptions,
  ReviewTimedOut,
  type StepRecord,
  runReview,
} from "../src/review.ts";
import { resolveVariant } from "../src/variants.ts";

const PI_BIN = process.env.PI_BIN;
if (PI_BIN === undefined || !existsSync(PI_BIN)) {
  throw new Error("PI_BIN must point to the pi binary from fetch-pi.sh");
}
const FAUX = new URL("./testing/faux-reviewer.ts", import.meta.url).pathname;

type Turn =
  | { name: string; args: Record<string, unknown> }[]
  | { text: string }
  | { sleepMs: number };

function write(path: string, text: string): void {
  mkdirSync(dirname(path), { recursive: true });
  writeFileSync(path, text);
}

function git(cwd: string, ...args: string[]): string {
  return execFileSync("git", args, { cwd, encoding: "utf8" }).trim();
}

const SKILLS = {
  "review-logic-correctness": "Will this change break users or data?",
  "review-retries": "Retry counts come from config, never literals.",
  "review-unit-tests": "Every behavior change has a unit test that can fail.",
};
const ALWAYS_REVIEW = "review-logic-correctness";

function fixtureRepo(skillsDir = ".claude/skills") {
  const base = realpathSync(mkdtempSync(join(tmpdir(), "review-run-")));
  const checkout = join(base, "repo");
  mkdirSync(checkout);
  git(checkout, "init", "--quiet", "--initial-branch=main");
  git(checkout, "config", "user.email", "fixture@example.com");
  git(checkout, "config", "user.name", "Fixture");
  for (const [id, description] of Object.entries(SKILLS)) {
    write(
      join(checkout, skillsDir, id, "SKILL.md"),
      `---\nname: ${id}\ndescription: >\n  ${description}\n${id === ALWAYS_REVIEW ? "always_review: true\n" : ""}---\n# ${id}\n`,
    );
  }
  write(
    join(checkout, "src/app.ts"),
    "export const a = 1;\nexport const retries = 3;\n",
  );
  git(checkout, "add", "-A");
  git(checkout, "commit", "--quiet", "-m", "base");
  const baseSha = git(checkout, "rev-parse", "HEAD");
  write(
    join(checkout, "src/app.ts"),
    "export const a = 1;\nexport const retries = 30;\nexport const backoff = 2;\n",
  );
  write(
    join(checkout, "src/app.test.ts"),
    "test('retries', () => expect(retries).toBe(retries));\n",
  );
  git(checkout, "add", "-A");
  git(checkout, "commit", "--quiet", "-m", "head");
  const headSha = git(checkout, "rev-parse", "HEAD");
  const folder = `fixture_sha_${headSha.slice(0, 12)}`;
  const alias = join(".stored_answers/code-review-orchestrator", folder);
  const artifactRoot = join(base, "artifacts");
  const artifactDir = join(artifactRoot, folder);
  const lenses: SkillEntry[] = Object.keys(SKILLS).map((id) => ({
    id,
    path: `${skillsDir}/${id}/SKILL.md`,
    triggered_by: ["file:src/**"],
    review_model: null,
    review_model_params: null,
  }));
  return {
    base,
    checkout,
    baseSha,
    headSha,
    alias,
    artifactRoot,
    artifactDir,
    lenses,
  };
}

type Fixture = ReturnType<typeof fixtureRepo>;

function fauxModels(
  fx: Fixture,
  scripts: Record<string, Turn[]>,
  calls: string[],
): ChooseModel {
  return (step) => {
    calls.push(step.id);
    assert.ok(
      !existsSync(join(fx.checkout, fx.alias)),
      `${step.id} started with the artifact tree inside the checkout`,
    );
    const turns = scripts[step.id];
    if (turns === undefined) throw new Error(`no faux script for ${step.id}`);
    const script = join(fx.base, "faux", `${step.id}.json`);
    write(script, JSON.stringify(turns));
    return {
      model: "faux/faux-1",
      thinking: todayEffort(step),
      providerEnv: {
        FAUX_SCRIPT: script,
        FAUX_CAPTURE: join(fx.base, "faux", `${step.id}.capture.jsonl`),
      },
    };
  };
}

function submit(findings: Record<string, unknown>[]): Turn[] {
  return [[{ name: "submit_findings", args: { files_read: [], findings } }]];
}

function finding(path: string, line: number, summary: string, extra = {}) {
  return {
    file_path: path,
    line_range: [line, line],
    problem_summary: summary,
    action: "Fix it.",
    confidence: 0.8,
    severity: 0.6,
    ...extra,
  };
}

// The dedup and conflict models write only their decisions file;
// apply_filter_decisions.py writes the stage's findings files from it.
function decide(fx: Fixture, stage: string, decisions: object): Turn[] {
  return [
    [
      {
        name: "Write",
        args: {
          file_path: join(fx.alias, stage, "decisions.json"),
          content: JSON.stringify(decisions),
        },
      },
    ],
    { text: "Done." },
  ];
}

const KEEP_ALL = {
  dedup: { suppressed: [], canonical_edits: [] },
  conflict: { skill_contraventions: [], conflict_suppressions: [] },
};

function verdict(fx: Fixture, idx: number, accept: boolean): Turn[] {
  return [
    [
      {
        name: "Write",
        args: {
          file_path: join(fx.alias, "grading/verdicts", `${idx}.json`),
          content: JSON.stringify({
            idx,
            accept,
            grader_reason: accept ? "Grounded." : "Not grounded.",
          }),
        },
      },
    ],
    { text: "Done." },
  ];
}

function backHalf(fx: Fixture, accepts: boolean[]): Record<string, Turn[]> {
  return {
    apply_dedup_filter: decide(fx, "dedup", KEEP_ALL.dedup),
    resolve_conflicts: decide(fx, "conflict", KEEP_ALL.conflict),
    ...Object.fromEntries(
      accepts.map((ok, i) => [`grade_finding-${i}`, verdict(fx, i, ok)]),
    ),
  };
}

function options(
  fx: Fixture,
  chooseModel: ChooseModel,
  extra: Partial<ReviewOptions> = {},
): ReviewOptions {
  return {
    checkout: fx.checkout,
    repo: "fixture",
    base: fx.baseSha,
    head: fx.headSha,
    lenses: fx.lenses,
    piBin: PI_BIN as string,
    skillsRoot: join(fx.base, "no-shared-skills"),
    chooseModel,
    concurrency: 2,
    runId: "e2e-run",
    jobRoot: join(fx.base, "jobs"),
    artifactRoot: fx.artifactRoot,
    extraExtensions: [FAUX],
    ...extra,
  };
}

function json(path: string) {
  return JSON.parse(readFileSync(path, "utf8"));
}

const ISO_UTC = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/;

function scriptPairs(result: {
  script_steps: { op: string; script: string }[];
}) {
  return result.script_steps.map((s) => [s.op, s.script]);
}

function assertTimed(record: {
  started_at: string;
  finished_at: string;
  steps: { duration_ms: number }[];
  script_steps: { duration_ms: number }[];
}) {
  assert.match(record.started_at, ISO_UTC);
  assert.match(record.finished_at, ISO_UTC);
  assert.ok(record.started_at <= record.finished_at);
  for (const s of [...record.steps, ...record.script_steps])
    assert.ok(Number.isInteger(s.duration_ms) && s.duration_ms >= 0);
}

const LENS_SCRIPTS = {
  "review-logic-correctness": submit([
    finding("src/app.ts", 2, "Thirty retries can stall the queue."),
  ]),
  "review-retries": submit([]),
  "review-unit-tests": submit([
    finding("src/app.test.ts", 1, "The assertion compares retries to itself."),
  ]),
  cursor_review: submit([]),
};

async function fullRun(fx: Fixture, calls: string[] = []) {
  mkdirSync(join(fx.base, "no-shared-skills"), { recursive: true });
  return runReview(
    options(
      fx,
      fauxModels(
        fx,
        { ...LENS_SCRIPTS, ...backHalf(fx, [true, false]) },
        calls,
      ),
      { artifactsOut: join(fx.base, "stored") },
    ),
  );
}

test("a full run writes today's artifact tree, and merge_findings.py accepts the lens files", async () => {
  const fx = fixtureRepo();
  const result = await fullRun(fx);
  const a = fx.artifactDir;

  for (const name of [
    "pr.diff",
    "changed_lines.json",
    "reviewable_files.txt",
    "generated_files.txt",
    "review_sets.json",
    "selected_skills_merged.json",
    "graded/surviving_findings.json",
    "graded/filtered_findings.json",
    "dedup/surviving_findings.json",
    "grading/verdicts/0.json",
    "grading/surviving_findings.json",
    "grading/filtered_findings.json",
    "conflict/surviving_findings.json",
    "conflict/filtered_findings.json",
    "conflict/metrics.json",
    "summaries/summaries.json",
    "engine/run.json",
  ]) {
    assert.ok(existsSync(join(a, name)), `${name} written`);
  }
  assert.deepEqual(readdirSync(join(a, "findings")).sort(), [
    "cursor_review.json",
    "review-logic-correctness.json",
    "review-retries.json",
    "review-unit-tests.json",
  ]);
  for (const file of readdirSync(join(a, "findings"))) {
    assert.deepEqual(validateFindingsFile(json(join(a, "findings", file))), []);
  }

  const graded = json(join(a, "graded/surviving_findings.json")).findings;
  assert.equal(
    graded.length,
    2,
    "merge_findings.py kept both in-diff findings",
  );
  for (const f of graded) assert.equal(f.engine_trace.run_id, "e2e-run");

  const surviving = json(join(a, "conflict/surviving_findings.json")).findings;
  assert.equal(surviving.length, 1);
  assert.equal(
    json(join(fx.base, "stored/conflict/surviving_findings.json")).findings
      .length,
    1,
    "the tree is copied to --artifacts",
  );
  assert.equal(result.artifact_dir, a);
  assert.equal(result.checkout_copy, join(fx.checkout, fx.alias));
  assert.deepEqual(
    json(join(fx.checkout, fx.alias, "conflict/surviving_findings.json")),
    json(join(a, "conflict/surviving_findings.json")),
    "the finished tree is copied where the corpus scorer reads it",
  );

  const [pool] = result.pools;
  assert.equal(pool.subject, "all");
  assert.equal(pool.outcome, "changes_needed");
  assert.deepEqual(pool.decisions.map((d) => [d.keep, d.reason]).sort(), [
    [false, "grader_reason: Not grounded."],
    [true, "Grounded."],
  ]);
  assert.equal(result.approval.approve, false);
  assert.deepEqual(result.failed_lenses, []);
  assert.deepEqual(result.steps.map((s) => [s.kind, s.status]).sort(), [
    ["conflict", "ok"],
    ["dedup", "ok"],
    ["grade", "ok"],
    ["grade", "ok"],
    ["lens", "ok"],
    ["lens", "ok"],
    ["lens", "ok"],
    ["lens", "ok"],
  ]);
  for (const step of result.steps) {
    assert.equal(step.model, "faux/faux-1");
    assert.match(step.prompt_hash, /^sha256:[0-9a-f]{64}$/);
  }

  const record = json(join(a, "engine/run.json"));
  assertTimed(record);
  assert.deepEqual(
    record.script_steps.map((s: { op: string; script: string }) => [
      s.op,
      s.script,
    ]),
    [
      ["resolve_target_id", "resolve_target_id"],
      ["checkout_sha", "checkout_sha"],
      ["fetch_sha_metadata", "fetch_sha_metadata"],
      ["filter_generated_files", "filter_generated_files"],
      ["restore_trusted_skills", "restore_trusted_skills"],
      ["compute_review_sets", "compute_review_sets"],
      ["merge_findings", "merge_findings"],
      ["collect_summaries", "collect_summaries"],
      ["write_dedup_findings", "apply_filter_decisions"],
      ["prepare_grading_inputs", "prepare_grading_inputs"],
      ["merge_grading_verdicts", "merge_grading_verdicts"],
      ["write_conflict_findings", "apply_filter_decisions"],
      ["compute_conflict_metrics", "compute_conflict_metrics"],
    ],
  );
  assert.ok(
    record.script_steps.every((s: { status: string }) => s.status === "ok"),
  );
  const { target_id } = record.script_steps[0].output;
  assert.ok(a.endsWith(`_${target_id}`), "output is the script's summary");
  assert.deepEqual(record.script_steps, result.script_steps);
});

test("the dedup step's decisions file suppresses a finding through apply_filter_decisions.py", async () => {
  const fx = fixtureRepo();
  await fullRun(fx);
  const a = fx.artifactDir;
  // merge_findings gives every finding a new id, so the decision names them
  // when the dedup step starts.
  let kept = "";
  let dup = "";
  const scripts = {
    ...backHalf(fx, [true]),
    get apply_dedup_filter() {
      [kept, dup] = json(
        join(a, "graded/surviving_findings.json"),
      ).findings.map((f: { id: string }) => f.id);
      return decide(fx, "dedup", {
        suppressed: [
          { id: dup, dedup_reason: "Same issue.", dedup_canonical_id: kept },
        ],
      });
    },
  };
  const result = await runReview(
    options(fx, fauxModels(fx, scripts, []), {
      lenses: undefined,
      findingsFrom: join(fx.base, "stored"),
    }),
  );

  assert.equal(result.status, "ok");
  const ids = (path: string) =>
    json(join(a, path)).findings.map((f: { id: string }) => f.id);
  assert.deepEqual(ids("dedup/surviving_findings.json"), [kept]);
  const [filtered] = json(join(a, "dedup/filtered_findings.json")).findings;
  assert.equal(filtered.id, dup);
  assert.equal(filtered.grading_outcome, "filtered_dedup");
  assert.equal(filtered.dedup_canonical_id, kept);
  assert.deepEqual(ids("conflict/surviving_findings.json"), [kept]);
});

test("a back-half replay keeps the stored run's failed lenses and withholds approval", async () => {
  const fx = fixtureRepo();
  await fullRun(fx);
  const stored = join(fx.base, "stored");
  const run = json(join(stored, "engine/run.json"));
  run.failed_lenses = ["review-unit-tests"];
  write(join(stored, "engine/run.json"), JSON.stringify(run));

  const result = await runReview(
    options(fx, fauxModels(fx, backHalf(fx, [false, false]), []), {
      lenses: undefined,
      findingsFrom: stored,
    }),
  );

  assert.deepEqual(result.failed_lenses, ["review-unit-tests"]);
  assert.equal(result.approval.approve, false);
});

test("back-half-only mode reviews a stored findings folder with no lens calls", async () => {
  const fx = fixtureRepo();
  await fullRun(fx);
  const stored = join(fx.base, "stored");
  write(join(stored, "pools/old/review.json"), "{}");

  const calls: string[] = [];
  const result = await runReview(
    options(fx, fauxModels(fx, backHalf(fx, [true, true]), calls), {
      lenses: undefined,
      findingsFrom: stored,
    }),
  );

  assert.equal(result.plan, "back-half");
  assert.ok(
    calls.every((id) => !(id in LENS_SCRIPTS)),
    `no lens ran: ${calls}`,
  );
  assert.equal(
    json(join(fx.artifactDir, "conflict/surviving_findings.json")).findings
      .length,
    2,
  );
  assert.equal(result.pools[0].outcome, "changes_needed");
  assert.ok(
    !existsSync(join(fx.artifactDir, "pools")),
    "a stored run's pool reviews are not carried over",
  );
});

test("the four-reader plan files each finding under the skill it names", async () => {
  const fx = fixtureRepo();
  mkdirSync(join(fx.base, "no-shared-skills"), { recursive: true });
  const scripts = {
    "review-logic-correctness": submit([]),
    cursor_review: submit([]),
    "reader-tests": submit([
      finding("src/app.test.ts", 1, "The assertion cannot fail.", {
        source_skill: "review-unit-tests",
      }),
    ]),
    "reader-rules": [
      [
        {
          name: "submit_findings",
          args: {
            files_read: [],
            findings: [
              finding("src/app.ts", 2, "Literal retry count.", {
                source_skill: "not-in-the-index",
              }),
            ],
          },
        },
      ],
      ...submit([
        finding("src/app.ts", 2, "Literal retry count.", {
          source_skill: "review-retries",
        }),
      ]),
    ] as Turn[],
    ...backHalf(fx, [true, true]),
  };
  const result = await runReview(
    options(fx, fauxModels(fx, scripts, []), { plan: "readers" }),
  );
  const a = fx.artifactDir;

  assert.deepEqual(readdirSync(join(a, "findings")).sort(), [
    "cursor_review.json",
    "review-logic-correctness.json",
    "review-retries.json",
    "review-unit-tests.json",
  ]);
  const tests = json(join(a, "findings/review-unit-tests.json"));
  assert.equal(tests.skill_id, "review-unit-tests");
  assert.equal(tests.engine_trace.lens, "reader-tests");
  assert.equal(tests.findings[0].source_skill, "review-unit-tests");
  assert.equal(
    json(join(a, "findings/review-retries.json")).engine_trace.lens,
    "reader-rules",
  );
  const rulesTurns = readFileSync(
    join(fx.base, "faux/reader-rules.capture.jsonl"),
    "utf8",
  )
    .trim()
    .split("\n");
  assert.equal(rulesTurns.length, 2);
  assert.match(rulesTurns[1], /must name a skill from the index/);

  const index = readFileSync(join(a, "readers/reader-tests/SKILL.md"), "utf8");
  assert.match(index, /`\.claude\/skills\/review-unit-tests\/SKILL\.md`/);
  assert.match(index, /Every behavior change has a unit test that can fail\./);
  assert.doesNotMatch(index, /review-retries/);

  const graded = json(join(a, "graded/surviving_findings.json")).findings;
  assert.deepEqual(graded.map((f: { skill_id: string }) => f.skill_id).sort(), [
    "review-retries",
    "review-unit-tests",
  ]);
  assert.equal(
    result.steps.filter((s) => s.kind === "lens").length,
    4,
    "logic lens, breadth pass, tests reader, rules reader",
  );
});

test("the readers4 plan asks breaks-users-or-data twice and files those findings under each reader", async () => {
  const fx = fixtureRepo();
  mkdirSync(join(fx.base, "no-shared-skills"), { recursive: true });
  const scripts = {
    "reader-breaks-a": submit([
      finding("src/app.ts", 2, "Thirty retries can stall the queue."),
    ]),
    "reader-breaks-b": submit([]),
    "reader-tests": submit([]),
    "reader-rules": submit([]),
    ...backHalf(fx, [true]),
  };
  const result = await runReview(
    options(fx, fauxModels(fx, scripts, []), { plan: "readers4" }),
  );
  const a = fx.artifactDir;

  assert.deepEqual(readdirSync(join(a, "findings")).sort(), [
    "reader-breaks-a.json",
    "reader-breaks-b.json",
  ]);
  assert.deepEqual(
    json(join(a, "graded/surviving_findings.json")).findings.map(
      (f: { skill_id: string }) => f.skill_id,
    ),
    ["reader-breaks-a"],
  );
  assert.deepEqual(
    result.steps
      .filter((s) => s.kind === "lens")
      .map((s) => s.step)
      .sort(),
    ["reader-breaks-a", "reader-breaks-b", "reader-rules", "reader-tests"],
  );
  assert.equal(result.plan, "readers4");
});

test("readers-cards: the rules skill is cut once, the rules reader reads its cards, and each finding names its card", async () => {
  const fx = fixtureRepo();
  mkdirSync(join(fx.base, "no-shared-skills"), { recursive: true });
  const retries = fx.lenses.find(
    (l) => l.id === "review-retries",
  ) as SkillEntry;
  const key = cardsKey(
    retries,
    readFileSync(join(fx.checkout, retries.path), "utf8"),
  );
  const cardsOut = join(fx.alias, "cards/raw", `${key}.json`);
  const card = (source: string) => ({
    name: "Write",
    args: {
      file_path: cardsOut,
      content: JSON.stringify({
        cards: [
          {
            id: "no-literal-retries",
            rule: "Retry counts come from config, never literals.",
            source,
          },
        ],
      }),
    },
  });
  const ruleCard = "review-retries:no-literal-retries";
  const scripts = {
    "cards-review-retries": [
      [card(`${retries.path}#Nowhere`)],
      [card(`${retries.path}#review-retries`)],
      { text: "Done." },
    ] as Turn[],
    "reader-breaks-a": submit([]),
    "reader-breaks-b": submit([]),
    "reader-tests": submit([]),
    "reader-rules": submit([
      finding("src/app.ts", 2, "Literal retry count.", {
        source_skill: "review-retries",
        rule_card: ruleCard,
      }),
    ]),
    ...backHalf(fx, [true]),
  };
  const calls: string[] = [];
  const result = await runReview(
    options(fx, fauxModels(fx, scripts, calls), {
      plan: "readers4",
      variant: {
        name: "readers-cards",
        config: resolveVariant("readers-cards"),
      },
    }),
  );
  const a = fx.artifactDir;

  const cutTurns = readFileSync(
    join(fx.base, "faux/cards-review-retries.capture.jsonl"),
    "utf8",
  )
    .trim()
    .split("\n");
  assert.equal(cutTurns.length, 3);
  assert.match(cutTurns[1], /\\"Nowhere\\" is not a heading in the skill/);
  const set = json(join(a, "cards", `${key}.json`));
  assert.deepEqual(set.cards, [
    {
      id: ruleCard,
      rule: "Retry counts come from config, never literals.",
      source: `${retries.path}#review-retries`,
      paths: [],
      owner: "",
    },
  ]);
  assert.equal(set.engine_trace.lens, "cards-review-retries");

  const index = readFileSync(join(a, "readers/reader-rules/SKILL.md"), "utf8");
  assert.match(
    index,
    /- `review-retries:no-literal-retries`: Retry counts come from config/,
  );
  const filed = json(join(a, "findings/review-retries.json"));
  assert.equal(filed.findings[0].rule_card, ruleCard);
  assert.equal(filed.engine_trace.lens, "reader-rules");
  const [graded] = json(join(a, "graded/surviving_findings.json")).findings;
  assert.equal(graded.rule_card, ruleCard, "merge_findings.py keeps rule_card");
  assert.equal(graded.source_skill, "review-retries");

  const cut = result.steps.filter((s) => s.kind === "cards");
  assert.deepEqual(
    cut.map((s) => [s.step, s.status, s.thinking]),
    [["cards-review-retries", "ok", "low"]],
  );
  const record = json(join(a, "engine/run.json"));
  assert.equal(record.variant, "readers-cards");
  assert.equal(record.variant_config.rule_cards, true);
  assert.deepEqual(record.rule_cards, [
    {
      skill_id: "review-retries",
      file: `cards/${key}.json`,
      cards: 1,
      cached: false,
    },
  ]);
  assert.ok(
    record.steps.some(
      (s: StepRecord) => s.kind === "cards" && s.usage.cache_write > 0,
    ),
    "the cut's tokens are recorded as its own step",
  );

  const again: string[] = [];
  const second = await runReview(
    options(fx, fauxModels(fx, scripts, again), {
      plan: "readers4",
      variant: {
        name: "readers-cards",
        config: resolveVariant("readers-cards"),
      },
    }),
  );
  assert.ok(
    !again.includes("cards-review-retries"),
    "the cached cards are reused",
  );
  assert.deepEqual(second.rule_cards, [
    {
      skill_id: "review-retries",
      file: `cards/${key}.json`,
      cards: 1,
      cached: true,
    },
  ]);
});

test("a cut card file that no longer validates fails the review loudly", async () => {
  const fx = fixtureRepo();
  mkdirSync(join(fx.base, "no-shared-skills"), { recursive: true });
  const retries = fx.lenses.find(
    (l) => l.id === "review-retries",
  ) as SkillEntry;
  const key = cardsKey(
    retries,
    readFileSync(join(fx.checkout, retries.path), "utf8"),
  );
  write(
    join(fx.artifactDir, "cards", `${key}.json`),
    JSON.stringify({ skill_id: "review-retries", cards: [{ id: "x" }] }),
  );
  await assert.rejects(
    runReview(
      options(fx, fauxModels(fx, {}, []), {
        plan: "readers4",
        variant: {
          name: "readers-cards",
          config: resolveVariant("readers-cards"),
        },
      }),
    ),
    /Cards rejected:[\s\S]*cards\/[0-9a-f]{64}\.json: skill_path: must be a non-empty string/,
  );
  assert.equal(json(join(fx.artifactDir, "engine/run.json")).status, "failed");
});

test("a failed lens withholds approval even when nothing survives", async () => {
  const fx = fixtureRepo();
  mkdirSync(join(fx.base, "no-shared-skills"), { recursive: true });
  const result = await runReview(
    options(
      fx,
      fauxModels(
        fx,
        {
          "review-logic-correctness": submit([]),
          "review-retries": [],
          "review-unit-tests": submit([]),
          cursor_review: submit([]),
        },
        [],
      ),
    ),
  );

  assert.deepEqual(result.failed_lenses, ["review-retries"]);
  assert.ok(!existsSync(join(fx.artifactDir, "findings/review-retries.json")));
  assert.equal(result.pools[0].outcome, "pass");
  assert.deepEqual(result.approval, {
    approve: false,
    reasons: ["lens failed: review-retries"],
  });
  assert.deepEqual(
    json(join(fx.artifactDir, "conflict/surviving_findings.json")).findings,
    [],
  );
  assert.deepEqual(scriptPairs(result).slice(6), [
    ["merge_findings", "merge_findings"],
    ["collect_summaries", "collect_summaries"],
    ["skip_dedup_filter", "pass_through_empty_findings"],
    ["prepare_grading_inputs", "prepare_grading_inputs"],
    ["merge_grading_verdicts", "merge_grading_verdicts"],
    ["skip_resolve_conflicts", "pass_through_empty_findings"],
    ["compute_conflict_metrics", "compute_conflict_metrics"],
  ]);
});

const REFUSAL =
  "This request was blocked as it seems to violate Anthropic's Terms of Service restrictions on reverse engineering or duplicating model outputs.";

function refusingOnce(
  scripts: Record<string, Turn[]>,
  lens: string,
  after: Turn[],
): Record<string, Turn[]> {
  let attempts = 0;
  return new Proxy(scripts, {
    get: (target, key) =>
      key === lens && attempts++ > 0 ? after : target[key as string],
  });
}

test("a refused lens runs once more, and the review keeps one record of it", async () => {
  const fx = fixtureRepo();
  mkdirSync(join(fx.base, "no-shared-skills"), { recursive: true });
  const calls: string[] = [];
  const scripts = refusingOnce(
    {
      "review-logic-correctness": submit([]),
      "review-retries": [{ error: REFUSAL }],
      "review-unit-tests": submit([]),
      cursor_review: submit([]),
      ...backHalf(fx, [true]),
    },
    "review-retries",
    submit([finding("src/app.ts", 2, "The retry loop never stops.")]),
  );
  const result = await runReview(options(fx, fauxModels(fx, scripts, calls)));

  assert.equal(calls.filter((id) => id === "review-retries").length, 2);
  assert.deepEqual(result.failed_lenses, []);
  assert.equal(
    json(join(fx.artifactDir, "findings/review-retries.json")).findings.length,
    1,
  );
  const steps = json(join(fx.artifactDir, "engine/run.json")).steps.filter(
    (s: { step: string }) => s.step === "review-retries",
  );
  assert.equal(steps.length, 1);
  assert.equal(steps[0].status, "ok");
  assert.match(steps[0].retried_after, /request was blocked/);
  assert.ok(Number.isInteger(steps[0].duration_ms) && steps[0].duration_ms > 0);
});

test("a lens refused twice fails, and other lens failures are not rerun", async () => {
  const fx = fixtureRepo();
  mkdirSync(join(fx.base, "no-shared-skills"), { recursive: true });
  const calls: string[] = [];
  const result = await runReview(
    options(
      fx,
      fauxModels(
        fx,
        {
          "review-logic-correctness": [{ error: REFUSAL }],
          "review-retries": [],
          "review-unit-tests": submit([]),
          cursor_review: submit([]),
        },
        calls,
      ),
    ),
  );

  assert.equal(
    calls.filter((id) => id === "review-logic-correctness").length,
    2,
  );
  assert.equal(calls.filter((id) => id === "review-retries").length, 1);
  assert.deepEqual(result.failed_lenses.sort(), [
    "review-logic-correctness",
    "review-retries",
  ]);
});

test("a brief pool reviews its skills' findings, and the worst lane decides approval", async () => {
  const fx = fixtureRepo();
  mkdirSync(join(fx.base, "no-shared-skills"), { recursive: true });
  const review = join(fx.artifactDir, "pools/tests/review.json");
  const reviewAlias = join(fx.alias, "pools/tests/review.json");
  const scripts = {
    ...LENS_SCRIPTS,
    ...backHalf(fx, [true]),
    "pool-tests": [
      [
        {
          name: "Write",
          args: {
            file_path: reviewAlias,
            content: JSON.stringify({
              outcome: "needs_sme",
              why: "The test owner should confirm.",
              decisions: [
                { idx: 0, keep: true, reason: "The test cannot fail." },
              ],
            }),
          },
        },
      ],
      { text: "Done." },
    ] as Turn[],
  };
  const result = await runReview(
    options(fx, fauxModels(fx, scripts, []), {
      pools: [
        {
          subject: "tests",
          skills: ["review-unit-tests"],
          brief: "# Tests lane\n\nIs the change proven by its tests?\n",
        },
      ],
    }),
  );
  const a = fx.artifactDir;

  assert.deepEqual(
    json(join(a, "graded/surviving_findings.json")).findings.map(
      (f: { skill_id: string }) => f.skill_id,
    ),
    ["review-logic-correctness"],
  );
  const pooled = json(join(a, "pools/tests/findings.json")).findings;
  assert.deepEqual(
    pooled.map((f: { idx: number; skill_id: string }) => [f.idx, f.skill_id]),
    [[0, "review-unit-tests"]],
  );
  const surviving = json(join(a, "conflict/surviving_findings.json")).findings;
  assert.deepEqual(
    surviving.map((f: { skill_id: string; pool?: string }) => [
      f.skill_id,
      f.pool,
    ]),
    [
      ["review-logic-correctness", undefined],
      ["review-unit-tests", "tests"],
    ],
  );
  assert.deepEqual(
    result.pools.map((p) => [p.subject, p.outcome]),
    [
      ["all", "changes_needed"],
      ["tests", "needs_sme"],
    ],
  );
  assert.deepEqual(result.approval.reasons, [
    "all: changes_needed",
    "tests: needs_sme",
  ]);
  const prompt = readFileSync(
    join(fx.base, "faux/pool-tests.capture.jsonl"),
    "utf8",
  );
  assert.match(prompt, /Is the change proven by its tests\?/);
  assert.match(prompt, /pools\/tests\/findings\.json/);
});

test("council-sol verifies graded findings not raised by OpenAI beside the grader, and records verdicts without changing the outcome", async () => {
  const fx = fixtureRepo();
  await fullRun(fx);
  const stored = join(fx.base, "stored");
  const sol = join(stored, "findings/review-unit-tests.json");
  const file = json(sol);
  file.engine_trace.model = "openai/gpt-6.2-sol";
  for (const f of file.findings) f.engine_trace.model = "openai/gpt-6.2-sol";
  writeFileSync(sol, JSON.stringify(file));

  const scripts = {
    ...backHalf(fx, [true, false]),
    "verify_finding-0": verifierRejects(fx, 0),
  };
  const calls: string[] = [];
  const config = resolveVariant("council-sol");
  const result = await runReview(
    options(fx, fauxModels(fx, scripts, calls), {
      lenses: undefined,
      findingsFrom: stored,
      variant: { name: "council-sol", config },
    }),
  );
  const a = fx.artifactDir;

  assert.deepEqual(
    calls.filter((id) => id.startsWith("verify_")),
    ["verify_finding-0"],
    "the finding raised on Sol is not verified",
  );
  const graded = json(join(a, "dedup/surviving_findings.json")).findings;
  assert.deepEqual(
    graded.map((f: { skill_id: string }) => f.skill_id),
    ["review-logic-correctness", "review-unit-tests"],
  );
  const surviving = json(join(a, "conflict/surviving_findings.json")).findings;
  assert.deepEqual(
    surviving.map((f: { id: string }) => f.id),
    [graded[0].id],
    "the grader alone decides what survives",
  );
  assert.equal(result.pools[0].outcome, "changes_needed");

  const record = json(join(a, "engine/run.json"));
  assert.equal(record.variant, "council-sol");
  assert.deepEqual(record.variant_config, config);
  assert.equal(
    record.variant_config.steps.cursor_review.model,
    "openai/gpt-6.2-sol",
  );
  assert.equal(record.verdicts.length, 1);
  const [v] = record.verdicts;
  assert.equal(v.finding, graded[0].id);
  assert.deepEqual(v.grader, { keep: true });
  assert.equal(v.verifier.keep, false);
  assert.equal(v.verifier.model, "faux/faux-1");
  assert.equal(v.verifier.reason, "The queue has a cap.");
  assert.equal(v.verifier.engine_trace.lens, "verify_finding-0");
  assert.equal(v.verifier.engine_trace.run_id, "e2e-run");
  assert.match(v.verifier.engine_trace.prompt_hash, /^sha256:/);
  assert.equal(v.raised_by, "faux/faux-1");
  assert.deepEqual(
    json(join(a, "verify/verdicts.json")).verdicts,
    record.verdicts,
  );

  const step = result.steps.find((s) => s.step === "verify_finding-0");
  assert.equal(step?.kind, "verify");
  assert.equal(step?.status, "ok");
  const grade = result.steps.find((s) => s.step === "grade_finding-0");
  const prompt = readFileSync(
    join(fx.base, "faux/verify_finding-0.capture.jsonl"),
    "utf8",
  );
  assert.match(prompt, /verify\/verdicts\/0\.json/);
  assert.doesNotMatch(prompt, /grading\/verdicts\/0\.json/);
  assert.notEqual(step?.prompt_hash, grade?.prompt_hash);
});

test("council-sol still verifies a finding whose raiser it cannot read, and the review succeeds", async () => {
  const fx = fixtureRepo();
  await fullRun(fx);
  const stored = join(fx.base, "stored");
  const [first] = json(join(stored, "graded/surviving_findings.json")).findings;
  const lensFile = join(
    stored,
    "findings",
    `${findingsStem(first.skill_id)}.json`,
  );
  const { engine_trace: _, ...untraced } = json(lensFile);
  writeFileSync(lensFile, JSON.stringify(untraced));
  const scripts = {
    ...backHalf(fx, [true, false]),
    "verify_finding-0": verifierRejects(fx, 0),
    "verify_finding-1": verifierRejects(fx, 1),
  };
  const result = await runReview(
    options(fx, fauxModels(fx, scripts, []), {
      lenses: undefined,
      findingsFrom: stored,
      variant: { name: "council-sol", config: resolveVariant("council-sol") },
    }),
  );
  assert.equal(result.status, "ok");
  assert.deepEqual(
    result.verdicts?.map((v) => v.raised_by),
    ["unknown", "faux/faux-1"],
  );
});

test("a verdict file that is not JSON, or is null, fails only its verify step", async () => {
  const fx = fixtureRepo();
  await fullRun(fx);
  const stored = join(fx.base, "stored");
  const scripts = {
    ...backHalf(fx, [true, false]),
    "verify_finding-0": verifierWrites(fx, 0, "{not json"),
    "verify_finding-1": verifierWrites(fx, 1, "null"),
  };
  const result = await runReview(
    options(fx, fauxModels(fx, scripts, []), {
      lenses: undefined,
      findingsFrom: stored,
      variant: { name: "council-sol", config: resolveVariant("council-sol") },
    }),
  );
  assert.equal(result.status, "ok");
  assert.deepEqual(result.verdicts, []);
  for (const step of ["verify_finding-0", "verify_finding-1"])
    assert.equal(result.steps.find((s) => s.step === step)?.status, "failed");
});

function verifierWrites(fx: Fixture, idx: number, content: string): Turn[] {
  return [
    [
      {
        name: "Write",
        args: {
          file_path: join(fx.alias, `verify/verdicts/${idx}.json`),
          content,
        },
      },
    ],
    { text: "Done." },
  ];
}

function verifierRejects(fx: Fixture, idx: number): Turn[] {
  return [
    [
      {
        name: "Write",
        args: {
          file_path: join(fx.alias, `verify/verdicts/${idx}.json`),
          content: JSON.stringify({
            idx,
            accept: false,
            grader_reason: "The queue has a cap.",
          }),
        },
      },
    ],
    { text: "Done." },
  ];
}

function fakeDecisions(
  pick: string[],
  seen: DecisionRequest[],
): DecisionClient {
  return async (request, trace) => {
    seen.push(request);
    const answers = Object.fromEntries(
      Object.entries(request.questions).map(([id, q]) => [
        id,
        {
          type: "noul" as const,
          probability: pick.some((name) => q.instructions.includes(name))
            ? 0.9
            : 0.1,
        },
      ]),
    );
    return {
      answers,
      inputTokens: 120,
      latencyMs: 5,
      engine_trace: {
        ...trace,
        model: "google/gemini-decision-1",
        prompt_hash: `sha256:${"0".repeat(64)}`,
      },
    };
  };
}

function sumOf(steps: StepRecord[], key: "input" | "cache_write" | "output") {
  return steps.reduce((sum, s) => sum + s.usage[key], 0);
}

test("with no lens file, the run picks skills by trigger and by the decision model, runs them, and records cost per step", async () => {
  const fx = fixtureRepo(".agents/skills");
  mkdirSync(join(fx.base, "no-shared-skills"), { recursive: true });
  const seen: DecisionRequest[] = [];
  const calls: string[] = [];
  const result = await runReview(
    options(
      fx,
      fauxModels(
        fx,
        {
          "review-logic-correctness": submit([
            finding("src/app.ts", 2, "Thirty retries can stall the queue."),
          ]),
          "review-unit-tests": submit([]),
          cursor_review: submit([]),
          ...backHalf(fx, [true]),
        },
        calls,
      ),
      {
        lenses: undefined,
        decide: fakeDecisions(["review-unit-tests"], seen),
      },
    ),
  );
  const a = fx.artifactDir;

  const merged = json(join(a, "selected_skills_merged.json")).merged_skills;
  assert.deepEqual(merged.map((s: { id: string }) => s.id).sort(), [
    "review-logic-correctness",
    "review-unit-tests",
  ]);
  const reasons = Object.fromEntries(
    merged.map((s: { id: string; triggered_by: string[] }) => [
      s.id,
      s.triggered_by.join(" "),
    ]),
  );
  assert.match(
    reasons["review-unit-tests"],
    /^dynamic_selected: gemini-decision-1/,
  );
  assert.doesNotMatch(reasons["review-logic-correctness"], /dynamic_selected/);
  assert.equal(seen.length, 1);
  assert.match(seen[0].input[0].text, /export const retries = 30;/);
  assert.equal(Object.keys(seen[0].questions).length, 3);
  assert.deepEqual(
    calls
      .filter(
        (id) =>
          !id.startsWith("grade_") &&
          id !== "apply_dedup_filter" &&
          id !== "resolve_conflicts",
      )
      .sort(),
    ["cursor_review", "review-logic-correctness", "review-unit-tests"],
  );

  const pick = result.steps.find((s) => s.kind === "pick");
  assert.ok(pick !== undefined);
  assert.equal(pick.model, "google/gemini-decision-1");
  assert.equal(pick.usage.input, 120);
  assert.equal(pick.usage.usd, null);
  assert.equal(pick.engine_traces?.[0].lens, "skill_picker");
  assert.deepEqual(pick.outputs, {
    selected_count: json(join(a, "selected_context_skills.json")).skills.length,
  });
  assert.equal(
    json(join(a, "engine/operations.json")).operations.select_context_skills
      .selected_count,
    pick.outputs?.selected_count,
  );

  for (const step of result.steps.filter((s) => s.kind !== "pick")) {
    assert.equal(step.thinking, step.kind === "lens" ? "high" : "medium");
    assert.ok(step.usage.cache_write > 0, `${step.step} wrote to the cache`);
    assert.equal(step.usage.usd, 0, "faux prices every call at zero");
  }
  const record = json(join(a, "engine/run.json"));
  assert.equal(record.status, "ok");
  assert.deepEqual(record.cost, result.cost);
  assert.equal(result.cost.input, sumOf(result.steps, "input"));
  assert.equal(result.cost.cache_write, sumOf(result.steps, "cache_write"));
  assert.equal(result.cost.output, sumOf(result.steps, "output"));
  assert.deepEqual(result.cost.unpriced_steps, ["select_context_skills"]);
  assert.deepEqual(scriptPairs(result).slice(4, 8), [
    ["restore_trusted_skills", "restore_trusted_skills"],
    ["discover_skills", "discover_skills"],
    ["build_skill_catalog", "build_skill_catalog"],
    ["merge_skill_selections", "merge_skill_selections"],
  ]);
});

test("FAIRE_REVIEW_SKILL_PICKER=haiku picks skills with a pi step that writes today's selection file", async () => {
  const fx = fixtureRepo(".agents/skills");
  mkdirSync(join(fx.base, "no-shared-skills"), { recursive: true });
  const retries = realpathSync(
    join(fx.checkout, ".agents/skills/review-retries/SKILL.md"),
  );
  const result = await runReview(
    options(
      fx,
      fauxModels(
        fx,
        {
          select_context_skills: [
            [
              {
                name: "Write",
                args: {
                  file_path: join(fx.alias, "selected_context_skills.json"),
                  content: JSON.stringify({
                    skills: [
                      {
                        id: "review-retries",
                        path: retries,
                        review_model: null,
                        review_model_params: null,
                        triggered_by: ["dynamic_selected: retry literal"],
                      },
                    ],
                  }),
                },
              },
            ],
            { text: '{"selected_count": 1}' },
          ],
          "review-logic-correctness": submit([]),
          "review-retries": submit([]),
          cursor_review: submit([]),
        },
        [],
      ),
      { lenses: undefined, skillPicker: "haiku" },
    ),
  );

  assert.deepEqual(
    json(join(fx.artifactDir, "selected_skills_merged.json"))
      .merged_skills.map((s: { id: string }) => s.id)
      .sort(),
    ["review-logic-correctness", "review-retries"],
  );
  const pick = result.steps.find((s) => s.kind === "pick");
  assert.equal(pick?.status, "ok");
  assert.equal(pick?.thinking, "medium");
  assert.ok((pick?.usage.cache_write ?? 0) > 0);
  assert.equal(result.cost.unpriced_steps.length, 0);
  assert.equal(result.approval.approve, true);
});

const readThenHang: Turn[] = [
  [{ name: "Read", args: { file_path: "src/app.ts" } }],
  { sleepMs: 60_000 },
];

test("a lens over its timeout fails and withholds approval, and its tokens are still counted", async () => {
  const fx = fixtureRepo();
  mkdirSync(join(fx.base, "no-shared-skills"), { recursive: true });
  const result = await runReview(
    options(
      fx,
      fauxModels(
        fx,
        {
          "review-logic-correctness": submit([]),
          "review-retries": readThenHang,
          "review-unit-tests": submit([]),
          cursor_review: submit([]),
        },
        [],
      ),
      { lensTimeoutMs: 3_000 },
    ),
  );

  assert.deepEqual(result.failed_lenses, ["review-retries"]);
  const lens = result.steps.find((s) => s.step === "review-retries");
  assert.match(lens?.error ?? "", /timed out after 3000 ms/);
  assert.ok(
    (lens?.usage.cache_write ?? 0) > 0,
    "the first turn's usage is kept",
  );
  assert.deepEqual(result.approval, {
    approve: false,
    reasons: ["lens failed: review-retries"],
  });
  assert.equal(lens?.timed_out, true);
  const operations = json(
    join(fx.artifactDir, "engine/operations.json"),
  ).operations;
  const iterations = operations.perform_reviews.iterations as {
    step: string;
    timed_out?: boolean;
  }[];
  assert.deepEqual(
    iterations.filter((it) => it.timed_out === true).map((it) => it.step),
    ["review-retries"],
  );
  assert.equal(operations.perform_reviews.timed_out, true);
  assert.equal(operations.cursor_review.timed_out, undefined);
  assert.equal(operations["engine:run"].timed_out, false);
});

test("a review over its whole-review timeout fails loudly and records the steps it paid for", async () => {
  const fx = fixtureRepo();
  mkdirSync(join(fx.base, "no-shared-skills"), { recursive: true });
  const started = Date.now();
  await assert.rejects(
    runReview(
      options(
        fx,
        fauxModels(
          fx,
          {
            "review-logic-correctness": readThenHang,
            "review-retries": readThenHang,
            "review-unit-tests": readThenHang,
            cursor_review: readThenHang,
          },
          [],
        ),
        { reviewTimeoutMs: 8_000 },
      ),
    ),
    ReviewTimedOut,
  );
  assert.ok(Date.now() - started < 30_000);
  const record = json(join(fx.artifactDir, "engine/run.json"));
  assert.equal(record.status, "failed");
  assert.match(record.error, /whole review timed out after 8000 ms/);
  assert.deepEqual(
    record.steps.map((s: StepRecord) => [s.kind, s.status]),
    Array(4).fill(["lens", "failed"]),
  );
  const stopped = record.steps.filter((s: StepRecord) =>
    /stopped: ReviewTimedOut/.test(s.error ?? ""),
  );
  assert.equal(stopped.length, 2, "two lenses were running (concurrency 2)");
  for (const step of stopped) assert.ok(step.usage.cache_write > 0);
  for (const step of record.steps) assert.equal(step.timed_out, true);
  const rows = (await postOperations(fx, record.run_id)) as Row[];
  const parent = rows.find((r) => r.operation_id === "perform_reviews");
  assert.equal(parent?.iteration_count, 3);
  assert.equal(parent?.failed_iterations, 3);
  assert.equal(parent?.success, false);
  assert.equal(parent?.data?.timed_out, true);
  const run = rows.find((r) => r.operation_id === "engine:run");
  assert.equal(run?.data?.timed_out, true);
  assert.equal(record.mode, "shadow");
  assertTimed(record);
  assert.ok(
    Date.parse(record.finished_at) - Date.parse(record.started_at) >= 8_000,
  );
  assert.deepEqual(
    record.script_steps.map((s: { op: string }) => s.op),
    [
      "resolve_target_id",
      "checkout_sha",
      "fetch_sha_metadata",
      "filter_generated_files",
      "restore_trusted_skills",
      "compute_review_sets",
    ],
  );
  assert.equal(record.cost.cache_write, sumOf(record.steps, "cache_write"));
  assert.ok(!existsSync(join(fx.checkout, fx.alias)));
});

test("the pyramid variant gives every skill lens one system prompt with the rules and the PR, the skill last, and starts the lead lens first", async () => {
  const fx = fixtureRepo();
  mkdirSync(join(fx.base, "no-shared-skills"), { recursive: true });
  const calls: string[] = [];
  const result = await runReview(
    options(
      fx,
      fauxModels(
        fx,
        { ...LENS_SCRIPTS, ...backHalf(fx, [true, false]) },
        calls,
      ),
      {
        variant: {
          name: "baseline-pyramid",
          config: resolveVariant("baseline-pyramid"),
        },
      },
    ),
  );
  type Message = { role: string; content: unknown };
  const firstCall = (id: string) => {
    const { messages } = JSON.parse(
      readFileSync(join(fx.base, "faux", `${id}.capture.jsonl`), "utf8")
        .trim()
        .split("\n")[0],
    ).context as { messages: Message[] };
    const text = (role: string) =>
      JSON.stringify(messages.find((m) => m.role === role)?.content ?? "");
    return { system: text("system"), user: text("user") };
  };
  const skills = fx.lenses.map((l) => l.id);
  const systems = new Set(skills.map((id) => firstCall(id).system));
  assert.equal(systems.size, 1, "every skill lens shares one system prompt");
  const [system] = systems;
  assert.ok(
    system.indexOf("# Review rules") < system.indexOf("# This pull request"),
  );
  assert.match(system, /Read the skill at: SKILL_PATH/);
  assert.match(system, /## pr_trimmed\.diff[\s\S]*export const backoff = 2;/);
  assert.ok(system.startsWith(JSON.stringify("You orchestrate").slice(0, -1)));
  for (const id of skills) {
    const prompt = firstCall(id).user;
    assert.match(prompt, /## This review/);
    assert.match(prompt, new RegExp(`SKILL_ID: \`${id}\``));
  }
  assert.doesNotMatch(
    firstCall("cursor_review").system,
    /# This pull request/,
    "the breadth pass keeps today's prompt",
  );
  assert.ok(
    calls.indexOf(skills[0]) < calls.indexOf(skills[1]),
    "the lead lens starts first",
  );
  for (const step of result.steps.filter((s) => s.kind === "lens"))
    assert.ok((step.turns ?? []).length > 0, `${step.step} records its turns`);
  assert.deepEqual(
    json(join(fx.artifactDir, "engine/run.json")).variant_config.pyramid,
    {},
  );
});

test("the bash variant offers Bash to every lens and to no back-half step", async () => {
  const fx = fixtureRepo();
  mkdirSync(join(fx.base, "no-shared-skills"), { recursive: true });
  const name = "pyramid-terra-logic-breadth-bash";
  const config = resolveVariant(name);
  await runReview(
    options(
      fx,
      fauxModels(fx, { ...LENS_SCRIPTS, ...backHalf(fx, [true, false]) }, []),
      { variant: { name, config: { ...config, steps: {} } } },
    ),
  );
  const offersBash = (id: string) =>
    JSON.stringify(
      JSON.parse(
        readFileSync(join(fx.base, "faux", `${id}.capture.jsonl`), "utf8")
          .trim()
          .split("\n")[0],
      ).context,
    ).includes('"name":"Bash"');
  const steps = readdirSync(join(fx.base, "faux"))
    .filter((f) => f.endsWith(".capture.jsonl"))
    .map((f) => f.replace(".capture.jsonl", ""));
  const lenses = [...fx.lenses.map((l) => l.id), "cursor_review"];
  for (const id of lenses) assert.ok(offersBash(id), id);
  const others = steps.filter((id) => !lenses.includes(id));
  assert.ok(others.length > 0);
  for (const id of others) assert.ok(!offersBash(id), id);
  assert.equal(
    json(join(fx.artifactDir, "engine/run.json")).variant_config.bash,
    true,
  );
});

test("pyramid options keep listed skills on today's prompt and can leave the PR files on disk", async () => {
  const fx = fixtureRepo();
  mkdirSync(join(fx.base, "no-shared-skills"), { recursive: true });
  const config = resolveVariant("baseline-pyramid-logic-control");
  await runReview(
    options(
      fx,
      fauxModels(fx, { ...LENS_SCRIPTS, ...backHalf(fx, [true, false]) }, []),
      {
        variant: {
          name: "baseline-pyramid-logic-control",
          config: {
            ...config,
            pyramid: { ...config.pyramid, inline_pr: false },
          },
        },
      },
    ),
  );
  type Message = { role: string; content: unknown };
  const system = (id: string) => {
    const { messages } = JSON.parse(
      readFileSync(join(fx.base, "faux", `${id}.capture.jsonl`), "utf8")
        .trim()
        .split("\n")[0],
    ).context as { messages: Message[] };
    return JSON.stringify(
      messages.find((m) => m.role === "system")?.content ?? "",
    );
  };
  const shared = fx.lenses
    .map((l) => l.id)
    .filter((id) => id !== "review-logic-correctness");
  assert.ok(shared.length > 0);
  for (const id of shared) {
    assert.match(system(id), /# Review rules/);
    assert.doesNotMatch(system(id), /# This pull request/);
  }
  assert.doesNotMatch(
    system("review-logic-correctness"),
    /# Review rules/,
    "the logic lens keeps today's prompt",
  );
});

// PR mode. Today's scripts that reach GitHub or PR Bot are stubbed where the
// engine runs them (pi/testing/stub_commands.py). Every other script is real.
const STUB = new URL("./testing/stub_commands.py", import.meta.url).pathname;
const STUB_PYTHON = [...DEFAULT_PYTHON, STUB];
const GITHUB_COMMANDS = [
  "checkout_pr",
  "fetch_pr_metadata",
  "reemit_same_head_review",
  "post_summary_comments",
  "post_ai_reviewer_findings",
  "score_findings_shadow",
  "post_swarm_task",
  "post_github_comments",
  "approve_pr",
  "record_review_completion",
];
const SECRET_VARS = [...GITHUB_TOKEN_VARS, "PR_BOT_API_KEY"];
const PR = 7;
const OPEN_COMMENT = {
  id: 101,
  url: "https://github.com/Faire/fixture/pull/7#discussion_r101",
  path: "src/app.ts",
  line: 2,
  body: "Thirty retries is too many.",
  author: "reviewer",
  outdated: false,
  subject_type: "line",
  is_resolved: false,
  in_reply_to_id: null,
  author_thumbs_down: false,
  blocking_eligible: true,
};

type StubCall = {
  name: string;
  args: Record<string, string>;
  github_token: boolean;
  pr_bot_key: boolean;
};

function prFixture() {
  const fx = fixtureRepo();
  const folder = `fixture_pr_${PR}`;
  return {
    ...fx,
    alias: join(".stored_answers/code-review-orchestrator", folder),
    artifactDir: join(fx.artifactRoot, folder),
  };
}

// fetch_pr_metadata.py's output for the fixture: the diff from the real
// fetch_sha_metadata.py, and one open reviewer comment.
function storedPrMetadata(
  fx: Fixture,
  state: {
    already_reviewed?: boolean;
    needs_reemission?: boolean;
    rebase_of_reviewed?: boolean;
    blocking_eligible_count?: number;
  } = {},
): string {
  const dir = join(fx.base, "pr-metadata");
  mkdirSync(dir, { recursive: true });
  const [command, ...prefix] = DEFAULT_PYTHON;
  execFileSync(
    command,
    [
      ...prefix,
      join(SCRIPTS_DIR, "fetch_sha_metadata.py"),
      ...["--commit-sha", fx.headSha, "--base-sha", fx.baseSha],
      ...["--diff-out", join(dir, "pr.diff")],
      ...["--changed-files-out", join(dir, "changed_files.txt")],
      ...["--changed-lines-out", join(dir, "changed_lines.json")],
      ...["--summary-out", join(dir, "pr_summary.json")],
      ...["--comments-out", join(dir, "pr_comments.json")],
    ],
    { cwd: fx.checkout },
  );
  const gates = {
    already_reviewed: state.already_reviewed ?? false,
    needs_reemission: state.needs_reemission ?? false,
    rebase_of_reviewed: state.rebase_of_reviewed ?? false,
    review_base_sha: fx.baseSha,
    review_base_on_old_base: false,
    review_scope_full_pr: false,
  };
  write(
    join(dir, "pr_summary.json"),
    JSON.stringify({
      ...json(join(dir, "pr_summary.json")),
      head_sha: fx.headSha,
      base_sha: fx.baseSha,
      author: "pr-author",
      ...gates,
    }),
  );
  const comment =
    state.blocking_eligible_count === 0
      ? { ...OPEN_COMMENT, blocking_eligible: false }
      : OPEN_COMMENT;
  const comments = { review_comments: [comment], issue_comments: [] };
  write(
    join(dir, "pr_comments.json"),
    JSON.stringify({
      ...comments,
      unresolved_gate: comments,
      dedup_pool: comments,
    }),
  );
  write(join(dir, "prior_summaries.json"), JSON.stringify({ summaries: [] }));
  write(join(dir, "review_base/src/app.ts"), "export const retries = 3;\n");
  write(join(dir, "pr_full.diff"), readFileSync(join(dir, "pr.diff"), "utf8"));
  write(
    join(dir, "fetch_pr_metadata.json"),
    JSON.stringify({
      ...gates,
      incremental_review: true,
      head_sha: fx.headSha,
      ...(state.blocking_eligible_count === undefined
        ? {}
        : { blocking_eligible_count: state.blocking_eligible_count }),
    }),
  );
  return dir;
}

function stubs(
  fx: Fixture,
  extra: { fail?: string[]; metadata?: string } = {},
) {
  const dir = join(fx.base, "stubs");
  mkdirSync(dir, { recursive: true });
  const log = join(dir, "log.jsonl");
  writeFileSync(log, "");
  if (extra.metadata !== undefined) {
    execFileSync("cp", ["-R", extra.metadata, join(dir, "fetch_pr_metadata")]);
    writeFileSync(
      join(dir, "fetch_pr_metadata.json"),
      readFileSync(join(extra.metadata, "fetch_pr_metadata.json")),
    );
  }
  const env: Record<string, string | undefined> = { ...process.env };
  for (const name of SECRET_VARS) delete env[name];
  return {
    env: {
      ...env,
      STUB_COMMANDS: GITHUB_COMMANDS.join(","),
      STUB_DIR: dir,
      STUB_LOG: log,
      STUB_FAIL: (extra.fail ?? []).join(","),
    },
    calls: (): StubCall[] =>
      readFileSync(log, "utf8")
        .split("\n")
        .filter(Boolean)
        .map((line) => JSON.parse(line)),
  };
}

function unresolvedTurns(fx: Fixture, comments: unknown[]): Turn[] {
  return [
    [
      {
        name: "Write",
        args: {
          file_path: join(fx.alias, "comments/unresolved_comments.json"),
          content: JSON.stringify({ comments }),
        },
      },
    ],
    { text: "Done." },
  ];
}

const UNRESOLVED = {
  comment_id: 101,
  comment_type: "review",
  url: OPEN_COMMENT.url,
  path: "src/app.ts",
  line: 2,
  author: "reviewer",
  reason: "Retries are still thirty.",
};

function prOptions(
  fx: Fixture,
  chooseModel: ChooseModel,
  extra: Partial<ReviewOptions>,
): ReviewOptions {
  mkdirSync(join(fx.base, "no-shared-skills"), { recursive: true });
  return options(fx, chooseModel, {
    base: undefined,
    head: undefined,
    pr: PR,
    python: STUB_PYTHON,
    ...extra,
  });
}

const PRODUCTION_ORDER = [
  "checkout_pr",
  "fetch_pr_metadata",
  "post_summary_comments",
  "post_ai_reviewer_findings",
  "score_findings_shadow",
  "post_github_comments",
  "approve_pr",
  "record_review_completion",
];

test("a shadow PR review runs today's front half from stored metadata, checks unresolved comments, and posts nothing", async () => {
  const fx = prFixture();
  const metadata = storedPrMetadata(fx);
  const stub = stubs(fx);
  const calls: string[] = [];
  const models = fauxModels(
    fx,
    {
      ...LENS_SCRIPTS,
      ...backHalf(fx, [true, false]),
      check_unresolved_comments: unresolvedTurns(fx, [UNRESOLVED]),
    },
    calls,
  );

  await assert.rejects(
    runReview(
      prOptions(fx, models, {
        prMetadataFrom: metadata,
        env: { ...stub.env, GH_TOKEN: "ghs_test" },
      }),
    ),
    /shadow mode must not see a GitHub token; unset GH_TOKEN/,
  );
  assert.deepEqual(calls, [], "nothing ran with a token in sight");

  write(join(fx.artifactDir, "review_base/src/stale.ts"), "old\n");
  write(join(fx.artifactDir, "pr_base/src/stale.ts"), "old\n");

  const result = await runReview(
    prOptions(fx, models, {
      prMetadataFrom: metadata,
      env: { ...stub.env, PR_BOT_API_KEY: "prbot-secret" },
    }),
  );
  const a = fx.artifactDir;

  assert.equal(result.mode, "shadow");
  assert.equal(result.review_state, "reviewed");
  assert.equal(result.artifact_dir, a);
  assert.deepEqual(stub.calls(), [], "no command that reaches GitHub ran");
  assert.deepEqual(
    json(join(a, "pr_comments.json")).unresolved_gate.review_comments,
    [OPEN_COMMENT],
  );
  assert.equal(
    json(join(a, "fetch_pr_metadata.json")).incremental_review,
    true,
  );
  assert.equal(
    readFileSync(join(a, "review_base/src/app.ts"), "utf8"),
    "export const retries = 3;\n",
    "the files from the last review are staged for the lenses",
  );
  assert.ok(existsSync(join(a, "pr_full.diff")));
  assert.ok(
    !existsSync(join(a, "review_base/src/stale.ts")) &&
      !existsSync(join(a, "pr_base")),
    "an earlier run's staged files are gone",
  );
  const lensPrompt = readFileSync(
    join(fx.base, "faux/review-logic-correctness.capture.jsonl"),
    "utf8",
  );
  assert.match(lensPrompt, /Incremental review round/);
  assert.ok(
    lensPrompt.includes(`\`${fx.baseSha}\` to head`),
    "the prompt names the review base",
  );
  for (const capture of readdirSync(join(fx.base, "faux")).filter((f) =>
    f.endsWith(".capture.jsonl"),
  )) {
    assert.doesNotMatch(
      readFileSync(join(fx.base, "faux", capture), "utf8"),
      /prbot-secret/,
    );
  }

  assert.ok(calls.includes("check_unresolved_comments"));
  assert.deepEqual(result.unresolved_comments, [UNRESOLVED]);
  assert.equal(result.approval.approve, false);
  assert.ok(
    result.approval.reasons.includes(`unresolved comment: ${OPEN_COMMENT.url}`),
  );

  const posting = json(join(a, "engine/posting.json"));
  assert.equal(posting.planned_as, "production");
  assert.deepEqual(
    posting.steps.map((s: { op: string; outcome: string }) => [
      s.op,
      s.outcome,
    ]),
    PRODUCTION_ORDER.slice(2).map((op) => [
      op === "score_findings_shadow" ? "label_finding_types" : op,
      "not_run",
    ]),
  );
  assert.ok(existsSync(join(a, "engine/operations.json")));
});

test("a production PR review fetches the PR, then posts, approves and reports in today's order", async () => {
  const fx = prFixture();
  const stub = stubs(fx, { metadata: storedPrMetadata(fx) });
  const result = await runReview(
    prOptions(
      fx,
      fauxModels(
        fx,
        {
          ...LENS_SCRIPTS,
          ...backHalf(fx, [true, false]),
          check_unresolved_comments: unresolvedTurns(fx, []),
        },
        [],
      ),
      {
        mode: "production",
        allowPosting: true,
        env: { ...stub.env, GH_TOKEN: "ghs_test", PR_BOT_API_KEY: "prbot" },
      },
    ),
  );
  const a = fx.artifactDir;
  const calls = stub.calls();

  assert.deepEqual(
    calls.map((c) => c.name),
    PRODUCTION_ORDER,
  );
  for (const call of calls)
    assert.ok(call.github_token, `${call.name} has the token`);
  const byName = Object.fromEntries(calls.map((c) => [c.name, c.args]));
  assert.equal(byName.fetch_pr_metadata["--pr-number"], String(PR));
  assert.equal(
    byName.fetch_pr_metadata["--prior-summaries-out"],
    join(a, "prior_summaries.json"),
  );
  assert.equal(byName.post_github_comments["--run-mode"], "production");
  const posted = json(
    byName.post_github_comments["--surviving-findings"],
  ).findings;
  assert.equal(posted.length, 1);
  for (const f of posted) assert.equal(f.engine_trace.run_id, "e2e-run");
  assert.equal(byName.post_ai_reviewer_findings["--run-mode"], "production");
  assert.equal(byName.post_ai_reviewer_findings["--run-id"], "e2e-run");
  assert.equal(byName.approve_pr["--failed-skills"], "0");
  assert.deepEqual(json(byName.approve_pr["--unresolved-comments"]), {
    comments: [],
  });
  const operations = json(join(a, "engine/operations.json")).operations;
  assert.equal(operations.check_unresolved_comments.engine, "pi");
  assert.equal(operations.fetch_pr_metadata.already_reviewed, false);
  assert.equal(operations.approve_pr.success, true);
  assert.ok(!("post_ai_reviewer_operations" in operations));
  assert.ok(result.posting?.steps.every((s) => s.outcome === "ok"));
  assert.deepEqual(json(join(a, "engine/run.json")).posting, result.posting);
  for (const step of result.posting?.steps ?? [])
    assert.ok(Number.isInteger(step.duration_ms) && step.duration_ms >= 0);
  assertTimed(result);
  const ops = result.script_steps.map((s) => s.op);
  assert.deepEqual(ops.slice(0, 3), [
    "resolve_target_id",
    "checkout_pr",
    "fetch_pr_metadata",
  ]);
  assert.ok(!ops.some((op) => PRODUCTION_ORDER.slice(2).includes(op)));
});

test("a script that fails is recorded in the failed run, with the mode and the scripts before it", async () => {
  const fx = prFixture();
  const stub = stubs(fx, { fail: ["fetch_pr_metadata"] });
  await assert.rejects(
    runReview(
      prOptions(fx, fauxModels(fx, {}, []), {
        mode: "production",
        allowPosting: true,
        env: { ...stub.env, GH_TOKEN: "ghs_test", PR_BOT_API_KEY: "prbot" },
      }),
    ),
    /fetch_pr_metadata\.py failed \(exit 1\)/,
  );
  const record = json(join(fx.artifactDir, "engine/run.json"));
  assert.equal(record.status, "failed");
  assert.equal(record.mode, "production");
  assertTimed(record);
  assert.deepEqual(
    record.script_steps.map((s: { op: string; status: string }) => [
      s.op,
      s.status,
    ]),
    [
      ["resolve_target_id", "ok"],
      ["checkout_pr", "ok"],
      ["fetch_pr_metadata", "failed"],
    ],
  );
  assert.match(
    record.script_steps[2].error,
    /fetch_pr_metadata failed \(stub\)/,
  );
  assert.ok(!("output" in record.script_steps[2]));
});

test("a PR that moved after checkout_pr fails before any model call or posting", async () => {
  const fx = prFixture();
  const metadata = storedPrMetadata(fx);
  const summary = join(metadata, "pr_summary.json");
  write(summary, JSON.stringify({ ...json(summary), head_sha: fx.baseSha }));
  const stub = stubs(fx, { metadata });
  const models: string[] = [];
  await assert.rejects(
    runReview(
      prOptions(fx, fauxModels(fx, {}, models), {
        mode: "production",
        allowPosting: true,
        env: { ...stub.env, GH_TOKEN: "ghs_test" },
      }),
    ),
    new RegExp(
      `the checkout is at ${fx.headSha}, but the fetched PR metadata is for head ${fx.baseSha}`,
    ),
  );
  assert.deepEqual(models, []);
  assert.deepEqual(
    stub.calls().map((c) => c.name),
    ["checkout_pr", "fetch_pr_metadata"],
  );
});

test("a shadow PR review refuses stored metadata for another head", async () => {
  const fx = prFixture();
  const metadata = storedPrMetadata(fx);
  const summary = join(metadata, "pr_summary.json");
  write(summary, JSON.stringify({ ...json(summary), head_sha: fx.baseSha }));
  const stub = stubs(fx);
  const models: string[] = [];
  await assert.rejects(
    runReview(
      prOptions(fx, fauxModels(fx, {}, models), {
        prMetadataFrom: metadata,
        env: stub.env,
      }),
    ),
    /the stored PR metadata is for head/,
  );
  assert.deepEqual(models, []);
  assertEarlyFailure(fx, /the stored PR metadata is for head/, [
    ["resolve_target_id", "ok"],
  ]);
});

// A run that fails before it knows its target folder leaves its record in a
// folder of its own under the artifact root, and nothing in the checkout.
function assertEarlyFailure(
  fx: Fixture,
  error: RegExp,
  scripts: [string, string][],
) {
  assert.deepEqual(readdirSync(fx.artifactRoot), ["failed-e2e-run"]);
  const engine = join(fx.artifactRoot, "failed-e2e-run", "engine");
  const record = json(join(engine, "run.json"));
  assert.equal(record.status, "failed");
  assert.match(record.error, error);
  assert.deepEqual(
    record.script_steps.map((s: { op: string; status: string }) => [
      s.op,
      s.status,
    ]),
    scripts,
  );
  const operations = json(join(engine, "operations.json")).operations;
  assert.deepEqual(Object.keys(operations), [
    ...scripts.map(([op]) => op),
    "engine:run",
  ]);
  assert.equal(operations["engine:run"].success, false);
  assert.match(operations["engine:run"].error, error);
  assert.ok(!existsSync(join(fx.checkout, ".stored_answers")));
}

test("a failing resolve_target_id still leaves a failed run record", async () => {
  const fx = prFixture();
  const stub = stubs(fx);
  await assert.rejects(
    runReview(
      prOptions(fx, fauxModels(fx, {}, []), {
        prMetadataFrom: storedPrMetadata(fx),
        env: {
          ...stub.env,
          STUB_COMMANDS: `${stub.env.STUB_COMMANDS},resolve_target_id`,
          STUB_FAIL: "resolve_target_id",
        },
      }),
    ),
    /resolve_target_id\.py failed/,
  );
  assertEarlyFailure(fx, /resolve_target_id failed \(stub\)/, [
    ["resolve_target_id", "failed"],
  ]);
});

test("a new run never leaves an earlier run's engine files beside its own", async () => {
  const fx = prFixture();
  for (const name of ["posting.json", "operations_skills.json", "old.json"])
    write(join(fx.artifactDir, "engine", name), "{}\n");
  // removeCheckoutCopy refuses a symlink, so the run fails right after it
  // has its artifact folder.
  execFileSync("ln", ["-s", fx.base, join(fx.checkout, ".stored_answers")]);
  await assert.rejects(
    runReview(
      prOptions(fx, fauxModels(fx, {}, []), {
        prMetadataFrom: storedPrMetadata(fx),
        env: stubs(fx).env,
      }),
    ),
    /is a symlink/,
  );
  assert.deepEqual(readdirSync(join(fx.artifactDir, "engine")).sort(), [
    "operations.json",
    "run.json",
  ]);
  assert.equal(json(join(fx.artifactDir, "engine/run.json")).status, "failed");
});

test("swarm queues the findings as a task, and posts them inline only when that fails", async () => {
  const fx = prFixture();
  const stub = stubs(fx, {
    metadata: storedPrMetadata(fx),
    fail: ["post_swarm_task"],
  });
  const result = await runReview(
    prOptions(
      fx,
      fauxModels(
        fx,
        {
          ...LENS_SCRIPTS,
          ...backHalf(fx, [true, true]),
          check_unresolved_comments: unresolvedTurns(fx, []),
        },
        [],
      ),
      {
        mode: "swarm",
        allowPosting: true,
        env: { ...stub.env, GH_TOKEN: "ghs_test" },
      },
    ),
  );
  const calls = stub.calls();
  assert.deepEqual(
    calls.map((c) => c.name),
    [
      "checkout_pr",
      "fetch_pr_metadata",
      "post_summary_comments",
      "post_ai_reviewer_findings",
      "post_swarm_task",
      "post_github_comments",
      "approve_pr",
      "record_review_completion",
    ],
  );
  const byName = Object.fromEntries(calls.map((c) => [c.name, c.args]));
  assert.equal(byName.post_ai_reviewer_findings["--run-mode"], "shadow");
  assert.equal(byName.post_github_comments["--run-mode"], "production");
  assert.equal(byName.approve_pr["--run-mode"], "swarm");
  const swarm = result.posting?.steps.find((s) => s.op === "post_swarm_task");
  assert.equal(swarm?.outcome, "failed");
});

test("a same-head PR retakes approval with no review, and a re-emission reposts with no model call", async () => {
  const same = prFixture();
  const sameStub = stubs(same, {
    metadata: storedPrMetadata(same, { already_reviewed: true }),
  });
  const sameModels: string[] = [];
  const sameResult = await runReview(
    prOptions(
      same,
      fauxModels(
        same,
        { check_unresolved_comments: unresolvedTurns(same, [UNRESOLVED]) },
        sameModels,
      ),
      {
        mode: "production",
        allowPosting: true,
        env: { ...sameStub.env, GH_TOKEN: "ghs_test" },
      },
    ),
  );
  assert.equal(sameResult.review_state, "same_head");
  assert.deepEqual(sameModels, ["check_unresolved_comments"]);
  assert.deepEqual(
    sameStub.calls().map((c) => c.name),
    [
      "checkout_pr",
      "fetch_pr_metadata",
      "approve_pr",
      "record_review_completion",
    ],
  );
  assert.deepEqual(
    json(join(same.artifactDir, "conflict/surviving_findings.json")).findings,
    [],
  );
  assert.deepEqual(sameResult.approval.reasons, [
    `unresolved comment: ${OPEN_COMMENT.url}`,
  ]);
  assert.deepEqual(scriptPairs(sameResult), [
    ["resolve_target_id", "resolve_target_id"],
    ["checkout_pr", "checkout_pr"],
    ["fetch_pr_metadata", "fetch_pr_metadata"],
    ["synthesize_same_head_findings", "synthesize_same_head_findings"],
  ]);

  const back = prFixture();
  const backStub = stubs(back, {
    metadata: storedPrMetadata(back, {
      already_reviewed: true,
      needs_reemission: true,
    }),
  });
  const backModels: string[] = [];
  const backResult = await runReview(
    prOptions(back, fauxModels(back, {}, backModels), {
      mode: "production",
      allowPosting: true,
      env: { ...backStub.env, GH_TOKEN: "ghs_test" },
    }),
  );
  assert.equal(backResult.review_state, "reemission");
  assert.deepEqual(backModels, []);
  assert.deepEqual(
    backStub.calls().map((c) => c.name),
    [
      "checkout_pr",
      "fetch_pr_metadata",
      "reemit_same_head_review",
      "record_review_completion",
    ],
  );
});

test("with no blocking-eligible comment, a same-head PR writes no unresolved comments without a model call and approves", async () => {
  const fx = prFixture();
  const stub = stubs(fx, {
    metadata: storedPrMetadata(fx, {
      already_reviewed: true,
      blocking_eligible_count: 0,
    }),
  });
  const calls: string[] = [];
  const result = await runReview(
    prOptions(fx, fauxModels(fx, {}, calls), {
      mode: "production",
      allowPosting: true,
      env: { ...stub.env, GH_TOKEN: "ghs_test" },
    }),
  );
  assert.equal(result.review_state, "same_head");
  assert.deepEqual(calls, []);
  assert.equal(result.cost.usd, 0);
  assert.deepEqual(
    json(join(fx.artifactDir, "comments/unresolved_comments.json")),
    { comments: [] },
  );
  assert.deepEqual(result.unresolved_comments, []);
  assert.deepEqual(result.approval, { approve: true, reasons: [] });
  assert.deepEqual(
    stub.calls().map((c) => c.name),
    [
      "checkout_pr",
      "fetch_pr_metadata",
      "approve_pr",
      "record_review_completion",
    ],
  );
  assert.deepEqual(scriptPairs(result), [
    ["resolve_target_id", "resolve_target_id"],
    ["checkout_pr", "checkout_pr"],
    ["fetch_pr_metadata", "fetch_pr_metadata"],
    ["synthesize_same_head_findings", "synthesize_same_head_findings"],
    ["skip_check_unresolved_comments", "write_empty_unresolved_comments"],
  ]);
  const { operations } = json(join(fx.artifactDir, "engine/operations.json"));
  assert.equal(operations.check_unresolved_comments, undefined);
  assert.equal(operations.skip_check_unresolved_comments.success, true);
  assert.equal(operations.skip_check_unresolved_comments.unresolved_count, 0);

  const open = prFixture();
  const openStub = stubs(open, {
    metadata: storedPrMetadata(open, {
      already_reviewed: true,
      blocking_eligible_count: 1,
    }),
  });
  const openCalls: string[] = [];
  const openResult = await runReview(
    prOptions(
      open,
      fauxModels(
        open,
        { check_unresolved_comments: unresolvedTurns(open, [UNRESOLVED]) },
        openCalls,
      ),
      {
        mode: "production",
        allowPosting: true,
        env: { ...openStub.env, GH_TOKEN: "ghs_test" },
      },
    ),
  );
  assert.deepEqual(openCalls, ["check_unresolved_comments"]);
  assert.deepEqual(openResult.approval.reasons, [
    `unresolved comment: ${OPEN_COMMENT.url}`,
  ]);
});

test("a rebase of the newest reviewed commit makes no model call and plans no posting", async () => {
  const fx = prFixture();
  const stub = stubs(fx);
  const calls: string[] = [];
  const result = await runReview(
    prOptions(fx, fauxModels(fx, {}, calls), {
      prMetadataFrom: storedPrMetadata(fx, { rebase_of_reviewed: true }),
      env: stub.env,
    }),
  );
  assert.equal(result.review_state, "rebase_of_reviewed");
  assert.equal(result.plan, "none");
  assert.deepEqual(calls, []);
  assert.deepEqual(stub.calls(), []);
  assert.equal(result.cost.usd, 0);
  assert.equal(result.approval.approve, false);
  assert.deepEqual(json(join(fx.artifactDir, "engine/posting.json")).steps, []);
});

// The launcher posts engine/operations.json with production's own poster.
// Run it against a stand-in PR Bot and return the rows it sent.
async function postOperations(
  fx: Fixture,
  runId: string,
): Promise<Record<string, unknown>[]> {
  const rows: Record<string, unknown>[] = [];
  const server = createServer((req, res) => {
    let body = "";
    req.on("data", (chunk) => (body += chunk));
    req.on("end", () => {
      const batch = JSON.parse(body).rows as Record<string, unknown>[];
      rows.push(...batch);
      res.setHeader("Content-Type", "application/json");
      res.end(
        JSON.stringify({
          received: batch.length,
          emitted: batch.length,
          dropped: 0,
        }),
      );
    });
  });
  await new Promise<void>((done) => server.listen(0, "127.0.0.1", done));
  const { port } = server.address() as AddressInfo;
  const engine = join(fx.artifactDir, "engine");
  const [command, ...prefix] = DEFAULT_PYTHON;
  try {
    const stdout = await new Promise<string>((done, fail) =>
      execFile(
        command,
        [
          ...prefix,
          join(SCRIPTS_DIR, "post_ai_reviewer_operations.py"),
          ...["--operations", join(engine, "operations.json")],
          ...(existsSync(join(engine, "operations_skills.json"))
            ? ["--skills-merged", join(engine, "operations_skills.json")]
            : []),
          ...["--repo", "fixture", "--pr-number", String(PR)],
          ...["--sha", fx.headSha, "--run-mode", "shadow"],
          ...["--api-base-url", `http://127.0.0.1:${port}`],
          ...["--run-id", runId],
          ...["--created-at", "2026-12-07T19:00:00Z"],
        ],
        { env: { ...process.env, PR_BOT_API_KEY: "prbot-test" } },
        (error, out, stderr) => (error ? fail(new Error(stderr)) : done(out)),
      ),
    );
    assert.equal(JSON.parse(stdout).sent, rows.length);
  } finally {
    server.close();
  }
  return rows;
}

function declaredOutputs(): Record<string, string[]> {
  const [command, ...prefix] = DEFAULT_PYTHON;
  return JSON.parse(
    execFileSync(command, [...prefix, DECLARED_OUTPUTS], { encoding: "utf8" }),
  );
}

type Row = Record<string, unknown> & { data?: Record<string, unknown> };

// What every row the poster builds from pi's dump must carry, and the script
// output that may reach `data`: only what the operation declares.
function assertRows(rows: Row[], scriptOps: string[]) {
  const declared = declaredOutputs();
  for (const row of rows) {
    assert.equal(row.data?.engine, "pi", `${row.operation_id} is pi's`);
    assert.ok(
      Number.isInteger(row.duration_ms),
      `${row.operation_id} has a duration`,
    );
  }
  const byId = new Map(
    rows
      .filter((r) => r.row_type === "operation")
      .map((r) => [r.operation_id as string, r]),
  );
  const own = new Set(["engine", "variant", "error", "skip_reason", "reason"]);
  for (const op of scriptOps) {
    const row = byId.get(op);
    assert.ok(row !== undefined, `${op} has a row`);
    for (const key of Object.keys(row.data ?? {}))
      assert.ok(
        own.has(key) || (declared[op] ?? []).includes(key),
        `${op} carries ${key}, which it does not declare`,
      );
  }
  for (const parent of ["perform_reviews", "grade_finding"]) {
    const row = byId.get(parent);
    assert.ok(row !== undefined, `${parent} has a row`);
    const iterations = rows.filter((r) => r.parent_operation_id === parent);
    assert.equal(row.iteration_count, iterations.length);
    assert.ok(iterations.length > 0);
  }
  const lenses = rows.filter(
    (r) => r.parent_operation_id === "perform_reviews",
  );
  assert.deepEqual(
    lenses.map((r) => r.skill_id),
    ["review-logic-correctness", "review-retries", "review-unit-tests"],
  );
  for (const lens of lenses) {
    assert.equal(lens.skill_review_model, "faux/faux-1");
    assert.equal(lens.skill_path, `.claude/skills/${lens.skill_id}/SKILL.md`);
  }
  return byId;
}

const PRODUCTION_OPS = [
  "resolve_target_id",
  "filter_generated_files",
  "restore_trusted_skills",
  "compute_review_sets",
  "perform_reviews",
  "cursor_review",
  "merge_findings",
  "collect_summaries",
  "apply_dedup_filter",
  "write_dedup_findings",
  "prepare_grading_inputs",
  "grade_finding",
  "merge_grading_verdicts",
  "resolve_conflicts",
  "write_conflict_findings",
  "compute_conflict_metrics",
  "check_unresolved_comments",
];

test("production's poster accepts a shadow review's operations under production's ids", async () => {
  const fx = prFixture();
  const stub = stubs(fx);
  const result = await runReview(
    prOptions(
      fx,
      fauxModels(
        fx,
        {
          ...LENS_SCRIPTS,
          ...backHalf(fx, [true, false]),
          check_unresolved_comments: unresolvedTurns(fx, [UNRESOLVED]),
        },
        [],
      ),
      { prMetadataFrom: storedPrMetadata(fx), env: stub.env },
    ),
  );
  const rows = (await postOperations(fx, result.run_id)) as Row[];
  const byId = assertRows(
    rows,
    result.script_steps.map((s) => s.op),
  );
  for (const op of PRODUCTION_OPS) assert.ok(byId.has(op), `${op} has a row`);
  const posted = byId.get("post_github_comments");
  assert.equal(posted?.skipped, true);
  assert.equal(posted?.skip_reason, "condition_false");
  assert.equal(
    byId.get("check_unresolved_comments")?.data?.unresolved_count,
    1,
  );
  const run = byId.get("engine:run");
  assert.equal(run?.success, true);
  assert.equal(run?.data?.review_state, "reviewed");
  assert.equal(run?.data?.target, "pr");
  assert.ok(!byId.has("fetch_pr_metadata"), "shadow reads stored metadata");
});

test("production's poster accepts a failed review's operations, with the steps that ran", async () => {
  const fx = prFixture();
  const stub = stubs(fx, {
    metadata: storedPrMetadata(fx),
    fail: ["post_github_comments"],
  });
  const answer = join(fx.base, "stubs", "fetch_pr_metadata.json");
  write(
    answer,
    JSON.stringify({ ...json(answer), title: "Raise retries", body: "Why" }),
  );
  await assert.rejects(
    runReview(
      prOptions(
        fx,
        fauxModels(
          fx,
          {
            ...LENS_SCRIPTS,
            ...backHalf(fx, [true, false]),
            check_unresolved_comments: unresolvedTurns(fx, []),
          },
          [],
        ),
        {
          mode: "production",
          allowPosting: true,
          env: { ...stub.env, GH_TOKEN: "ghs_test", PR_BOT_API_KEY: "prbot" },
        },
      ),
    ),
    /posting step post_github_comments failed/,
  );
  const record = json(join(fx.artifactDir, "engine/run.json"));
  assert.equal(record.status, "failed");
  const rows = (await postOperations(fx, record.run_id)) as Row[];
  const byId = assertRows(
    rows,
    record.script_steps.map((s: { op: string }) => s.op),
  );
  for (const op of PRODUCTION_OPS) assert.ok(byId.has(op), `${op} has a row`);
  const fetched = byId.get("fetch_pr_metadata");
  assert.equal(fetched?.data?.already_reviewed, false);
  assert.ok(!("title" in (fetched?.data ?? {})), "undeclared output dropped");
  assert.equal(byId.get("post_summary_comments")?.success, true);
  assert.equal(byId.get("post_github_comments")?.success, false);
  assert.ok(!byId.has("approve_pr"), "no row for a step that never ran");
  const run = byId.get("engine:run");
  assert.equal(run?.success, false);
  assert.match(String(run?.error), /post_github_comments failed/);
  assert.equal(run?.data?.mode, "production");
});

test("a lens on its own model gets the pyramid prompt, never leads, and holds no other lens back", async () => {
  const fx = fixtureRepo();
  mkdirSync(join(fx.base, "no-shared-skills"), { recursive: true });
  const logic = "review-logic-correctness";
  const result = await runReview(
    options(
      fx,
      fauxModels(
        fx,
        {
          ...LENS_SCRIPTS,
          [logic]: [{ sleepMs: 1_500 }, ...LENS_SCRIPTS[logic]],
          ...backHalf(fx, [true, false]),
        },
        [],
      ),
      {
        variant: {
          name: "pyramid-terra-logic-breadth",
          config: resolveVariant("pyramid-terra-logic-breadth"),
        },
      },
    ),
  );
  const { messages } = JSON.parse(
    readFileSync(join(fx.base, "faux", `${logic}.capture.jsonl`), "utf8")
      .trim()
      .split("\n")[0],
  ).context as { messages: { role: string; content: unknown }[] };
  assert.match(
    JSON.stringify(messages.find((m) => m.role === "system")?.content ?? ""),
    /# Review rules/,
    "the logic lens gets the pyramid prompt",
  );
  const finished = result.steps
    .filter((s) => s.kind === "lens")
    .map((s) => s.step);
  assert.equal(finished.length, 4);
  assert.equal(
    finished.at(-1),
    logic,
    "the logic lens is first in the plan and slow, and no lens waited for it",
  );
});
