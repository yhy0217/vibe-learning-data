import type { ShadowRow } from "./rows.ts";

export type Group = {
  runs: number;
  skipped: number;
  failed: number;
  failures_by_reason: Record<string, number>;
  cost_p50: number | null;
  cost_p90: number | null;
  cost_total: number;
  cache_write_share: number | null;
  findings_per_run: number | null;
  approval_rate: number | null;
  verdict_agreement_rate: number | null;
};

export type Summary = {
  overall: Group;
  by_repo: Record<string, Group>;
  by_variant: Record<string, Group>;
  by_repo_variant: Record<string, Group>;
};

const NO_VARIANT = "(none)";
export const variantOf = (r: { variant: string }) =>
  r.variant === "" ? NO_VARIANT : r.variant;

// Nearest-rank percentile.
function percentile(values: number[], p: number): number | null {
  if (values.length === 0) return null;
  const sorted = [...values].sort((a, b) => a - b);
  const rank = Math.ceil((p / 100) * sorted.length);
  return sorted[Math.max(0, rank - 1)] as number;
}

const sum = (values: number[]) => values.reduce((a, b) => a + b, 0);

function summarizeGroup(rows: ShadowRow[]): Group {
  const real = rows.filter((r) => r.status !== "skipped");
  const failures: Record<string, number> = {};
  for (const r of real) {
    if (r.status === "failed") {
      const reason = r.failure_reason ?? "unknown";
      failures[reason] = (failures[reason] ?? 0) + 1;
    }
  }
  const costs = real.flatMap((r) => (r.cost_usd === null ? [] : [r.cost_usd]));
  const priced = real.filter((r) => r.cache_write_tokens !== null);
  const written = sum(priced.map((r) => r.cache_write_tokens as number));
  const allTokens = sum(
    priced.map(
      (r) =>
        (r.input_tokens ?? 0) +
        (r.output_tokens ?? 0) +
        (r.cache_read_tokens ?? 0) +
        (r.cache_write_tokens ?? 0),
    ),
  );
  const ok = real.filter((r) => r.status === "ok");
  const withFindings = ok.filter((r) => r.findings_kept !== null);
  const withApproval = ok.filter((r) => r.approval !== null);
  const compared = sum(ok.map((r) => r.verdicts_compared ?? 0));
  return {
    runs: real.length,
    skipped: rows.length - real.length,
    failed: real.length - ok.length,
    failures_by_reason: failures,
    cost_p50: percentile(costs, 50),
    cost_p90: percentile(costs, 90),
    cost_total: sum(costs),
    cache_write_share: allTokens === 0 ? null : written / allTokens,
    findings_per_run:
      withFindings.length === 0
        ? null
        : sum(withFindings.map((r) => r.findings_kept as number)) /
          withFindings.length,
    approval_rate:
      withApproval.length === 0
        ? null
        : withApproval.filter((r) => r.approval).length / withApproval.length,
    verdict_agreement_rate:
      compared === 0
        ? null
        : sum(ok.map((r) => r.verdicts_agreed ?? 0)) / compared,
  };
}

function groupBy(
  rows: ShadowRow[],
  key: (r: ShadowRow) => string,
): Record<string, Group> {
  const keys = [...new Set(rows.map(key))].sort();
  return Object.fromEntries(
    keys.map((k) => [k, summarizeGroup(rows.filter((r) => key(r) === k))]),
  );
}

export function summarize(rows: ShadowRow[]): Summary {
  return {
    overall: summarizeGroup(rows),
    by_repo: groupBy(rows, (r) => r.repo),
    by_variant: groupBy(rows, variantOf),
    by_repo_variant: groupBy(rows, (r) => `${r.repo} / ${variantOf(r)}`),
  };
}

const usd = (v: number | null) => (v === null ? "-" : `$${v.toFixed(2)}`);
const pct = (v: number | null) =>
  v === null ? "-" : `${(v * 100).toFixed(0)}%`;
const num = (v: number | null) => (v === null ? "-" : v.toFixed(1));

function table(title: string, groups: [string, Group][]): string[] {
  const line = (name: string, g: Group) =>
    `| ${name} | ${g.runs} | ${g.failed} | ${usd(g.cost_p50)} | ${usd(g.cost_p90)} | ${usd(g.cost_total)} | ${pct(g.cache_write_share)} | ${num(g.findings_per_run)} | ${pct(g.approval_rate)} | ${pct(g.verdict_agreement_rate)} |`;
  return [
    `### ${title}`,
    "",
    "| name | runs | failed | cost p50 | cost p90 | cost total | cache-write share | findings kept/run | approval rate | grader/verify agreement |",
    "| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |",
    ...groups.map(([name, g]) => line(name, g)),
    "",
  ];
}

export function summaryMarkdown(summary: Summary): string {
  const lines = [
    ...table("Overall and by repo", [
      ["**all**", summary.overall],
      ...Object.entries(summary.by_repo),
    ]),
    ...table("By variant", Object.entries(summary.by_variant)),
    ...table("By repo and variant", Object.entries(summary.by_repo_variant)),
    `Runs exclude ${summary.overall.skipped} job(s) where the engine wrote nothing (PR not sampled).`,
    "Cache-write share is cache-write tokens over all tokens. Agreement is over findings that both the grader and the verify step judged.",
  ];
  const reasons = Object.entries(summary.overall.failures_by_reason);
  if (reasons.length > 0) {
    lines.push("", "Failures by reason:", "");
    for (const [reason, n] of reasons) lines.push(`- ${reason}: ${n}`);
  }
  return `${lines.join("\n")}\n`;
}
