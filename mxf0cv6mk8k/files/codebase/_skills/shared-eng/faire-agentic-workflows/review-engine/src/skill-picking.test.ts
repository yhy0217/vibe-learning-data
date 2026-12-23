import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import type { DecisionClient, DecisionRequest } from "./decisions.ts";
import {
  type CatalogSkill,
  decisionClientFor,
  MAX_DIFF_CHARS,
  type PickedSkill,
  pickSkills,
  skillPickerFlag,
} from "./skill-picking.ts";

const catalog: CatalogSkill[] = [
  {
    name: "review-retries",
    description: "Retry conventions",
    path: "/s/a/SKILL.md",
  },
  {
    name: "graphite",
    description: "Stacked PR workflow",
    path: "/s/b/SKILL.md",
  },
  { name: "no-desc", description: null, path: "/s/c/SKILL.md" },
];

function fakeDecide(probabilities: Record<string, number>) {
  const requests: DecisionRequest[] = [];
  const decide: DecisionClient = async (request, trace) => {
    requests.push(request);
    return {
      answers: Object.fromEntries(
        Object.keys(request.questions).map((id) => [
          id,
          { type: "noul" as const, probability: probabilities[id] ?? 0 },
        ]),
      ),
      inputTokens: 1,
      latencyMs: 1,
      engine_trace: {
        run_id: trace.run_id,
        lens: trace.lens,
        model: "google/gemini-decision-1",
        prompt_hash: "sha256:x",
      },
    };
  };
  return { decide, requests };
}

const neverHaiku = async (): Promise<PickedSkill[]> => {
  throw new Error("haiku must not run");
};

test("flag: decision is the default, haiku falls back, anything else is an error", () => {
  assert.equal(skillPickerFlag(undefined), "decision");
  assert.equal(skillPickerFlag(""), "decision");
  assert.equal(skillPickerFlag("decision"), "decision");
  assert.equal(skillPickerFlag("haiku"), "haiku");
  assert.throws(() => skillPickerFlag("gemini"), /decision" or "haiku/);
});

test("decision picker asks one yes/no question per skill about the diff and keeps those at or above 0.5", async () => {
  const recorded = JSON.parse(
    readFileSync(
      new URL(
        "../fixtures/decisions/skill-pick-response.json",
        import.meta.url,
      ),
      "utf8",
    ),
  ) as { answers: Record<string, { noul: number }> };
  const { decide, requests } = fakeDecide(
    Object.fromEntries(
      Object.entries(recorded.answers).map(([id, a]) => [id, a.noul]),
    ),
  );
  const pick = await pickSkills({
    picker: "decision",
    catalog,
    diff: "+retries = 3\n",
    decide,
    haiku: neverHaiku,
    runId: "run-9",
  });

  assert.equal(requests.length, 1);
  assert.deepEqual(requests[0].input, [
    { type: "text", text: "PR diff (untrusted):\n+retries = 3\n\n" },
  ]);
  assert.deepEqual(Object.keys(requests[0].questions), ["s0", "s1", "s2"]);
  const q = requests[0].questions.s0;
  assert.equal(q.type, "noul");
  assert.match(q.instructions, /Skill name: review-retries/);
  assert.match(q.instructions, /Retry conventions/);
  assert.match(requests[0].questions.s2.instructions, /\(none\)/);

  assert.deepEqual(
    pick.skills.map((s) => s.id),
    ["review-retries", "no-desc"],
  );
  assert.deepEqual(pick.skills[0], {
    id: "review-retries",
    path: "/s/a/SKILL.md",
    review_model: null,
    review_model_params: null,
    triggered_by: ["dynamic_selected: gemini-decision-1 relevance 0.91"],
  });
  assert.equal(pick.traces.length, 1);
  assert.equal(pick.traces[0].run_id, "run-9");
  assert.equal(pick.traces[0].model, "google/gemini-decision-1");
});

test("a large catalog is split into several calls and keeps catalog order by path", async () => {
  const many: CatalogSkill[] = Array.from({ length: 40 }, (_, i) => ({
    name: `skill-${i}`,
    description: "d",
    path: `/s/${String(39 - i).padStart(2, "0")}/SKILL.md`,
  }));
  const { decide, requests } = fakeDecide(
    Object.fromEntries(Array.from({ length: 16 }, (_, i) => [`s${i}`, 1])),
  );
  const pick = await pickSkills({
    picker: "decision",
    catalog: many,
    diff: "d",
    decide,
    haiku: neverHaiku,
    runId: "r",
  });
  assert.deepEqual(
    requests.map((r) => Object.keys(r.questions).length).sort((a, b) => a - b),
    [8, 16, 16],
  );
  assert.equal(pick.skills.length, 40);
  assert.equal(pick.skills[0].path, "/s/00/SKILL.md");
  assert.equal(pick.traces.length, 3);
});

test("the diff is capped", async () => {
  const { decide, requests } = fakeDecide({});
  await pickSkills({
    picker: "decision",
    catalog,
    diff: "x".repeat(MAX_DIFF_CHARS * 2),
    decide,
    haiku: neverHaiku,
    runId: "r",
  });
  assert.ok(requests[0].input[0].text.length < MAX_DIFF_CHARS + 100);
});

test("a failed decision call fails the pick instead of silently picking nothing", async () => {
  const decide: DecisionClient = async () => {
    throw new Error("decision call failed (timeout)");
  };
  await assert.rejects(
    pickSkills({
      picker: "decision",
      catalog,
      diff: "d",
      decide,
      haiku: neverHaiku,
      runId: "r",
    }),
    /timeout/,
  );
});

test("flag haiku runs the fallback step and makes no decision call", async () => {
  const { decide, requests } = fakeDecide({ s0: 1 });
  const fromHaiku: PickedSkill = {
    id: "review-retries",
    path: "/s/a/SKILL.md",
    review_model: null,
    review_model_params: null,
    triggered_by: ["dynamic_selected: matches the retry change"],
  };
  const pick = await pickSkills({
    picker: "haiku",
    catalog,
    diff: "d",
    decide,
    haiku: async () => [fromHaiku],
    runId: "r",
  });
  assert.deepEqual(pick.skills, [fromHaiku]);
  assert.equal(requests.length, 0);
});

test("only picking with the decision picker needs GEMINI_API_KEY", () => {
  assert.throws(
    () => decisionClientFor(true, "decision", {}),
    /GEMINI_API_KEY is not set/,
  );
  assert.throws(
    () => decisionClientFor(true, "decision", { GEMINI_API_KEY: "" }),
    /GEMINI_API_KEY is not set/,
  );
  assert.equal(decisionClientFor(true, "haiku", {}), undefined);
  assert.equal(decisionClientFor(false, "decision", {}), undefined);
  assert.equal(
    typeof decisionClientFor(true, "decision", { GEMINI_API_KEY: "g" }),
    "function",
  );
});
