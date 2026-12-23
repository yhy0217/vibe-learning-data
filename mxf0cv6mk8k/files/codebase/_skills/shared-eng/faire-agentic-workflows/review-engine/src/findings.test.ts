import assert from "node:assert/strict";
import {
  existsSync,
  mkdirSync,
  readFileSync,
  symlinkSync,
  writeFileSync,
} from "node:fs";
import { join } from "node:path";
import { test } from "node:test";
import {
  type EngineTrace,
  InvalidFindings,
  TRACE_KEY,
  buildFindingsFile,
  findingsStem,
  promptHash,
  validateFindingsFile,
  writeFindingsFile,
  writeRequestedFindings,
} from "./findings.ts";
import { makeLayout } from "./testing/layout.ts";

const trace: EngineTrace = {
  run_id: "run-1",
  lens: "review-retries",
  model: "faux/faux-1",
  prompt_hash: promptHash("prompt"),
};
const lens = { skill_id: "team/review-retries", triggered_by: ["file:src/**"] };

function submission(
  overrides: Record<string, unknown> = {},
): Record<string, unknown> {
  return {
    files_read: ["src/app.ts"],
    findings: [
      {
        file_path: "src/app.ts",
        line_range: [2, 2],
        problem_summary: "Retries are hard-coded.",
        action: "Read the retry count from config.",
        confidence: 0.7,
        severity: 0.4,
        ...overrides,
      },
    ],
  };
}

test("buildFindingsFile stamps the join key on the file and on every finding", () => {
  const file = buildFindingsFile(submission(), lens, trace);
  assert.equal(file.skill_id, "team/review-retries");
  assert.deepEqual(file[TRACE_KEY], trace);
  assert.deepEqual(file.findings[0][TRACE_KEY], trace);
});

test("an empty findings list is valid", () => {
  assert.deepEqual(
    buildFindingsFile({ files_read: [], findings: [] }, lens, trace).findings,
    [],
  );
});

test("a legacy description stands in for the three fields", () => {
  const legacy = submission({
    problem_summary: undefined,
    action: undefined,
    description: "Old shape.",
  });
  const findings = (legacy.findings as Record<string, unknown>[]).map((f) =>
    Object.fromEntries(Object.entries(f).filter(([, v]) => v !== undefined)),
  );
  assert.ok(buildFindingsFile({ ...legacy, findings }, lens, trace));
});

const rejected: [string, Record<string, unknown>, RegExp][] = [
  ["a pipeline-owned id", { id: "x" }, /id: set by merge_findings\.py/],
  ["an unknown field", { body: "x" }, /body: unknown field/],
  [
    "a reversed line range",
    { line_range: [3, 2] },
    /start must not exceed end/,
  ],
  ["a zero line", { line_range: [0, 1] }, /positive integers/],
  ["a float line", { line_range: [1.5, 2] }, /positive integers/],
  [
    "a confidence above 1",
    { confidence: 1.2 },
    /confidence: must be a number from 0 to 1/,
  ],
  ["a missing action", { action: "" }, /action: required/],
  [
    "an empty file path",
    { file_path: " " },
    /file_path: must be a non-empty string/,
  ],
];

for (const [name, overrides, message] of rejected) {
  test(`rejects ${name}`, () => {
    assert.throws(
      () => buildFindingsFile(submission(overrides), lens, trace),
      (e: unknown) =>
        e instanceof InvalidFindings && e.errors.some((m) => message.test(m)),
    );
  });
}

test("rejects a finding whose join key differs from the file's", () => {
  const file = structuredClone(buildFindingsFile(submission(), lens, trace));
  file.findings[0][TRACE_KEY] = { ...trace, model: "other" };
  assert.ok(
    validateFindingsFile(file).some((m) =>
      /must equal the file's engine_trace/.test(m),
    ),
  );
});

test("rejects a file without the join key", () => {
  const { [TRACE_KEY]: _, ...file } = buildFindingsFile(
    submission(),
    lens,
    trace,
  );
  assert.ok(
    validateFindingsFile(file).includes(
      `${TRACE_KEY}: must be an object with run_id, lens, model, prompt_hash`,
    ),
  );
});

test("rejects a submission without files_read", () => {
  assert.throws(
    () => buildFindingsFile({ findings: [] }, lens, trace),
    /files_read: must be a list of strings/,
  );
});

test("writeFindingsFile names the file the way perform_reviews does", () => {
  const { artifacts } = makeLayout();
  const path = writeFindingsFile(
    artifacts,
    buildFindingsFile(submission(), lens, trace),
  );
  assert.equal(path, join(artifacts, "findings", "team_review-retries.json"));
  assert.deepEqual(
    validateFindingsFile(JSON.parse(readFileSync(path, "utf8"))),
    [],
  );
});

test("writeFindingsFile refuses a findings folder that is a symlink", () => {
  const { artifacts, outside } = makeLayout();
  symlinkSync(outside, join(artifacts, "findings"));
  assert.throws(
    () =>
      writeFindingsFile(
        artifacts,
        buildFindingsFile(submission(), lens, trace),
      ),
    /not a real directory path/,
  );
  assert.ok(!existsSync(join(outside, "team_review-retries.json")));
});

test("writeFindingsFile never writes through a planted file or symlink", () => {
  const { artifacts, outside } = makeLayout();
  mkdirSync(join(artifacts, "findings"));
  const victim = join(outside, "victim.json");
  writeFileSync(victim, "untouched");
  symlinkSync(victim, join(artifacts, "findings", "team_review-retries.json"));
  assert.throws(
    () =>
      writeFindingsFile(
        artifacts,
        buildFindingsFile(submission(), lens, trace),
      ),
    /EEXIST/,
  );
  assert.equal(readFileSync(victim, "utf8"), "untouched");
});

function writeTarget() {
  const layout = makeLayout();
  const alias = ".stored_answers/code-review-orchestrator/backend_pr_42";
  return {
    layout,
    alias,
    target: {
      confinement: {
        cwd: layout.checkout,
        roots: layout.roots,
        aliases: [{ from: join(layout.checkout, alias), to: layout.artifacts }],
      },
      artifactDir: layout.artifacts,
      lens,
      trace,
    },
  };
}

test("Write accepts the findings path today's prompt names and stores a validated file", () => {
  const { layout, alias, target } = writeTarget();
  const path = writeRequestedFindings(
    {
      file_path: `${alias}/findings/team_review-retries.json`,
      content: JSON.stringify({
        skill_id: "x",
        triggered_by: [],
        ...submission(),
      }),
    },
    target,
  );
  assert.equal(
    path,
    join(layout.artifacts, "findings", "team_review-retries.json"),
  );
  const written = JSON.parse(readFileSync(path, "utf8"));
  assert.equal(written.skill_id, lens.skill_id);
  assert.deepEqual(written[TRACE_KEY], trace);
});

test("Write refuses any other path and content that is not valid findings", () => {
  const { layout, alias, target } = writeTarget();
  const content = JSON.stringify(submission());
  for (const file_path of [
    "src/app.ts",
    `${alias}/findings/other.json`,
    `${alias}/pr.diff`,
    join(layout.checkout, alias, "../findings/team_review-retries.json"),
  ]) {
    assert.throws(
      () => writeRequestedFindings({ file_path, content }, target),
      /only accepts this review's findings file/,
      file_path,
    );
  }
  const file_path = `${alias}/findings/team_review-retries.json`;
  assert.throws(
    () => writeRequestedFindings({ file_path, content: "{" }, target),
    InvalidFindings,
  );
  assert.throws(
    () =>
      writeRequestedFindings(
        { file_path, content: JSON.stringify({ findings: [] }) },
        target,
      ),
    /files_read/,
  );
  assert.ok(!existsSync(join(layout.artifacts, "findings")));
});

test("findingsStem refuses names that could leave the findings folder", () => {
  for (const id of ["", "..", ".hidden", "a\\b"])
    assert.throws(() => findingsStem(id));
});

test("promptHash is a stable sha256", () => {
  assert.equal(
    promptHash("abc"),
    "sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
  );
});

test("a reader lens's findings must name a skill from its index", () => {
  const reader = { ...lens, sources: ["review-retries"] };
  assert.equal(
    buildFindingsFile(
      submission({ source_skill: "review-retries" }),
      reader,
      trace,
    ).findings[0].source_skill,
    "review-retries",
  );
  for (const source of [undefined, "review-other"]) {
    assert.throws(
      () =>
        buildFindingsFile(submission({ source_skill: source }), reader, trace),
      /source_skill: must name a skill from the index \(review-retries\)/,
    );
  }
});

test("a lens without an index cannot name a source skill", () => {
  assert.throws(
    () =>
      buildFindingsFile(
        submission({ source_skill: "review-retries" }),
        lens,
        trace,
      ),
    /this lens has no skill index/,
  );
});

test("a rules reader over cards must name a card from its index, and that card's skill", () => {
  const reader = {
    ...lens,
    sources: ["review-retries", "review-config"],
    cards: {
      "review-retries:no-literals": "review-retries",
      "review-config:typed": "review-config",
    },
  };
  const ok = buildFindingsFile(
    submission({
      source_skill: "review-retries",
      rule_card: "review-retries:no-literals",
    }),
    reader,
    trace,
  );
  assert.equal(ok.findings[0].rule_card, "review-retries:no-literals");
  assert.deepEqual(validateFindingsFile(ok), []);
  for (const rule_card of [undefined, "review-retries:other"]) {
    assert.throws(
      () =>
        buildFindingsFile(
          submission({ source_skill: "review-retries", rule_card }),
          reader,
          trace,
        ),
      /rule_card: must name a card from the index/,
    );
  }
  assert.throws(
    () =>
      buildFindingsFile(
        submission({
          source_skill: "review-config",
          rule_card: "review-retries:no-literals",
        }),
        reader,
        trace,
      ),
    /card review-retries:no-literals comes from review-retries, so source_skill must be review-retries/,
  );
});

test("a lens without cards cannot name a rule card", () => {
  assert.throws(
    () =>
      buildFindingsFile(
        submission({
          source_skill: "review-retries",
          rule_card: "review-retries:no-literals",
        }),
        { ...lens, sources: ["review-retries"] },
        trace,
      ),
    /this lens has no rule cards/,
  );
});
