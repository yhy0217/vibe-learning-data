import { readFileSync } from "node:fs";
import { BREADTH_ID } from "./plan.ts";

export type Outcome = "pass" | "changes_needed" | "needs_sme" | "skipped";

export type PoolDecision = {
  id: string;
  skill_id: string;
  keep: boolean;
  reason: string;
};

export type PoolResult = {
  subject: string;
  outcome: Outcome;
  why: string;
  decisions: PoolDecision[];
};

export type Approval = { approve: boolean; reasons: string[] };

type StoredFinding = Record<string, unknown> & { id?: string };

const DROP_REASONS = [
  "pool_reason",
  "conflict_reason",
  "skill_contravention_reason",
  "grader_reason",
  "dedup_reason",
  "filter_reason",
  "grading_outcome",
];

function findingsIn(path: string): StoredFinding[] {
  const parsed = JSON.parse(readFileSync(path, "utf8")) as {
    findings?: unknown;
  };
  if (!Array.isArray(parsed.findings)) {
    throw new Error(`${path}: findings must be a list`);
  }
  return parsed.findings as StoredFinding[];
}

function dropReason(f: StoredFinding): string {
  const key = DROP_REASONS.find((k) => typeof f[k] === "string" && f[k] !== "");
  return key === undefined ? "dropped" : `${key}: ${f[key] as string}`;
}

export function poolResultFromFiles(
  subject: string,
  survivingPath: string,
  filteredPath: string,
): PoolResult {
  const kept = findingsIn(survivingPath).map(
    (f): PoolDecision => ({
      id: String(f.id),
      skill_id: String(f.skill_id),
      keep: true,
      reason:
        typeof f.grader_reason === "string" && f.grader_reason !== ""
          ? f.grader_reason
          : "survived dedup, grading and conflict resolution",
    }),
  );
  const dropped = findingsIn(filteredPath).map(
    (f): PoolDecision => ({
      id: String(f.id),
      skill_id: String(f.skill_id),
      keep: false,
      reason: dropReason(f),
    }),
  );
  return {
    subject,
    outcome: kept.length === 0 ? "pass" : "changes_needed",
    why:
      kept.length === 0
        ? "No finding survived."
        : `${kept.length} finding(s) survived.`,
    decisions: [...kept, ...dropped],
  };
}

export function approval(
  pools: PoolResult[],
  failedLenses: string[],
  unresolvedComments: { url?: unknown }[] = [],
): Approval {
  const reasons = [
    ...pools
      .filter((p) => p.outcome !== "pass" && p.outcome !== "skipped")
      .map((p) => `${p.subject}: ${p.outcome}`),
    ...failedLenses
      .filter((id) => id !== BREADTH_ID)
      .map((id) => `lens failed: ${id}`),
    ...unresolvedComments.map((c) => `unresolved comment: ${String(c.url)}`),
  ];
  return { approve: reasons.length === 0, reasons };
}

export type BriefPool = { subject: string; skills: string[]; brief: string };

const OUTCOMES: Outcome[] = ["pass", "changes_needed", "needs_sme", "skipped"];

export function briefPoolPrompt(
  pool: BriefPool,
  rel: (name: string) => string,
): string {
  return [
    `# Review a pool: ${pool.subject}`,
    "",
    pool.brief.trim(),
    "",
    "## Inputs",
    "",
    `- The findings to review: \`${rel(`pools/${pool.subject}/findings.json`)}\`. Each entry has an \`idx\`.`,
    `- The PR: \`${rel("pr.diff")}\`, \`${rel("pr_summary.json")}\` and \`${rel("changed_lines.json")}\`. The working directory is the repository at the PR head.`,
    "",
    "## Output",
    "",
    `Write \`${rel(`pools/${pool.subject}/review.json`)}\` with the Write tool, as one JSON object:`,
    "",
    "```json",
    '{"outcome": "pass | changes_needed | needs_sme | skipped", "why": "<one sentence>", "decisions": [{"idx": 0, "keep": true, "reason": "<one sentence>"}]}',
    "```",
    "",
    "Decide every finding exactly once. The outcome cannot be pass while you keep a finding.",
    "",
  ].join("\n");
}

export function parsePoolReview(
  value: unknown,
  subject: string,
  findings: { id: string; skill_id: string }[],
): PoolResult {
  const errors: string[] = [];
  const v = value as {
    outcome?: unknown;
    why?: unknown;
    decisions?: unknown;
  } | null;
  if (typeof v !== "object" || v === null)
    throw new Error(`${subject}: review must be an object`);
  if (!OUTCOMES.includes(v.outcome as Outcome))
    errors.push(`outcome must be one of ${OUTCOMES.join(", ")}`);
  if (typeof v.why !== "string" || v.why.trim() === "")
    errors.push("why must be a sentence");
  const decisions = Array.isArray(v.decisions) ? v.decisions : [];
  if (!Array.isArray(v.decisions)) errors.push("decisions must be a list");
  const seen = new Set<number>();
  const result: PoolDecision[] = [];
  for (const d of decisions as {
    idx?: unknown;
    keep?: unknown;
    reason?: unknown;
  }[]) {
    const idx = d.idx as number;
    if (!Number.isInteger(idx) || idx < 0 || idx >= findings.length) {
      errors.push(`decision idx ${String(d.idx)} names no finding`);
      continue;
    }
    if (seen.has(idx)) errors.push(`finding ${idx} is decided twice`);
    seen.add(idx);
    if (typeof d.keep !== "boolean")
      errors.push(`finding ${idx}: keep must be true or false`);
    if (typeof d.reason !== "string" || d.reason.trim() === "")
      errors.push(`finding ${idx}: reason must be a sentence`);
    result.push({
      id: findings[idx].id,
      skill_id: findings[idx].skill_id,
      keep: d.keep === true,
      reason: String(d.reason),
    });
  }
  findings.forEach((_, i) => {
    if (!seen.has(i)) errors.push(`finding ${i} has no decision`);
  });
  if (v.outcome === "pass" && result.some((d) => d.keep))
    errors.push("outcome is pass but a finding is kept");
  if (errors.length > 0) throw new Error(`${subject}: ${errors.join("; ")}`);
  return {
    subject,
    outcome: v.outcome as Outcome,
    why: v.why as string,
    decisions: result,
  };
}
