---
name: snowflake-cost-decomposition
description: "Produce the complete Snowflake cost decomposition for Faire: a 15-tab Excel workbook breaking the entire bill down by warehouse, owner, workload, query pattern, storage, disk spill and reliability, with ranked recommendations. MANUAL INVOCATION ONLY - run via /snowflake-cost-decomposition. This skill is never triggered automatically, because it runs ~20 Snowflake queries and produces a large workbook that is wrong to generate unasked. Requires a Snowflake MCP connection. For a single cost question, use references/queries.sql instead."
disable-model-invocation: true
user-invocable: true
argument-hint: "[days, default 21]"
allowed-tools:
  - Read
  - Write
  - Glob
  - Grep
  - AskUserQuestion
  - Bash(python3:*)
  - Bash(ls:*)
  - Bash(mkdir:*)
  - Bash(cp:*)
  - Bash(date:*)
  - mcp__snowflake-oauth__sql_exec_tool
  - mcp__*__sql_exec_tool
metadata:
  product_area: AI_PLATFORM
  id: ec0bd4cb-1ec2-4d03-bbc4-2ae3b2c93895
  version: 3
---

# Snowflake Cost Decomposition

Decomposes a Faire Snowflake account's entire bill and turns it into ranked actions:
what did we spend, who spent it, and what should we do about it.

**This skill is manual-invocation only** (`disable-model-invocation: true`). It runs roughly
twenty Snowflake queries and produces a large workbook, so it should never fire because someone
mentioned Snowflake costs in passing. If you are reading this without the user having explicitly
run `/snowflake-cost-decomposition`, stop and ask whether they want the full workbook.

**Scope check.** This builds the complete 15-tab workbook. It is the wrong tool for a single
cost question. If someone wants to know why one warehouse is expensive or what one DAG costs,
answer that with one query from `references/queries.sql` and stop.

**Window.** Defaults to 21 days. If the user passed an argument (`/snowflake-cost-decomposition 30`),
use that instead and label every tab with the window actually used.

The output is read by non-technical stakeholders as often as by engineers. Getting the
numbers right is table stakes; the value is in the narrative tabs.

## Workflow

Run these in order. Do not skip step 1 or step 5.

1. **Preflight: find a working Snowflake SQL tool, before anything else.** This plugin does not
   ship an MCP server. Look for any connected MCP exposing a SQL execution tool against Faire's
   Snowflake — the tool name varies by client:
   - `mcp__claude_ai_Snowflake_Oauth__sql_exec_tool` (user-level Snowflake connector; observed
     name, it is derived from the connector's display name and can differ)
   - `mcp__snowflake-oauth__sql_exec_tool`
   - any other `sql_exec_tool` pointing at Snowflake. Match on the tool suffix and the server's
     Snowflake identity, never on an exact name from this list.

   If none is connected, **stop immediately** and tell the user, verbatim:

   > This skill needs a Snowflake MCP connection and none is available. Run `/mcp` to check
   > what is connected and to authenticate anything showing "needs authentication".

   If a Snowflake MCP is listed but shows "needs authentication", say so and stop — the OAuth
   flow has to be completed by the user, it cannot be worked around.

   Do not attempt to work around a missing MCP by shelling out to a Snowflake CLI, reading
   cached data, or inventing figures. A cost workbook built from anything other than live
   `ACCOUNT_USAGE` and `ORGANIZATION_USAGE` is worse than no workbook.

   Once the tool is available, run
   `SELECT CURRENT_ACCOUNT(), CURRENT_ROLE(), CURRENT_WAREHOUSE(), CURRENT_DATE()`. If this
   errors on permissions rather than tool availability, the MCP is connected but the role
   lacks `SELECT` on the usage schemas: say so and stop, rather than proceeding with partial
   data. Default window is 21 days; use the user's argument if they passed one.

2. **Run the queries** in `references/queries.sql`, in the order given. Record the raw results.
3. **Handle the timeouts** documented in `references/queries.sql`. `QUERY_HISTORY` at 21 days
   will not complete on a small reporting warehouse. Fall back to the shorter windows noted
   there and label the affected tab.
4. **Gather context** (optional but improves the recommendations materially). See
   `references/context-sources.md`.
5. **Apply the analysis rules** in `references/analysis-rules.md`. These decide what becomes a
   recommendation, what gets flagged, and what is deliberately excluded. Read this before
   writing any narrative.
6. **Build the workbook.** Copy `scripts/data_template.py` to `data.py` and populate it from
   the query results; every structure names the query that fills it and documents its field
   order. Then:

   ```bash
   python3 scripts/checks.py <dir-with-data.py>       # reconcile first
   python3 scripts/build_workbook.py out.xlsx <dir>   # runs checks again, aborts on failure
   ```

7. **Recalculate. This step is not optional.** openpyxl writes formulas as strings with no
   cached values, so until something computes them, every formula cell reads back as `None`
   to pandas, `load_workbook(data_only=True)`, and most previewers. Excel and Google Sheets
   recalculate on open, so a human opening the file sees correct numbers either way; anything
   reading it programmatically does not.

   Preferred, if the bundled `xlsx` skill is available (it is **not** part of this repo):

   ```bash
   python3 <xlsx-skill>/scripts/recalc.py out.xlsx    # recalculates in place, reports errors
   ```

   Fallback with plain LibreOffice, which needs no skill:

   ```bash
   soffice --headless --calc --convert-to xlsx --outdir recalced/ out.xlsx
   ```

   Verify either way: `load_workbook(data_only=True)` on the Executive Summary KPI cell must
   return a number, not `None`.

8. **Fix anything `checks.py` reports.** Do not loosen a check to make it pass. Each one is an
   arithmetic identity that holds when the data is right, so a failure means a real
   transcription error. Recalculate last, and never ship while `recalc.py` reports errors.

## Non-negotiables

**Reconciliation is enforced by `scripts/checks.py`, which the build runs before writing a
single cell.** It exists because the failure mode here is not a crash, it is a plausible-looking
wrong number that no formula error catches and no reader can detect. It caught a real
transcription error the first time it ran. If it fails, fix the data.

`ORGANIZATION_USAGE.USAGE_IN_CURRENCY_DAILY` is the only authoritative source for dollars.
Every other figure must tie to it or carry an explicit note saying why it does not. Among the
identities `checks.py` asserts:

- Sum of daily spend = sum of spend by service type.
- Warehouse compute credits summed from `WAREHOUSE_METERING_HISTORY` land within ~2% of the
  invoiced `WAREHOUSE_METERING` credits. They will not match exactly: the usage view buckets by
  rolling hour, the invoice by calendar day. State the gap, do not hide it.
- Derived credit rate = warehouse metering dollars / warehouse metering credits. If that does
  not come out near the contracted rate, the account is in overage and every forward-looking
  figure needs re-checking. See `references/analysis-rules.md`.
- Per warehouse, attributed credits plus idle credits equals compute credits, by definition.
- Top-N tabs cannot sum to more than the total they are a subset of.
- Tier counts on Warehouse Sensitivity sum to the workload count, and critical plus
  non-production credits sum to the warehouse total.

`checks.py` also re-runs the sustained-growth test and will tell you if something crosses the
threshold, so the flag cannot be silently dropped.

**Never hardcode the credit rate.** Derive it from the invoice view and put it in one labelled
cell that every cost column references. Contracted rates change; a workbook that recalculates
survives that, one with 2.0099 baked into 400 cells does not.

**Compute credits, not total credits.** Warehouse cost columns must use
`credits_used_compute`, not `credits_used`. Total credits include cloud services, which are
almost entirely absorbed by the 10% daily free allowance and so are not billed. Using the total
overstates warehouse cost by ~4%.

**Never invent a criticality tier.** Faire has no formal P0/P1/P2 register for data pipelines.
If the workbook shows tiers, they are assigned by the rule on the Warehouse Sensitivity tab and
must be labelled as assigned, on the tab itself and in Method. Re-verify before each run:
`airflow/include/config/default_args.py` (owner/pillar/pod only),
`airflow/ci_tests/ownership/` (attribution only), Notion. The one real machine-readable signal
is `airflow/dags/sla_monitoring/config.py`, declared SLAs for ~120 DAGs.

**Say which window each number came from.** When spill uses 3 days and cost uses 21, put that
at the top of the tab, not buried in a footnote.

## What the workbook contains

Fifteen tabs, summary first, detail after. Full spec including column lists in
`references/tab-spec.md`.

| #   | Tab                   | Purpose                                                   |
| --- | --------------------- | --------------------------------------------------------- |
| 1   | Start Here            | Cover, how to read it, tab index                          |
| 2   | Executive Summary     | KPI strip, where the money goes, the findings, the asks   |
| 3   | Recommendations       | Ranked actions with value, effort, owner                  |
| 4   | Full Bill             | Every invoice line, derived unit rates, daily spend chart |
| 5   | Cost by Warehouse     | Spend, size, settings, idle, workload counts              |
| 5b  | Warehouse Sensitivity | Tier, cap verdict, P0/P1/P2 workload mix, blast radius    |
| 6   | Idle Analysis         | The metered-minus-attributed gap, worst offenders         |
| 7   | Cost by Owner         | Attribution to team or person                             |
| 8   | Cost by Workload      | Attribution to Airflow DAG, with credits per 1k queries   |
| 9   | Query Patterns        | Most expensive `query_parameterized_hash` values          |
| 10  | Disk Spill            | Spill-to-scan ratios by warehouse and by DAG              |
| 11  | Storage               | Active and fail-safe by database                          |
| 12  | Reliability           | Failure rates, timeouts, long runners                     |
| 13  | Growth Watch          | Week-over-week movement and sustained-growth flags        |
| 14  | Method                | Parameters, source tables, caveats, related material      |

## Writing the narrative tabs

The data tabs are mechanical. The Executive Summary and Recommendations are where this
succeeds or fails.

- **Lead with the number, then the diagnosis.** "One pipeline is 16% of all attributed compute"
  beats "Feature store optimisation opportunity".
- **Every claim carries its evidence inline.** A recommendation that says "significant savings
  available" is worthless. Say "18,164 credits, $36,507, over 21 days".
- **Separate cost problems from volume problems.** A workload running 600,000 cheap queries is
  not the same finding as one running 11,000 expensive ones, even at similar totals. The
  credits-per-1k-queries column exists to make that visible.
- **Report only open work, and verify "fixed" before believing it.** Do not include findings
  about problems already solved. But a metric moving the right way is not proof anything was
  done: check the object's state (`is_transient`, the live parameter, the merged PR) before
  dropping a recommendation. Where a past fix explains an odd number, keep the data row and
  drop the commentary.
- **Do not overclaim.** If $193k of idle is real but only $27k is safely recoverable, say both
  numbers. An inflated headline that collapses under scrutiny costs more credibility than the
  saving is worth.
- **Name an owner for every recommendation**, even if that owner is "unassigned". An
  unassigned finding is a real state; a findings list with no owners is not actionable.
- **Give every recommendation a confidence level, and make it about the saving, not the
  diagnosis.** HIGH = the mechanism is deterministic and the number survives an audit.
  MEDIUM = the cost is measured but the size of the recovery depends on a decision nobody has
  made. LOW = a real problem with no defensible number on fixing it yet. N/A = no saving
  claimed. Say in one line _why_ it has that level. A large MEDIUM should lose to a smaller
  HIGH, and the confidence column is what lets a reader see that.

## Formatting

Match the conventions in `scripts/build_workbook.py`; it already implements all of this.

- Arial throughout. Muted earth palette. Slate `3A4A5C` headers and `5A7184` section bands are
  the **only** two fills that carry white text; both clear 7:1 contrast.
- Everywhere else, pale fill plus its own dark ink: terracotta `F0DCD5` on `8C3A28` is the
  problem, sand `F7EBD6` on `8A6320` is worth a look, sage `E2EADB` on `4C6340` is healthy.
  **Never white text on a pale or mid-tone fill** — it was the main legibility complaint on the
  first version. Saturated red/amber with white text is specifically out.
- Apply the fill to the cell carrying the judgement (a ratio, a percentage), not the whole row,
  or the sheet becomes unreadable.
- No frozen panes. Gridlines off. Banded rows.
- Number formats: `$#,##0` money, `0.0%` percentages stored as fractions, `0.0x` ratios.
- Totals rows in amber fill so the eye finds them.
- The input cell on Method is dark blue `1F4E79` on pale blue `E8EEF4`. Yellow highlight is the
  usual convention for "edit here" but reads badly on screen next to this palette.
- The cover carries no "who it is for" paragraph. It reads as filler next to the tab index.

## Architecture: the renderer holds no analysis

`scripts/build_workbook.py` is a pure renderer. Every number, finding,
recommendation, per-row comment and footnote lives in `data.py`. This is not
tidiness — a renderer with last month's recommendations baked in produces a
workbook that looks current and says the wrong thing, and the reader has no way
to tell.

```text
scripts/
  data_template.py    copy to data.py, populate, never edit in place
  checks.py           reconciliation; the build refuses to run if it fails
  build_workbook.py   layout and formatting only
```

Narrative carries **semantic severity tokens**, never colours: `"high"`,
`"watch"`, `"healthy"`, `"neutral"`. The renderer maps them to the palette, so
a palette change never means editing analysis and analysis never encodes hex.

If you find yourself typing a warehouse name, a person, or a dollar figure into
`build_workbook.py`, it belongs in `data.py` instead.

## Common failure modes

- **Editing the renderer to change wording.** Narrative belongs in `data.py`. The renderer is
  shared across every run of this skill; a sentence typed into it becomes a lie next month.
- **Loosening a failing check.** Each one is an arithmetic identity. A failure means the data is
  wrong, not the check.
- **Referencing the wrong row after a helper function.** The layout helpers advance the row
  counter by varying amounts. Verify a handful of cross-sheet formulas resolve to the values you
  expect before building out the rest, and re-verify after inserting any row.
- **Summing a range that includes the total row.** Doubles the total, recalculates cleanly, and
  looks plausible. `build_workbook.py` now aborts on this via `audit_sum_ranges()`, but check the
  headline KPI against the raw query result anyway.
- **Hardcoding a figure in the renderer.** Every number, count and sample window belongs in
  `data.py`. A figure typed into `build_workbook.py` renders as fact next month against data it
  no longer describes. An audit of one run found ten of them, including unit rates divided by a
  previous window's denominators.
- **Assuming `TABLE_STORAGE_METRICS` will return.** It routinely times out. Use
  `DATABASE_STORAGE_USAGE_HISTORY` for database-level figures.
- **Treating `LIMIT n` output as complete.** State that a tab shows the top n and what share of
  the total that represents.
