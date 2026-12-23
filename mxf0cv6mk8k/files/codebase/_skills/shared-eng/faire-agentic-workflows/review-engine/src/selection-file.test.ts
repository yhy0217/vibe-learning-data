import assert from "node:assert/strict";
import { existsSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { test } from "node:test";
import { promptHash } from "./findings.ts";
import { InvalidSelection, writeSelectionFile } from "./selection-file.ts";
import { makeLayout } from "./testing/layout.ts";

const entry = {
  id: "review-retries",
  path: "/s/SKILL.md",
  review_model: null,
  review_model_params: null,
  triggered_by: ["dynamic_selected: x"],
};

function setup() {
  const layout = makeLayout();
  const output = join(layout.artifacts, "selected_context_skills.json");
  const trace = {
    run_id: "r",
    lens: "skill_picker",
    model: "faux/faux-1",
    prompt_hash: promptHash("p"),
  };
  return { layout, output, config: { confinement: layout, output, trace } };
}

test("writes the selection with the engine_trace beside it", () => {
  const { output, config } = setup();
  writeSelectionFile(
    { file_path: output, content: JSON.stringify({ skills: [entry] }) },
    config,
  );
  const written = JSON.parse(readFileSync(output, "utf8"));
  assert.deepEqual(written.skills, [entry]);
  assert.deepEqual(written.engine_trace, config.trace);
});

test("refuses any other path, and content that is not a skills list", () => {
  const { layout, output, config } = setup();
  const other = join(layout.checkout, "src", "app.ts");
  assert.throws(
    () =>
      writeSelectionFile(
        { file_path: other, content: '{"skills":[]}' },
        config,
      ),
    InvalidSelection,
  );
  assert.throws(
    () =>
      writeSelectionFile(
        { file_path: join(layout.checkout, "..", "x.json"), content: "{}" },
        config,
      ),
    /limited to/,
  );
  for (const content of [
    "not json",
    "{}",
    '{"skills": [{"id": "a"}]}',
    '{"skills": [{"id": "", "path": "p", "triggered_by": []}]}',
  ]) {
    assert.throws(
      () => writeSelectionFile({ file_path: output, content }, config),
      InvalidSelection,
    );
  }
  assert.equal(existsSync(output), false);
});

test("accepts the checkout alias the prompt names, and never overwrites", () => {
  const { layout, output, config } = setup();
  const alias = join(layout.checkout, ".stored_answers", "run");
  const aliased = {
    ...config,
    confinement: {
      ...layout,
      aliases: [{ from: alias, to: layout.artifacts }],
    },
  };
  const request = {
    file_path: ".stored_answers/run/selected_context_skills.json",
    content: JSON.stringify({ skills: [entry] }),
  };
  assert.equal(writeSelectionFile(request, aliased), output);
  assert.equal(existsSync(join(alias, "selected_context_skills.json")), false);
  assert.throws(() => writeSelectionFile(request, aliased), /EEXIST/);
});
