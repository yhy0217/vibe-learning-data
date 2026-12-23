import { createHash } from "node:crypto";
import { existsSync, readFileSync } from "node:fs";
import type { EngineTrace } from "./findings.ts";
import type { SkillEntry } from "./plan.ts";
import { matchesDotGlob } from "./tools.ts";

export type Card = {
  id: string;
  rule: string;
  source: string;
  paths: string[];
  owner: string;
};

export type CardSet = {
  skill_id: string;
  skill_path: string;
  key: string;
  engine_trace: EngineTrace;
  cards: Card[];
};

export type CutCard = { id: string; rule: string; source: string };

export const MAX_RULE_CHARS = 500;
const SLUG = /^[a-z0-9][a-z0-9-]*$/;
const LINES = /^L([1-9]\d*)(?:-L([1-9]\d*))?$/;
const CUT_FIELDS = ["id", "rule", "source"];
const CARD_FIELDS = ["id", "rule", "source", "paths", "owner"];
const SET_FIELDS = ["skill_id", "skill_path", "key", "engine_trace", "cards"];

export class InvalidCards extends Error {
  readonly errors: string[];
  constructor(errors: string[]) {
    super(`Cards rejected:\n${errors.map((e) => `- ${e}`).join("\n")}`);
    this.name = "InvalidCards";
    this.errors = errors;
  }
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function headings(text: string): Set<string> {
  return new Set(
    text
      .split("\n")
      .map((line) => /^#{1,6}\s+(.+?)\s*#*\s*$/.exec(line)?.[1])
      .filter((h): h is string => h !== undefined),
  );
}

function anchorError(anchor: string, text: string): string | undefined {
  const lines = LINES.exec(anchor);
  if (lines !== null) {
    const count = text.split("\n").length;
    const start = Number(lines[1]);
    const end = Number(lines[2] ?? lines[1]);
    return start <= end && end <= count
      ? undefined
      : `line anchor ${anchor} is outside the skill's ${count} lines`;
  }
  return headings(text).has(anchor)
    ? undefined
    : `${JSON.stringify(anchor)} is not a heading in the skill or a line anchor like L12 or L12-L20`;
}

type IdRule = { prefix: string; example: string };

function cardErrors(
  card: unknown,
  where: string,
  fields: string[],
  idRule: IdRule,
  skillPath: string,
  skillText: string,
): string[] {
  if (!isRecord(card)) return [`${where}: must be an object`];
  const errors = Object.keys(card)
    .filter((k) => !fields.includes(k))
    .map((k) => `${where}.${k}: unknown field`);
  for (const k of fields.filter((f) => !(f in card)))
    errors.push(`${where}.${k}: required`);
  const { prefix: idPrefix, example } = idRule;
  if (
    typeof card.id !== "string" ||
    !card.id.startsWith(idPrefix) ||
    !SLUG.test(card.id.slice(idPrefix.length))
  )
    errors.push(`${where}.id: must be a lowercase slug like ${example}`);
  if (typeof card.rule !== "string" || card.rule.trim() === "")
    errors.push(`${where}.rule: must be a non-empty string`);
  else if (card.rule.includes("\n"))
    errors.push(`${where}.rule: must be one line`);
  else if (card.rule.length > MAX_RULE_CHARS)
    errors.push(
      `${where}.rule: ${card.rule.length} characters; a card is one checkable statement of at most ${MAX_RULE_CHARS}`,
    );
  const prefix = `${skillPath}#`;
  if (typeof card.source !== "string" || !card.source.startsWith(prefix))
    errors.push(`${where}.source: must be ${prefix}<heading or line>`);
  else {
    const error = anchorError(card.source.slice(prefix.length), skillText);
    if (error !== undefined) errors.push(`${where}.source: ${error}`);
  }
  return errors;
}

function duplicateErrors(cards: unknown[]): string[] {
  const ids = cards.map((c) => (isRecord(c) ? c.id : undefined));
  return [...new Set(ids.filter((id, i) => ids.indexOf(id) !== i))].map(
    (id) => `cards: id ${JSON.stringify(id)} appears more than once`,
  );
}

// What the cutter writes: {"cards": [{id, rule, source}]}, where id is a slug
// unique within the skill and source names a heading or lines of the skill.
export function validateCutCards(
  value: unknown,
  skillPath: string,
  skillText: string,
): string[] {
  if (!isRecord(value)) return ["root: must be an object with cards"];
  const errors = Object.keys(value)
    .filter((k) => k !== "cards")
    .map((k) => `${k}: unknown field`);
  if (!Array.isArray(value.cards)) return [...errors, "cards: must be a list"];
  value.cards.forEach((c, i) =>
    errors.push(
      ...cardErrors(
        c,
        `cards[${i}]`,
        CUT_FIELDS,
        { prefix: "", example: "no-literal-retries" },
        skillPath,
        skillText,
      ),
    ),
  );
  return [...errors, ...duplicateErrors(value.cards)];
}

export function parseCutCards(
  content: string,
  skillPath: string,
  skillText: string,
): CutCard[] {
  let value: unknown;
  try {
    value = JSON.parse(content);
  } catch (error) {
    throw new InvalidCards([`content: not JSON (${String(error)})`]);
  }
  const errors = validateCutCards(value, skillPath, skillText);
  if (errors.length > 0) throw new InvalidCards(errors);
  return (value as { cards: CutCard[] }).cards;
}

// A card file as the engine keeps it, checked again whenever it is reused.
export function validateCardSet(value: unknown, skillText: string): string[] {
  if (!isRecord(value)) return ["root: must be an object"];
  const errors = Object.keys(value)
    .filter((k) => !SET_FIELDS.includes(k))
    .map((k) => `${k}: unknown field`);
  for (const k of ["skill_id", "skill_path", "key"]) {
    if (typeof value[k] !== "string" || value[k] === "")
      errors.push(`${k}: must be a non-empty string`);
  }
  if (!isRecord(value.engine_trace))
    errors.push("engine_trace: must be an object");
  if (!Array.isArray(value.cards)) return [...errors, "cards: must be a list"];
  const skillPath = String(value.skill_path);
  const prefix = `${String(value.skill_id)}:`;
  value.cards.forEach((c, i) => {
    const where = `cards[${i}]`;
    errors.push(
      ...cardErrors(
        c,
        where,
        CARD_FIELDS,
        { prefix, example: `${prefix}no-literal-retries` },
        skillPath,
        skillText,
      ),
    );
    if (!isRecord(c)) return;
    if (
      !Array.isArray(c.paths) ||
      !c.paths.every((p) => typeof p === "string" && p !== "")
    )
      errors.push(`${where}.paths: must be a list of globs`);
    if (typeof c.owner !== "string")
      errors.push(`${where}.owner: must be a string`);
  });
  return [...errors, ...duplicateErrors(value.cards)];
}

// The cutter's prompt without its output path, which holds the key: the key
// changes with the skill's path, its text, or the cutter's instructions.
export function cardsKey(skill: SkillEntry, skillText: string): string {
  return createHash("sha256")
    .update(cutterPrompt(skill, skillText, "<output>"), "utf8")
    .digest("hex");
}

export function cardSet(
  skill: SkillEntry,
  cut: CutCard[],
  scope: { paths: string[]; owner: string },
  key: string,
  trace: EngineTrace,
): CardSet {
  return {
    skill_id: skill.id,
    skill_path: skill.path,
    key,
    engine_trace: trace,
    cards: cut.map((c) => ({
      id: `${skill.id}:${c.id}`,
      rule: c.rule,
      source: c.source,
      paths: scope.paths,
      owner: scope.owner,
    })),
  };
}

const CODEOWNERS = [".github/CODEOWNERS", "CODEOWNERS", "docs/CODEOWNERS"];

function codeownersGlobs(pattern: string): string[] {
  const anchored =
    pattern.startsWith("/") || pattern.slice(0, -1).includes("/");
  const body = pattern.replace(/^\//, "");
  const base = anchored ? body : `**/${body}`;
  if (base.endsWith("/")) return [`${base}**`];
  return [base, `${base}/**`];
}

// The last matching CODEOWNERS line wins, as on GitHub.
export function codeownersOwner(checkout: string, path: string): string {
  const file = CODEOWNERS.map((f) => `${checkout}/${f}`).find(existsSync);
  if (file === undefined) return "";
  let owner = "";
  for (const raw of readFileSync(file, "utf8").split("\n")) {
    const line = raw.replace(/#.*/, "").trim();
    if (line === "") continue;
    const [pattern, ...owners] = line.split(/\s+/);
    if (codeownersGlobs(pattern).some((g) => matchesDotGlob(path, g)))
      owner = owners.join(" ");
  }
  return owner;
}

// Paths and owner come from the skill itself (its scope_filter paths and its
// metadata.product_area, as compute_review_sets.py stamps them), then
// CODEOWNERS for the owner; a field with no source stays empty.
export function cardScope(
  skill: SkillEntry,
  checkout: string,
): { paths: string[]; owner: string } {
  const filter = skill.scope_filter as { paths?: unknown } | null | undefined;
  const paths = Array.isArray(filter?.paths)
    ? filter.paths.filter((p): p is string => typeof p === "string")
    : [];
  const area = skill.product_area;
  const owner =
    typeof area === "string" && area.trim() !== ""
      ? area.trim()
      : skill.path.startsWith("/")
        ? ""
        : codeownersOwner(checkout, skill.path);
  return { paths, owner };
}

export function cardApplies(card: Card, changedFiles: string[]): boolean {
  return (
    card.paths.length === 0 ||
    changedFiles.some((f) => card.paths.some((g) => matchesDotGlob(f, g)))
  );
}

export function cutterPrompt(
  skill: SkillEntry,
  skillText: string,
  outPath: string,
): string {
  return [
    `Cut the review skill \`${skill.id}\` (\`${skill.path}\`) into rule cards.`,
    "",
    "A card is one checkable statement a reviewer can hold a diff against: one rule, one line, about 50 to 100 tokens, in the skill's own terms. Cut every rule the skill asks a reviewer to check, and nothing the skill does not say. Skip background, examples and instructions about how to write a review.",
    "",
    `Write ${outPath} once with the Write tool. Its content is the JSON document {"cards": [{"id", "rule", "source"}]}:`,
    "",
    "- `id`: a lowercase slug unique within this skill, such as `no-literal-retries`.",
    `- \`rule\`: the statement, at most ${MAX_RULE_CHARS} characters, no line breaks.`,
    `- \`source\`: \`${skill.path}#\` followed by the exact text of the heading the rule sits under, or by the lines it comes from, such as L12 or L12-L20 (line numbers as below).`,
    "",
    'If the skill states no checkable rule, write {"cards": []}.',
    "",
    `The skill, with line numbers:`,
    "",
    "```",
    ...skillText.split("\n").map((line, i) => `${i + 1}\t${line}`),
    "```",
    "",
  ].join("\n");
}
