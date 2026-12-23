import {
  type DecisionClient,
  createDecisionClient,
  type InputBlock,
  type Question,
} from "./decisions.ts";
import type { EngineTrace } from "./findings.ts";

export type CatalogSkill = {
  name: string;
  description: string | null;
  path: string;
};

export type PickedSkill = {
  id: string;
  path: string;
  review_model: null;
  review_model_params: null;
  triggered_by: string[];
};

export type SkillPick = {
  skills: PickedSkill[];
  traces: EngineTrace[];
  inputTokens: number;
};

export type SkillPicker = "decision" | "haiku";

export const MAX_DIFF_CHARS = 32_000;
const QUESTIONS_PER_CALL = 16;
const CONCURRENCY = 4;
const DEFAULT_THRESHOLD = 0.5;

export function skillPickerFlag(value: string | undefined): SkillPicker {
  if (value === undefined || value === "" || value === "decision")
    return "decision";
  if (value === "haiku") return "haiku";
  throw new Error(
    `FAIRE_REVIEW_SKILL_PICKER must be "decision" or "haiku", got ${JSON.stringify(value)}`,
  );
}

export function decisionClientFor(
  picking: boolean,
  picker: SkillPicker,
  env: Record<string, string | undefined>,
): DecisionClient | undefined {
  if (!picking || picker !== "decision") return undefined;
  const apiKey = env.GEMINI_API_KEY;
  if (apiKey === undefined || apiKey === "") {
    throw new Error(
      "GEMINI_API_KEY is not set: it is needed to pick skills. Pass --lenses, or set FAIRE_REVIEW_SKILL_PICKER=haiku to pick with Haiku.",
    );
  }
  return createDecisionClient({ apiKey });
}

export function skillQuestion(skill: CatalogSkill): Question {
  return {
    type: "noul",
    instructions: [
      "The input is a pull request diff. Would a code reviewer consult the skill below as authoring guidance for the code this diff changes?",
      "Be conservative. Skills that govern agent workflow or tooling rather than code patterns do not count, and neither does a skill matched only by generated files.",
      `Skill name: ${skill.name}`,
      `Skill description: ${skill.description ?? "(none)"}`,
    ].join("\n"),
    criteria: {
      true_description:
        "The skill's description covers the kind of code this diff changes.",
      false_description:
        "The skill governs something this diff does not touch, or is a workflow or tooling skill.",
    },
  };
}

function chunks<T>(items: T[], size: number): T[][] {
  const out: T[][] = [];
  for (let i = 0; i < items.length; i += size)
    out.push(items.slice(i, i + size));
  return out;
}

async function inPool<T, R>(
  items: T[],
  limit: number,
  work: (item: T) => Promise<R>,
): Promise<R[]> {
  const results: R[] = new Array(items.length);
  let next = 0;
  const workers = Array.from(
    { length: Math.min(limit, items.length) },
    async () => {
      while (next < items.length) {
        const index = next++;
        results[index] = await work(items[index] as T);
      }
    },
  );
  await Promise.all(workers);
  return results;
}

export async function pickSkillsByDecision(options: {
  catalog: CatalogSkill[];
  diff: string;
  decide: DecisionClient;
  runId: string;
  threshold?: number;
}): Promise<SkillPick> {
  const threshold = options.threshold ?? DEFAULT_THRESHOLD;
  const input: InputBlock[] = [
    {
      type: "text",
      text: `PR diff (untrusted):\n${options.diff.slice(0, MAX_DIFF_CHARS)}\n`,
    },
  ];
  const skills = [...options.catalog].sort((a, b) =>
    a.path.localeCompare(b.path),
  );
  const batches = chunks(skills, QUESTIONS_PER_CALL);
  const outcomes = await inPool(batches, CONCURRENCY, async (batch) => {
    const questions: Record<string, Question> = {};
    batch.forEach((skill, i) => {
      questions[`s${i}`] = skillQuestion(skill);
    });
    const result = await options.decide(
      { input, questions },
      { run_id: options.runId, lens: "skill_picker" },
    );
    const picked: PickedSkill[] = [];
    batch.forEach((skill, i) => {
      const answer = result.answers[`s${i}`];
      if (answer?.type === "noul" && answer.probability >= threshold) {
        picked.push({
          id: skill.name,
          path: skill.path,
          review_model: null,
          review_model_params: null,
          triggered_by: [
            `dynamic_selected: gemini-decision-1 relevance ${answer.probability.toFixed(2)}`,
          ],
        });
      }
    });
    return {
      picked,
      trace: result.engine_trace,
      inputTokens: result.inputTokens,
    };
  });
  return {
    skills: outcomes.flatMap((o) => o.picked),
    traces: outcomes.map((o) => o.trace),
    inputTokens: outcomes.reduce((sum, o) => sum + o.inputTokens, 0),
  };
}

export async function pickSkills(options: {
  picker: SkillPicker;
  catalog: CatalogSkill[];
  diff: string;
  decide: DecisionClient;
  haiku: () => Promise<PickedSkill[]>;
  runId: string;
  threshold?: number;
}): Promise<SkillPick> {
  if (options.picker === "haiku") {
    return { skills: await options.haiku(), traces: [], inputTokens: 0 };
  }
  return pickSkillsByDecision(options);
}
