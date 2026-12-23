import { mkdirSync, writeFileSync } from "node:fs";
import { dirname } from "node:path";
import { parseArgs } from "node:util";
import { buildPage } from "./page.ts";

const USAGE = `Usage: node src/page-cli.ts --artifacts DIR --repo NAME --out FILE

Turns one finished engine artifact folder into the JSON the Findings (beta)
page reads (site/index.html). Name the file <repo>_<pr>.json and put it beside
the page's other pages; the page opens it as index.html?p=<repo>_<pr>.

--artifacts  the folder runReview leaves (engine/run.json, pr_summary.json,
             conflict/)
--repo       the repository's name, which the artifact folder does not record
--out        where to write the page JSON`;

const { values } = parseArgs({
  options: {
    artifacts: { type: "string" },
    repo: { type: "string" },
    out: { type: "string" },
    help: { type: "boolean" },
  },
});

if (values.help) {
  console.log(USAGE);
  process.exit(0);
}
for (const name of ["artifacts", "repo", "out"] as const) {
  if (typeof values[name] !== "string" || values[name] === "") {
    console.error(`--${name} is required\n\n${USAGE}`);
    process.exit(2);
  }
}

const page = buildPage(values.artifacts as string, values.repo as string);
mkdirSync(dirname(values.out as string), { recursive: true });
writeFileSync(values.out as string, `${JSON.stringify(page, null, 2)}\n`);
console.log(
  `${values.out}: ${page.lanes.length} lane(s), ${page.findings.length} finding(s) kept, ${page.dropped.length} dropped`,
);
