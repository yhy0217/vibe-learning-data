# Tab specification

Fifteen tabs, summary first. `scripts/build_workbook.py` implements all of this; this file
exists so the structure can be changed deliberately rather than by editing code and hoping.

## 1. Start Here

Cover page. Title, window, two short paragraphs (what this is / how to read it), then a tab
index with a one-line purpose for each and a Narrative / Data / Reference label. No numbers.
Do not add a "who it is for" paragraph: the audience is evident from the tab index and it
reads as filler.

## 2. Executive Summary

- **KPI strip**: total spend, monthly run rate, annualised, compute share, storage share. All
  formulas referencing Full Bill, not typed values.
- **Where the money goes**: compute / storage / QAS / everything else, with 21-day, monthly and
  annualised columns.
- **Findings**: numbered, colour-coded by severity, headline plus one paragraph. The headline
  must contain a number. Include only open problems, never a "what we already fixed" entry.
- **What we are asking for**: who, ask, value. One row per major recommendation.

## 3. Recommendations

One row per recommendation: ID, title, body (what we found and what to do), value, confidence
(level plus a one-line reason, fill-coded), effort, owner. Ranked by expected annual value.
Colour chip on the ID reflects severity. A closing note must explain what confidence means and
that value and confidence should be read together.
Closes with a note on what is deliberately out of scope and why.

## 4. Full Bill

- Every service type from `USAGE_IN_CURRENCY_DAILY`, largest first: cost, % of bill, monthly,
  annualised, usage quantity, plain-English description of what the service is.
- **Derived unit rates** with their arithmetic shown, plus a note on commitment vs overage.
- **Daily spend** table and line chart.

## 5. Cost by Warehouse

Every warehouse that metered credits. Columns: name, size, min/max clusters, auto-suspend,
statement timeout, compute credits, cost, % of compute, idle credits, idle %, workload count,
distinct owners. Idle % cells amber above 25%, red above 40%.
Footnotes must cover: compute vs total credits, the ~2% reconciliation gap, config read live
vs the window, and any timeout marked estimated.

## 5b. Warehouse Sensitivity

Top ~10 warehouses by credits. Columns: warehouse, warehouse tier, cap verdict (CAP / PROTECT),
whether it is in the announced enforcement scope, size, statement timeout, credits, cost,
workload count, P0/P1/P2 counts, critical credits, non-production share, assessment.
Then: a verdict legend, the prior-enforcement context, the tier assignment rules, and a
stated list of the classification's weaknesses.

**A banner at the top must state that no formal tier register exists and these tiers are
assigned by this analysis.** Without it the tab reads as authoritative and it is not.
Non-production share is the cap-headroom signal: it is how much of the warehouse a ceiling can
bite into before it reaches production work.
Do not propose quota levels on this tab. Exposure only.

## 6. Idle Analysis

- **Account gap**: metered compute, attributable, unattributed. Three rows, with cost and
  annualised.
- **Warehouses idling above 25%**, worst first, each with a one-line read.
- **Largest idle in absolute terms**, top 10. This is where the money actually is and it is
  usually a different list from the one above.
- Method note explaining that idle includes the auto-suspend tail and is not all waste.

## 7. Cost by Owner

Top 40 by attributed credits: owner, credits, cost, % of attributed, annualised, queries,
distinct workloads, type (person / team channel / service account / untagged), team, and how
the team was determined. Red fill on duplicate owner strings, amber on untagged.
Footnote must state the team-attribution confidence levels and name the authoritative registry.

## 8. Cost by Workload

Top 40 DAGs: name, owner, primary warehouse, credits, cost, % of attributed, queries, credits
per 1k queries. Red fill on the top row if one workload dominates.

## 9. Query Patterns

Top 30 `query_parameterized_hash`: hash, owner, workload, warehouse, runs, credits, cost, cost
per run. Colour cost-per-run: red above $50, amber above $10.
Footnote must distinguish the two populations in the table — rare-and-expensive (a query-shape
problem worth opening) versus frequent-and-cheap (judge on total cost, not cost per run).

## 10. Disk Spill

- Window banner at the top stating the sample length.
- **By warehouse**: scanned, local spill, remote spill, spill:scan ratio, one-line read.
- **By workload**: the same, ranked by spill. This names the culprit.
- **Explanation** of the top offender's mechanism in plain language, ending with the specific
  question to put to the owning team.

## 11. Storage

By database: active TB, fail-safe TB, fail-safe ratio, % of total, estimated cost, notes.
Then framing blocks covering the lever, the specific table driving growth, and any
small-but-odd ratio worth a cheap fix.
Footnote must state that per-database cost is an allocation, not an invoice line.

## 12. Reliability

Per warehouse: queries, failed, failure rate, timed out, longest query, over 1h, over 4h,
one-line read. Failure rate red above 10%, amber above 5%, green below.
Footnote must separate timeout failures from other failures explicitly.

## 13. Growth Watch

- **Warehouses**: three weekly figures, two growth percentages, net change, read.
- Verdict banner stating whether anything crossed the sustained-growth bar.
- **Owners**: same shape.
- **Drill-down** on any flagged entity, showing which pipelines drive the growth and whether
  they are backfills.

## 14. Method

- **Parameters** table with the credit rate, storage rate and day count as editable input cells
  (dark blue on pale blue) that the rest of the workbook references.
- **Source tables**: which table, which tabs it feeds, why that table and not another.
- **Caveats**: at minimum, mixed sample windows, attribution coverage, owner tag quality,
  Espresso re-attribution, storage allocation, commitment vs overage rates, and what is
  deliberately absent.
- **Related material**: existing Notion docs, relevant PRs, the Slack channel where cost lives.

## Layout conventions

Every data tab: column A is a 3-4 wide spacer, content starts in column B. Title in row 2 with
a subtitle in row 3. Gridlines off. Banded rows. **No frozen panes anywhere** — several tabs
carry stacked sections with their own headers, and a freeze pinned to the first header makes
the lower sections unreadable when scrolled.

Cross-sheet formulas must quote sheet names containing spaces: `='Full Bill'!C6`.

Verify row positions after any layout change. The helpers advance the row counter by different
amounts depending on whether a subtitle is present, and an off-by-one produces a clean recalc
with wrong numbers.
