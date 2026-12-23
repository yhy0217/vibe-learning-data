import { createHash } from "node:crypto";
import { mkdirSync, realpathSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { type Confinement, resolveRequested } from "./confine.ts";

export const TRACE_KEY = "engine_trace";

export type EngineTrace = {
  run_id: string;
  lens: string;
  model: string;
  prompt_hash: string;
};

export type SubmittedFinding = {
  file_path: string;
  line_range: [number, number];
  problem_summary: string;
  problem_details?: string;
  action: string;
  confidence: number;
  severity: number;
  debug_reason?: string;
  source_skill?: string;
  rule_card?: string;
};

export type Lens = {
  skill_id: string;
  triggered_by: string[];
  sources?: string[];
  cards?: Record<string, string>;
};

export type Finding = SubmittedFinding & { engine_trace: EngineTrace };

export type FindingsFile = {
  skill_id: string;
  triggered_by: string[];
  files_read: string[];
  summary?: string;
  engine_trace: EngineTrace;
  findings: Finding[];
};

const TRACE_FIELDS = ["run_id", "lens", "model", "prompt_hash"] as const;
const FILE_FIELDS = new Set([
  "skill_id",
  "triggered_by",
  "files_read",
  "summary",
  TRACE_KEY,
  "findings",
]);
const FINDING_FIELDS = new Set([
  "file_path",
  "line_range",
  "problem_summary",
  "problem_details",
  "action",
  "description",
  "confidence",
  "severity",
  "debug_reason",
  "source_skill",
  "rule_card",
  TRACE_KEY,
]);
const PIPELINE_OWNED = new Set([
  "id",
  "skill_id",
  "triggered_by",
  "filter_reason",
]);

export function promptHash(prompt: string): string {
  return `sha256:${createHash("sha256").update(prompt, "utf8").digest("hex")}`;
}

export function findingsStem(skillId: string): string {
  const stem = skillId.replaceAll("/", "_");
  if (stem === "" || stem.startsWith(".") || stem.includes("\\")) {
    throw new Error(
      `skill id ${JSON.stringify(skillId)} cannot name a findings file`,
    );
  }
  return stem;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function nonEmptyString(value: unknown): value is string {
  return typeof value === "string" && value.trim() !== "";
}

function isStringArray(value: unknown): value is string[] {
  return Array.isArray(value) && value.every((v) => typeof v === "string");
}

function isPositiveInt(value: unknown): value is number {
  return Number.isInteger(value) && (value as number) >= 1;
}

function isUnitScore(value: unknown): boolean {
  return (
    typeof value === "number" &&
    Number.isFinite(value) &&
    value >= 0 &&
    value <= 1
  );
}

function traceErrors(value: unknown, where: string): string[] {
  if (!isRecord(value))
    return [`${where}: must be an object with ${TRACE_FIELDS.join(", ")}`];
  return TRACE_FIELDS.filter((f) => !nonEmptyString(value[f])).map(
    (f) => `${where}.${f}: must be a non-empty string`,
  );
}

function sameTrace(a: unknown, b: unknown): boolean {
  return isRecord(a) && isRecord(b) && TRACE_FIELDS.every((f) => a[f] === b[f]);
}

function findingErrors(
  finding: unknown,
  where: string,
  fileTrace: unknown,
): string[] {
  if (!isRecord(finding)) return [`${where}: must be an object`];
  const errors: string[] = [];
  for (const key of Object.keys(finding)) {
    if (PIPELINE_OWNED.has(key))
      errors.push(
        `${where}.${key}: set by merge_findings.py, not by the reviewer`,
      );
    else if (!FINDING_FIELDS.has(key))
      errors.push(`${where}.${key}: unknown field`);
  }
  if (!nonEmptyString(finding.file_path))
    errors.push(`${where}.file_path: must be a non-empty string`);
  const range = finding.line_range;
  if (
    !Array.isArray(range) ||
    range.length !== 2 ||
    !range.every(isPositiveInt)
  ) {
    errors.push(
      `${where}.line_range: must be [start, end] with positive integers`,
    );
  } else if (range[0] > range[1]) {
    errors.push(`${where}.line_range: start must not exceed end`);
  }
  if (nonEmptyString(finding.problem_summary)) {
    if (!nonEmptyString(finding.action))
      errors.push(`${where}.action: required with problem_summary`);
  } else if (!nonEmptyString(finding.description)) {
    errors.push(
      `${where}: needs problem_summary and action (or a legacy description)`,
    );
  }
  for (const key of [
    "problem_details",
    "action",
    "description",
    "debug_reason",
    "source_skill",
    "rule_card",
  ]) {
    if (key in finding && typeof finding[key] !== "string")
      errors.push(`${where}.${key}: must be a string`);
  }
  for (const key of ["confidence", "severity"]) {
    if (!isUnitScore(finding[key]))
      errors.push(`${where}.${key}: must be a number from 0 to 1`);
  }
  errors.push(...traceErrors(finding[TRACE_KEY], `${where}.${TRACE_KEY}`));
  if (
    isRecord(finding[TRACE_KEY]) &&
    !sameTrace(finding[TRACE_KEY], fileTrace)
  ) {
    errors.push(`${where}.${TRACE_KEY}: must equal the file's ${TRACE_KEY}`);
  }
  return errors;
}

// The engine's emit contract: stricter than what merge_findings.py accepts.
export function validateFindingsFile(value: unknown): string[] {
  if (!isRecord(value)) return ["root: must be an object"];
  const errors: string[] = [];
  for (const key of Object.keys(value)) {
    if (!FILE_FIELDS.has(key)) errors.push(`${key}: unknown field`);
  }
  if (!nonEmptyString(value.skill_id))
    errors.push("skill_id: must be a non-empty string");
  if (!isStringArray(value.triggered_by))
    errors.push("triggered_by: must be a list of strings");
  if (!isStringArray(value.files_read))
    errors.push("files_read: must be a list of strings");
  if ("summary" in value && typeof value.summary !== "string")
    errors.push("summary: must be a string");
  errors.push(...traceErrors(value[TRACE_KEY], TRACE_KEY));
  if (!Array.isArray(value.findings)) {
    errors.push("findings: must be a list");
  } else {
    value.findings.forEach((f, i) =>
      errors.push(...findingErrors(f, `findings[${i}]`, value[TRACE_KEY])),
    );
  }
  return errors;
}

function sourceErrors(file: { findings: unknown }, lens: Lens): string[] {
  if (!Array.isArray(file.findings)) return [];
  const { sources, cards } = lens;
  return file.findings.flatMap((f, i) => {
    const source = isRecord(f) ? f.source_skill : undefined;
    const card = isRecord(f) ? f.rule_card : undefined;
    const errors: string[] = [];
    if (sources === undefined) {
      if (source !== undefined)
        errors.push(
          `findings[${i}].source_skill: this lens has no skill index`,
        );
    } else if (typeof source !== "string" || !sources.includes(source)) {
      errors.push(
        `findings[${i}].source_skill: must name a skill from the index (${sources.join(", ")})`,
      );
    }
    if (cards === undefined) {
      if (card !== undefined)
        errors.push(`findings[${i}].rule_card: this lens has no rule cards`);
    } else if (typeof card !== "string" || !Object.hasOwn(cards, card)) {
      errors.push(
        `findings[${i}].rule_card: must name a card from the index (${Object.keys(cards).join(", ")})`,
      );
    } else if (source !== cards[card]) {
      errors.push(
        `findings[${i}].source_skill: card ${card} comes from ${cards[card]}, so source_skill must be ${cards[card]}`,
      );
    }
    return errors;
  });
}

export class InvalidFindings extends Error {
  readonly errors: string[];
  constructor(errors: string[]) {
    super(`Findings rejected:\n${errors.map((e) => `- ${e}`).join("\n")}`);
    this.name = "InvalidFindings";
    this.errors = errors;
  }
}

export function buildFindingsFile(
  submission: unknown,
  lens: Lens,
  trace: EngineTrace,
): FindingsFile {
  if (!isRecord(submission))
    throw new InvalidFindings(["submission: must be an object"]);
  const { findings, ...rest } = submission;
  const file = {
    ...rest,
    skill_id: lens.skill_id,
    triggered_by: lens.triggered_by,
    [TRACE_KEY]: trace,
    findings: Array.isArray(findings)
      ? findings.map((f) => (isRecord(f) ? { ...f, [TRACE_KEY]: trace } : f))
      : findings,
  };
  const errors = [...validateFindingsFile(file), ...sourceErrors(file, lens)];
  if (errors.length > 0) throw new InvalidFindings(errors);
  return file as FindingsFile;
}

export function findingsPath(artifactDir: string, skillId: string): string {
  return join(artifactDir, "findings", `${findingsStem(skillId)}.json`);
}

export function writeFindingsFile(
  artifactDir: string,
  file: FindingsFile,
): string {
  const dir = join(artifactDir, "findings");
  mkdirSync(dir, { recursive: true });
  if (realpathSync.native(dir) !== dir) {
    throw new Error(`${dir} is not a real directory path; refusing to write`);
  }
  const path = findingsPath(artifactDir, file.skill_id);
  writeFileSync(path, `${JSON.stringify(file, null, 2)}\n`, {
    encoding: "utf8",
    flag: "wx",
  });
  return path;
}

export type FindingsTarget = {
  confinement: Confinement;
  artifactDir: string;
  lens: { skill_id: string; triggered_by: string[] };
  trace: EngineTrace;
};

export function writeRequestedFindings(
  params: { file_path: string; content: string },
  target: FindingsTarget,
): string {
  const expected = findingsPath(target.artifactDir, target.lens.skill_id);
  if (resolveRequested(params.file_path, target.confinement) !== expected) {
    throw new Error(
      `Write only accepts this review's findings file, not ${params.file_path}`,
    );
  }
  let submission: unknown;
  try {
    submission = JSON.parse(params.content);
  } catch (error) {
    throw new InvalidFindings([`content: not JSON (${String(error)})`]);
  }
  const file = buildFindingsFile(submission, target.lens, target.trace);
  return writeFindingsFile(target.artifactDir, file);
}
