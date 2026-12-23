import type { KeptFinding, ShadowRow } from "./rows.ts";
import { variantOf } from "./summary.ts";

const LINE_SLACK = 3;

export type Posted = {
  file: string;
  start_line: number;
  end_line: number;
};

export type Today = {
  findings: Posted[];
  // null when the source cannot say (the Snowflake findings table has no verdict)
  approved: boolean | null;
};

export type Comparison = {
  repo: string;
  pr: string;
  head_sha: string;
  variant: string;
  build_url: string;
  today_findings: number;
  today_approved: boolean | null;
  engine_findings: number | null;
  engine_approved: boolean | null;
  overlap: number;
  engine_only: number;
  today_only: number;
};

function near(a: Posted, b: Posted, slack = LINE_SLACK): boolean {
  return (
    a.file === b.file &&
    a.start_line - slack <= b.end_line &&
    b.start_line - slack <= a.end_line
  );
}

// Greedy one-to-one matching, so one engine finding cannot cover two posted ones.
export function overlap(engine: KeptFinding[], today: Posted[]): number {
  const taken = new Set<number>();
  let matched = 0;
  for (const e of engine) {
    const i = today.findIndex((t, idx) => !taken.has(idx) && near(e, t));
    if (i >= 0) {
      taken.add(i);
      matched++;
    }
  }
  return matched;
}

export const todayKey = (repo: string, pr: string, sha: string) =>
  `${repo}#${pr}@${sha}`;

// One comparison per PR head sha, from the best and latest shadow run.
export function compare(
  rows: ShadowRow[],
  todays: Map<string, Today>,
): Comparison[] {
  const latest = new Map<string, ShadowRow>();
  for (const row of rows) {
    if (row.pr === null || row.status === "skipped") continue;
    const key = `${todayKey(row.repo, row.pr, row.head_sha)}|${row.variant}`;
    const seen = latest.get(key);
    const better =
      seen === undefined ||
      (row.status === "ok" && seen.status !== "ok") ||
      (row.status === seen.status && row.build_number > seen.build_number);
    if (better) latest.set(key, row);
  }
  const out: Comparison[] = [];
  for (const [key, row] of latest) {
    // The Snowflake export has rows only for posted findings, so a PR where
    // today's review posted nothing has no entry.
    const today = todays.get(key.slice(0, key.lastIndexOf("|"))) ?? {
      findings: [],
      approved: null,
    };
    const ok = row.status === "ok";
    const matched = ok ? overlap(row.kept, today.findings) : 0;
    out.push({
      repo: row.repo,
      pr: row.pr as string,
      head_sha: row.head_sha,
      variant: row.variant,
      build_url: row.build_url,
      today_findings: today.findings.length,
      today_approved: today.approved,
      engine_findings: ok ? row.findings_kept : null,
      engine_approved: ok ? row.approval : null,
      overlap: matched,
      engine_only: ok ? row.kept.length - matched : 0,
      today_only: ok ? today.findings.length - matched : 0,
    });
  }
  return out.sort((a, b) =>
    `${a.repo}#${a.pr}|${a.variant}`.localeCompare(
      `${b.repo}#${b.pr}|${b.variant}`,
      "en",
      {
        numeric: true,
      },
    ),
  );
}

export type VariantComparison = {
  prs: number;
  engine_failed: number;
  today_findings: number;
  engine_findings: number;
  overlap: number;
  engine_only: number;
  today_only: number;
  // overlap over today's posted findings, and over the engine's kept ones
  overlap_of_today: number | null;
  overlap_of_engine: number | null;
};

export function compareByVariant(
  rows: Comparison[],
): Record<string, VariantComparison> {
  const out: Record<string, VariantComparison> = {};
  for (const r of rows) {
    const g = (out[variantOf(r)] ??= {
      prs: 0,
      engine_failed: 0,
      today_findings: 0,
      engine_findings: 0,
      overlap: 0,
      engine_only: 0,
      today_only: 0,
      overlap_of_today: null,
      overlap_of_engine: null,
    });
    g.prs++;
    if (r.engine_findings === null) {
      g.engine_failed++;
      continue;
    }
    g.today_findings += r.today_findings;
    g.engine_findings += r.engine_findings;
    g.overlap += r.overlap;
    g.engine_only += r.engine_only;
    g.today_only += r.today_only;
  }
  for (const g of Object.values(out)) {
    g.overlap_of_today =
      g.today_findings === 0 ? null : g.overlap / g.today_findings;
    g.overlap_of_engine =
      g.engine_findings === 0 ? null : g.overlap / g.engine_findings;
  }
  return out;
}

function cell(v: number | boolean | null): string {
  if (v === null) return "-";
  if (typeof v === "boolean") return v ? "approve" : "block";
  return String(v);
}

const ratio = (v: number | null) =>
  v === null ? "-" : `${(v * 100).toFixed(0)}%`;

export function comparisonMarkdown(rows: Comparison[]): string {
  const lines = [
    "| repo | PR | head | variant | today findings | today approval | engine kept | engine approval | overlap | engine only | today only |",
    "| --- | ---: | --- | --- | ---: | --- | ---: | --- | ---: | ---: | ---: |",
    ...rows.map(
      (r) =>
        `| ${r.repo} | [${r.pr}](${r.build_url}) | ${r.head_sha.slice(0, 8)} | ${variantOf(r)} | ${r.today_findings} | ${cell(r.today_approved)} | ${cell(r.engine_findings)} | ${cell(r.engine_approved)} | ${r.overlap} | ${r.engine_only} | ${r.today_only} |`,
    ),
    "",
    "| variant | PRs | engine failed | today findings | engine kept | overlap | engine only | today only | overlap of today | overlap of engine |",
    "| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |",
    ...Object.entries(compareByVariant(rows)).map(
      ([name, g]) =>
        `| ${name} | ${g.prs} | ${g.engine_failed} | ${g.today_findings} | ${g.engine_findings} | ${g.overlap} | ${g.engine_only} | ${g.today_only} | ${ratio(g.overlap_of_today)} | ${ratio(g.overlap_of_engine)} |`,
    ),
    "",
    `Overlap: same file and line ranges within ${LINE_SLACK} lines, matched one to one.`,
  ];
  return `${lines.join("\n")}\n`;
}
