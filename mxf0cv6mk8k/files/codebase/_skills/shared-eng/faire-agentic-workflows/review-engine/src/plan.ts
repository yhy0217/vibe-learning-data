import { existsSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { basename, dirname, isAbsolute, join, resolve } from "node:path";
import { type Card, cardApplies } from "./cards.ts";
import { isWithin } from "./confine.ts";
import {
  type FindingsFile,
  type Lens,
  findingsStem,
  validateFindingsFile,
} from "./findings.ts";

export type SkillEntry = {
  id: string;
  path: string;
  triggered_by: string[];
  [key: string]: unknown;
};

export type LensSpec = {
  lens: Lens;
  operation: "perform_reviews" | "cursor_review";
  skill?: SkillEntry;
};

export const PLAN_NAMES = ["per-skill", "readers", "readers4"] as const;
export type PlanName = (typeof PLAN_NAMES)[number];

export const BREADTH_ID = "cursor_review";
export const LOGIC_SKILL = "review-logic-correctness";
export const TESTS_READER = "reader-tests";
export const RULES_READER = "reader-rules";
export const BREAKS_READERS = ["reader-breaks-a", "reader-breaks-b"] as const;

const breadth: LensSpec = {
  lens: { skill_id: BREADTH_ID, triggered_by: [] },
  operation: "cursor_review",
};

function skillLens(skill: SkillEntry): LensSpec {
  return {
    lens: { skill_id: skill.id, triggered_by: skill.triggered_by },
    operation: "perform_reviews",
    skill,
  };
}

export function perSkillPlan(skills: SkillEntry[]): LensSpec[] {
  return [...skills.map(skillLens), breadth];
}

export const PI_SKILL_FILE = "SKILL.pi.md";

// A trusted skill can ship SKILL.pi.md beside its SKILL.md for pi to read
// instead. Production's discovery only finds SKILL.md, so it keeps the
// original. Only files under the skills root count: a PR cannot add one.
export function preferPiSkillFiles(
  skills: SkillEntry[],
  checkout: string,
  skillsRoot: string,
): SkillEntry[] {
  return skills.map((skill) => {
    if (basename(skill.path) !== "SKILL.md") return skill;
    const path = join(dirname(skill.path), PI_SKILL_FILE);
    const file = isAbsolute(path) ? path : resolve(checkout, path);
    return isWithin(file, resolve(skillsRoot)) && existsSync(file)
      ? { ...skill, path }
      : skill;
  });
}

const TEST_WORD = /(^|[-_.])test(s|ing|plan)?([-_.]|$)/i;

export function isTestSkill(skill: SkillEntry): boolean {
  return (
    TEST_WORD.test(skill.id) || TEST_WORD.test(basename(dirname(skill.path)))
  );
}

export function skillDescription(skillFile: string): string {
  const text = readFileSync(skillFile, "utf8");
  const match = /^---\n([\s\S]*?)\n---/.exec(text);
  if (match === null) return "";
  const lines = match[1].split("\n");
  const at = lines.findIndex((l) => l.startsWith("description:"));
  if (at === -1) return "";
  const head = lines[at].slice("description:".length).trim();
  const more: string[] = [];
  for (const line of lines.slice(at + 1)) {
    if (!/^\s+\S/.test(line)) break;
    more.push(line.trim());
  }
  const parts = /^[>|][-+]?$/.test(head) ? more : [head, ...more];
  return parts
    .join(" ")
    .replace(/^["']|["']$/g, "")
    .trim();
}

const READERS = {
  [TESTS_READER]: {
    title: "Tests reader",
    question:
      "Is this change proven? Look for behavior the diff adds or changes that no test exercises, tests that cannot fail, and tests that break the conventions below.",
  },
  [RULES_READER]: {
    title: "Rules reader",
    question:
      "Does this change break a written rule? Check the changed code against the conventions in the skills below.",
  },
} as const;

type IndexEntry = { skill: SkillEntry; description: string };

function skillIndex(skills: SkillEntry[], checkout: string): IndexEntry[] {
  return skills.map((skill) => ({
    skill,
    description: skillDescription(
      isAbsolute(skill.path) ? skill.path : resolve(checkout, skill.path),
    ),
  }));
}

function indexTable(index: IndexEntry[]): string[] {
  return [
    "| id | path | description |",
    "| --- | --- | --- |",
    ...index.map(
      ({ skill, description }) =>
        `| \`${skill.id}\` | \`${skill.path}\` | ${description.replaceAll("|", "\\|") || "(no description)"} |`,
    ),
  ];
}

function readerSkillText(
  id: keyof typeof READERS,
  index: IndexEntry[],
): string {
  const { title, question } = READERS[id];
  return [
    "---",
    `name: ${id}`,
    `description: ${question}`,
    "---",
    "",
    `# ${title}`,
    "",
    question,
    "",
    "The diff triggered the skills in the index below. Each one is a file you can open with Read. Open the ones that bear on this change; you do not need to open them all.",
    "",
    "Every finding must set `source_skill` to the id of the indexed skill it rests on. A concern that no indexed skill covers is not a finding for this review.",
    "",
    ...indexTable(index),
    "",
  ].join("\n");
}

const BREAKS_QUESTION =
  "Will this change break users or data? Look for behavior the diff changes that gives users wrong results, loses or corrupts data, breaks callers, or fails requests that worked before.";

function breaksReaderText(id: string, index: IndexEntry[]): string {
  return [
    "---",
    `name: ${id}`,
    `description: ${BREAKS_QUESTION}`,
    "---",
    "",
    "# Users and data reader",
    "",
    BREAKS_QUESTION,
    "",
    ...(index.length === 0
      ? []
      : [
          "The skill below covers this question. Open it with Read before you review.",
          "",
          ...indexTable(index),
          "",
        ]),
  ].join("\n");
}

function readerLens(
  readersDir: string,
  id: string,
  text: string,
  members: SkillEntry[],
  filedBySource: boolean,
  cards?: Record<string, string>,
): LensSpec {
  const dir = join(readersDir, id);
  mkdirSync(dir, { recursive: true });
  const path = join(dir, "SKILL.md");
  writeFileSync(path, text);
  const triggered_by = members.map((s) => `index:${s.id}`);
  return {
    lens: {
      skill_id: id,
      triggered_by,
      ...(filedBySource ? { sources: members.map((s) => s.id) } : {}),
      ...(cards === undefined ? {} : { cards }),
    },
    operation: "perform_reviews",
    skill: {
      id,
      path,
      triggered_by,
      review_set: null,
      scope_filter: null,
      include_summary: false,
      hidden: false,
    },
  };
}

export type RuleCards = { cards: Card[]; changedFiles: string[] };

function cardsReaderText(cards: Card[]): string {
  const { question } = READERS[RULES_READER];
  return [
    "---",
    `name: ${RULES_READER}`,
    `description: ${question}`,
    "---",
    "",
    "# Rules reader",
    "",
    "Does this change break a written rule? Check the changed code against the rule cards below.",
    "",
    "Each card is one rule cut from a skill; `source` names the skill file and the heading or lines it comes from. Open a source with Read only when a card alone does not settle a question.",
    "",
    "Every finding must set `rule_card` to the id of the card it rests on and `source_skill` to the skill that card comes from (the part of the id before the colon). A concern that no card covers is not a finding for this review.",
    "",
    ...cards.map((c) => `- \`${c.id}\`: ${c.rule} (source: \`${c.source}\`)`),
    "",
  ].join("\n");
}

// The rules reader over rule cards: its index lists only the cards whose
// paths match a changed file, and it reads no skill that has none.
export function cardsRulesReader(
  rules: RuleCards,
  skills: SkillEntry[],
  readersDir: string,
): LensSpec | undefined {
  const cards = rules.cards.filter((c) => cardApplies(c, rules.changedFiles));
  if (cards.length === 0) return undefined;
  const cardSkill = (c: Card) => c.id.slice(0, c.id.lastIndexOf(":"));
  return readerLens(
    readersDir,
    RULES_READER,
    cardsReaderText(cards),
    skills.filter((s) => cards.some((c) => cardSkill(c) === s.id)),
    true,
    Object.fromEntries(cards.map((c) => [c.id, cardSkill(c)])),
  );
}

export function rulesSkills(skills: SkillEntry[]): SkillEntry[] {
  return skills.filter((s) => s.id !== LOGIC_SKILL && !isTestSkill(s));
}

function testsAndRulesReaders(
  rest: SkillEntry[],
  checkout: string,
  readersDir: string,
  rules?: RuleCards,
): LensSpec[] {
  const groups: [keyof typeof READERS, IndexEntry[]][] = [
    [TESTS_READER, skillIndex(rest.filter(isTestSkill), checkout)],
  ];
  if (rules === undefined)
    groups.push([RULES_READER, skillIndex(rulesSkills(rest), checkout)]);
  const readers = groups
    .filter(([, index]) => index.length > 0)
    .map(([id, index]) =>
      readerLens(
        readersDir,
        id,
        readerSkillText(id, index),
        index.map((e) => e.skill),
        true,
      ),
    );
  const carded =
    rules === undefined ? undefined : cardsRulesReader(rules, rest, readersDir);
  return carded === undefined ? readers : [...readers, carded];
}

export function readersPlan(
  skills: SkillEntry[],
  checkout: string,
  readersDir: string,
  rules?: RuleCards,
): LensSpec[] {
  const logic = skills.filter((s) => s.id === LOGIC_SKILL);
  const rest = skills.filter((s) => s.id !== LOGIC_SKILL);
  return [
    ...logic.map(skillLens),
    breadth,
    ...testsAndRulesReaders(rest, checkout, readersDir, rules),
  ];
}

// The four question readers: "breaks users or data" asked twice (a variant
// puts the two on different vendors), then the tests and rules readers. The
// two breaks readers file findings under their own ids, like the breadth pass.
export function fourReadersPlan(
  skills: SkillEntry[],
  checkout: string,
  readersDir: string,
  rules?: RuleCards,
): LensSpec[] {
  const logic = skills.filter((s) => s.id === LOGIC_SKILL);
  const rest = skills.filter((s) => s.id !== LOGIC_SKILL);
  const logicIndex = skillIndex(logic, checkout);
  return [
    ...BREAKS_READERS.map((id) =>
      readerLens(
        readersDir,
        id,
        breaksReaderText(id, logicIndex),
        logic,
        false,
      ),
    ),
    ...testsAndRulesReaders(rest, checkout, readersDir, rules),
  ];
}

export function lensPlan(
  name: PlanName,
  skills: SkillEntry[],
  checkout: string,
  readersDir: string,
  rules?: RuleCards,
): LensSpec[] {
  if (name === "readers")
    return readersPlan(skills, checkout, readersDir, rules);
  if (name === "readers4")
    return fourReadersPlan(skills, checkout, readersDir, rules);
  return perSkillPlan(skills);
}

// A reader's findings are filed under the skill each one rests on, so
// merge_findings.py applies that skill's review set and attributes the
// finding to it, exactly as if the skill had run as its own lens.
export function splitReaderFindings(
  file: FindingsFile,
  skills: SkillEntry[],
  findingsDir: string,
): string[] {
  const bySource = Map.groupBy(file.findings, (f) => f.source_skill ?? "");
  return [...bySource].map(([source, findings]) => {
    const skill = skills.find((s) => s.id === source);
    if (skill === undefined) {
      throw new Error(
        `${file.skill_id}: finding names ${JSON.stringify(source)}, which is not in its index`,
      );
    }
    const split: FindingsFile = {
      skill_id: skill.id,
      triggered_by: skill.triggered_by,
      files_read: file.files_read,
      engine_trace: file.engine_trace,
      findings,
    };
    const errors = validateFindingsFile(split);
    if (errors.length > 0) throw new Error(errors.join("\n"));
    const path = join(findingsDir, `${findingsStem(skill.id)}.json`);
    writeFileSync(path, `${JSON.stringify(split, null, 2)}\n`);
    return path;
  });
}
