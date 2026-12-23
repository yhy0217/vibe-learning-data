import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { parseArgs } from "node:util";
import { BuildkiteClient } from "./shadow/buildkite.ts";
import { collectRows, parseSince } from "./shadow/collect.ts";
import {
  compare,
  comparisonMarkdown,
  todayKey,
  type Today,
} from "./shadow/compare.ts";
import { summarize, summaryMarkdown } from "./shadow/summary.ts";
import { GithubTodays, todaysFromExport } from "./shadow/today.ts";

const USAGE = `Usage: node src/collect-shadow.ts --since 24h --out DIR
         [--org SLUG] [--todays-file FILE] [--github-owner OWNER]

Collects the pi review engine's shadow runs from the dev-*-faire-review-pi-shadow
Buildkite pipelines and writes to --out: runs.jsonl, summary.json, summary.md,
and, when today's review is available, comparison.jsonl and comparison.md.

Environment: BUILDKITE_API_TOKEN (read_builds, read_artifacts).
Today's review comes from one of:
  --todays-file    a CSV or JSON export of sql/todays-review-findings.sql
  GITHUB_TOKEN     faire-review[bot] comments and reviews, read from GitHub
                   (repo owner from --github-owner, default Faire)
Without either, the comparison is skipped.`;

const { values } = parseArgs({
  options: {
    since: { type: "string" },
    out: { type: "string" },
    org: { type: "string" },
    "todays-file": { type: "string" },
    "github-owner": { type: "string", default: "Faire" },
    help: { type: "boolean" },
  },
});

function fail(message: string): never {
  console.error(`${message}\n\n${USAGE}`);
  process.exit(2);
}

if (values.help) {
  console.log(USAGE);
  process.exit(0);
}
if (values.since === undefined || values.out === undefined) {
  fail("--since and --out are required");
}
const token = process.env.BUILDKITE_API_TOKEN;
if (token === undefined || token === "") fail("BUILDKITE_API_TOKEN is not set");

const out = values.out;
const log = (message: string) => console.error(message);
const rows = await collectRows({
  client: new BuildkiteClient({ token }),
  org: values.org,
  since: parseSince(values.since, new Date()),
  log,
});

mkdirSync(out, { recursive: true });
writeFileSync(
  join(out, "runs.jsonl"),
  rows.map((r) => JSON.stringify(r)).join("\n") + (rows.length ? "\n" : ""),
);
const summary = summarize(rows);
writeFileSync(
  join(out, "summary.json"),
  `${JSON.stringify(summary, null, 2)}\n`,
);
writeFileSync(join(out, "summary.md"), summaryMarkdown(summary));
log(`${rows.length} rows written to ${out}`);

let todays: Map<string, Today> | undefined;
const file = values["todays-file"];
if (file !== undefined) {
  todays = todaysFromExport(readFileSync(file, "utf8"), file.endsWith(".json"));
} else if (process.env.GITHUB_TOKEN) {
  const github = new GithubTodays({
    token: process.env.GITHUB_TOKEN,
    owner: values["github-owner"] as string,
  });
  todays = new Map();
  for (const row of rows) {
    if (row.pr === null || row.status === "skipped") continue;
    const key = todayKey(row.repo, row.pr, row.head_sha);
    if (!todays.has(key)) {
      todays.set(key, await github.forPr(row.repo, row.pr, row.head_sha));
    }
  }
}
if (todays === undefined) {
  log("No --todays-file or GITHUB_TOKEN: comparison skipped");
} else {
  const comparison = compare(rows, todays);
  writeFileSync(
    join(out, "comparison.jsonl"),
    comparison.map((c) => JSON.stringify(c)).join("\n") +
      (comparison.length ? "\n" : ""),
  );
  writeFileSync(join(out, "comparison.md"), comparisonMarkdown(comparison));
  log(`${comparison.length} PR comparisons written`);
}
