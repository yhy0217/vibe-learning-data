# Snowflake Cost Decomposition (snowflake-cost-decomposition)

Decomposes Faire's entire Snowflake bill into a decision-ready workbook: what we spent, who spent it, and ranked recommendations for what to do about it.

Install this only if you work on Snowflake cost. It is deliberately not part of `default-eng`.

## Available Skills

### snowflake-cost-decomposition

Produces a 15-tab Excel workbook: spend by warehouse, owner, workload, query pattern, storage, disk spill and reliability, plus ranked recommendations that each carry a dollar value, a confidence level and a named owner.

**Manual invocation only.** The skill sets `disable-model-invocation: true`, so it never fires on its own. It runs roughly twenty Snowflake queries and produces a large workbook; generating that because someone mentioned Snowflake costs in passing would be wrong. To run it:

```text
/snowflake-cost-decomposition
```

Optionally pass a window in days (defaults to 21):

```text
/snowflake-cost-decomposition 30
```

**For a single cost question** — "why is TRANSFORMING expensive", "what did we spend yesterday", "which DAG costs the most" — do not run this. `skills/snowflake-cost-decomposition/references/queries.sql` has 19 standalone queries you can lift directly.

| Tab                   | Answers                                              |
| --------------------- | ---------------------------------------------------- |
| Start Here            | What this is, how to read it, tab index              |
| Executive Summary     | Headline numbers and the findings that matter        |
| Recommendations       | Ranked actions with value, confidence, effort, owner |
| Full Bill             | Every invoice line, derived unit rates, daily trend  |
| Cost by Warehouse     | Spend, size, settings, idle time                     |
| Warehouse Sensitivity | Tier, cap verdict, P0/P1/P2 mix, blast radius        |
| Idle Analysis         | Compute metered but never used                       |
| Cost by Owner         | Attribution to team or person                        |
| Cost by Workload      | Attribution to Airflow DAG                           |
| Query Patterns        | Most expensive repeating query shapes                |
| Disk Spill            | Queries too big for memory                           |
| Storage               | The quarter of the bill that is not compute          |
| Reliability           | Failure rates and long runners                       |
| Growth Watch          | Week-over-week movement, sustained-growth flags      |
| Method                | Parameters, sources, caveats                         |

## Requirements

- **A Snowflake MCP connection** — available by default; see Installation below.
- A Snowflake role with `SELECT` on `SNOWFLAKE.ACCOUNT_USAGE` and `SNOWFLAKE.ORGANIZATION_USAGE`. Everything is read-only; your permissions govern what it can see.
- `openpyxl`.
- Something to recalculate the workbook's formulas. The bundled `xlsx` skill's `recalc.py` is preferred but is not part of this repo; `soffice --headless --calc --convert-to xlsx` is an equivalent fallback. Skipping recalculation does not corrupt the file — Excel and Sheets compute formulas on open — but anything reading it programmatically sees blank cells.

## Installation

**Claude Code:**

```text
/plugin marketplace add faire/shared-eng
/plugin install snowflake-cost-decomposition@faire-shared-eng
/reload-plugins
```

**Cursor:**

```text
/add-plugin snowflake-cost-decomposition
```

This plugin does **not** ship an MCP server. It uses the Snowflake MCP that is available by default. Run `/mcp` to check it is connected and to authenticate it if it shows "needs authentication". This plugin does not ship its own copy of the server: plugin MCP servers are namespaced `plugin:<plugin>:<server>`, so a bundled copy would register as a separate server and prompt for its own OAuth rather than reusing the existing connection.

### Local development

To try changes before they are merged, from the repo root on your branch:

```text
claude --plugin-dir ./plugins/snowflake-cost-decomposition
```

The local plugin shadows any installed copy, so drop the flag when you are done.

## Design notes

Three decisions worth preserving if you modify this.

**Reconciliation is enforced, not documented.** `scripts/checks.py` runs before a single cell is written and aborts the build on failure. The failure mode of this workbook is not a crash, it is a plausible-looking number that is wrong, which no formula error catches and no reader can detect. The checks assert arithmetic identities that hold when the data is right: daily spend sums to the service-type total, attributed plus idle equals metered compute per warehouse, top-N subtotals cannot exceed their total, tier counts sum to workload counts. It caught a real transcription error the first time it ran. If a check fails, fix the data rather than loosening the check.

**The renderer holds no analysis.** `build_workbook.py` is a pure renderer; every number, finding and recommendation lives in `data.py`. A renderer with last quarter's recommendations baked in produces a workbook that looks current and says the wrong thing.

**Rates are derived, never hardcoded.** Credit and storage rates come from dividing invoiced dollars by metered usage, in one cell every cost column references. Contract rates change at renewal, and an account in overage bills differently from its commitment.

## Layout

```text
plugins/snowflake-cost-decomposition/
├── .claude-plugin/plugin.json
├── .cursor-plugin/plugin.json
├── README.md
└── skills/snowflake-cost-decomposition/
    ├── SKILL.md              # workflow, non-negotiables, formatting
    ├── references/
    │   ├── queries.sql       # all 19 queries, with timeout fallbacks
    │   ├── analysis-rules.md # thresholds, confidence, criticality tiers
    │   ├── tab-spec.md       # per-tab column and content spec
    │   └── context-sources.md
    └── scripts/
        ├── checks.py         # reconciliation; blocks the build on failure
        ├── build_workbook.py # layout and formatting only
        └── data_template.py  # input schema, schema-only placeholders
```

`data_template.py` is schema-only by design: placeholder values, each structure naming the query that fills it. It carries no real spend figures and no individuals' names.

## References

- [Snowflake Data Retention Policy](https://app.notion.com/p/2fb2efb5c25a806e9a0bd6466ed259b6) — cited by the storage recommendations
- `#snowflake-costs` on Slack — where monthly cost reports are posted
