---
name: mc-prevent-review
description: >-
  Review a PR that changes warehouse SQL (dbt models, Airflow SQL that builds
  Snowflake tables) or a backend MySQL migration (`.sqm`) for downstream data
  impact, using Monte Carlo lineage, active alerts, and monitor coverage.
  Adapted from Monte
  Carlo's Prevent skill for a post-PR review. Use when asked to "run MC
  Prevent", "check Monte Carlo impact", "what breaks downstream if I change
  this table", or "is this column drop safe". Posts non-blocking inline
  findings.
include_summary: false
metadata:
  product_area: MONTE_CARLO
  id: e833b013-66fd-4ad9-a533-d16d0861ca87
  version: 2
file_review_triggers:
  - "**/*.sql"
  - "**/db/migration/**/*.sqm"
  - "infra/terraform/data_engineering/snowflake/core/files/tables_analytics.yaml"
  - "infra/terraform/data_engineering/snowflake/core/files/views_analytics.yaml"
scope_filter:
  paths:
    - "**/*.sql"
    - "**/db/migration/**/*.sqm"
    - "infra/terraform/data_engineering/snowflake/core/files/tables_analytics.yaml"
    - "infra/terraform/data_engineering/snowflake/core/files/views_analytics.yaml"
---

# Monte Carlo Prevent review

Given a PR that changes how a warehouse table or view is built, or alters a
backend MySQL table that is replicated to Snowflake, find out
from Monte Carlo what depends on it, whether it is already unhealthy, and
which monitors watch it. Flag only changes that can plausibly break or
silently change data for downstream consumers.

This is Monte Carlo's
[Prevent skill](https://github.com/monte-carlo-data/mc-agent-toolkit/tree/main/skills/prevent)
(its "change impact assessment" workflow), adapted to run after the PR is
open instead of before an edit. It does not generate validation queries,
run anything in a sandbox, or create monitors.

`data-impact-check` covers backend/frontend behaviour changes that reach
`canonical.*` and the LTV pipeline. This skill covers changes to the SQL
that builds tables and to the schema of replicated MySQL tables. Do not
re-raise a `data-impact-check` concern here.

## Monte Carlo tools

Use only these five read-only tools. At runtime they are prefixed by the
server name (`mcp__montecarlo__search`, and so on).

| Tool                | Use                                                                                                                         |
| ------------------- | --------------------------------------------------------------------------------------------------------------------------- |
| `search`            | Resolve a table name to its MCON (`asset_types=["tables"]`), or get `is_key_asset` for a batch of MCONs (`mcons=[...]`).    |
| `get_asset`         | `is_key_asset`, `importance_score`, `table_stats` (reads per active day), `domains`. Pass `include=["fields"]` for columns. |
| `get_asset_lineage` | `direction="DOWNSTREAM"`, `hops=1`; up to 12 MCONs and 500 edges per call.                                                  |
| `get_alerts`        | `table_mcons`, `statuses=["NOT_ACKNOWLEDGED"]`, `created_after` = 7 days ago, `created_before` = now (ISO 8601).            |
| `get_monitors`      | `mcons=[...]`; check whether a monitor watches a changed column or metric.                                                  |

If a call fails or the tools are unavailable, emit no findings. Never
report a Monte Carlo outage on the PR.

## Workflow

### 1. Find the changed warehouse objects

For each changed `.sql`, `.sqm`, or Snowflake table/view YAML file in the
review set, work out which
table or view it builds or alters and what kind of change it is. Read
`references/resolving-tables.md` for how Faire's repos name their targets.

Classify each change:

- **Breaking**: drops or renames an output column; changes a column's type
  or meaning; changes the grain or unique key; changes a filter, join, or
  `WHERE` so rows are added, removed, or duplicated; renames, moves, or drops
  the table; changes a constant or threshold that changes output values.
  For a migration: `DROP COLUMN`, `RENAME COLUMN`, `CHANGE`/`MODIFY` that
  changes a type or nullability, `DROP TABLE`, `RENAME TABLE`.
- **Additive**: adds a new column or a new table, with existing columns
  unchanged. For a migration, also `ADD INDEX` and other changes that do
  not alter columns.
- **No-op**: formatting, comments, aliases, or a refactor that produces the
  same output.

Only breaking changes continue to step 2. Stop for additive and no-op
changes. A brand-new table has no downstream dependents yet.

### 2. Resolve each table in Monte Carlo

Call `search(query="<table_name>", asset_types=["tables"])`. Monte Carlo
names tables `database:schema.table`, lowercase (for example
`analytics:canonical.brand_orders`). Pick the result whose `database`,
`schema` and `table_name` all match the target from step 1, in the
`snowflake` warehouse.

For a migration, assess the table's Snowflake copy, not the MySQL table:
Monte Carlo tracks no lineage out of `faire-backend-production`. The
reference file says how to find and confirm the copy.

Never ask anyone to choose. If more than one result still matches, say so in
the finding and lower confidence. If nothing matches, the table is not
catalogued: treat it as `NONE`.

### 3. Gather the blast radius

For the resolved MCONs:

1. `get_asset(mcon=...)`: key-asset flag, importance, reads per active day.
2. `get_asset_lineage(mcons=[...], direction="DOWNSTREAM", hops=1,
limit=500)`: direct dependents. Pass at most 12 changed MCONs per call,
   and page each call with `offset` while `has_more` is true. Then pass the dependents' MCONs to `search(mcons=[...], limit=100)`,
   in batches of 100, to get `is_key_asset` for every dependent, including
   BI reports. Do not sample: one key-asset dependent decides HIGH.
3. `get_alerts(...)` on the changed table and its key dependents: unacknowledged
   alerts from the last 7 days.
4. `get_monitors(mcons=[...])`: monitors on the changed table, and which of
   them watch a changed column, metric, or row count.

For dropped or renamed columns, also look for references to the column in
downstream SQL you can reach: `grep` the PR's repo and use
`github-remote` `search_github_code` for the downstream table names in `cdm`
and `datascience`. Monte Carlo lineage is the source of truth for
dependents; code search only confirms column use.

### 4. Assign a tier

Apply these rules in order and stop at the first that matches:

1. **NONE**: the change is additive or no-op, or the table is not in Monte
   Carlo.
2. **NONE**: lineage shows no downstream dependents and code search found no
   downstream reference to a dropped or renamed column. This holds even when
   the changed table is a key asset or heavily read.
3. **HIGH**: a direct dependent is a key asset, the changed table is a key
   asset, the table has more than 50 reads per active day, or a downstream
   query references a dropped or renamed column.
4. **MEDIUM**: every other breaking change with downstream dependents.

Monitors on the changed columns and unacknowledged alerts on the table or
its dependents do not change the tier. Name them in the finding: a monitor
may alert on the intended change, and the author should not ship on top of
an open incident without knowing.

## Output

### Findings

Emit one finding per breaking change with tier HIGH or MEDIUM. Anchor it on
the changed line that causes the break (for a dropped column, the nearest
changed line in that `SELECT`). The description says:

- what changes and which direct dependents are affected, naming any key
  assets;
- the evidence: MCON, key-asset flag, reads per active day, referencing
  query;
- unacknowledged alerts from the last 7 days on the table or its
  dependents, if any;
- monitors that watch a changed column, metric, or row count, if any.

Confidence, on the orchestrator's 0.0–1.0 scale:

| Situation                                                             | Confidence |
| --------------------------------------------------------------------- | ---------- |
| HIGH; table resolved exactly; dependent or column reference confirmed | 0.8–0.9    |
| HIGH; table match ambiguous, or column use inferred from lineage only | 0.6–0.7    |
| MEDIUM                                                                | 0.4–0.6    |

Severity: 0.8 for HIGH with a key-asset dependent, 0.6 for other HIGH, 0.4
for MEDIUM.

For NONE, emit no findings.

## Anti-patterns

- **Flagging by popularity alone.** A key asset with a no-op or additive
  change is NONE. So is one with no lineage dependents and no downstream
  reference to a dropped or renamed column.
- **Inventing dependents.** If `get_asset_lineage` returns no relationships,
  there are none to report. Absence of lineage is not evidence of use.
- **Treating a monitor as the risk.** A monitor that will alert on an
  intended change is context in the breaking change's finding, never a
  finding of its own.
- **Re-raising open alerts as findings.** Alerts are context in the breaking
  change's finding, never a finding of their own.
- **Reviewing non-warehouse SQL.** Test fixtures, ad-hoc analysis, and
  query files that do not build a table are out of scope.
- **Asking the author to run something.** This review is read-only and the
  author is not in the loop; state what you found.
