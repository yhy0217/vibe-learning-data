# Reference: finding affected surfaces for Impression Validator alerts

Concrete patterns for pulling the validator SQL, running the impact query, and decoding which
surface/container is affected. Platform-agnostic; once you have a real regression on a specific
surface, continue with `impression-validator-root-cause-analysis`.

## Where things live

- **Validator definitions**: `Faire/datascience` →
  `airflow/dags/sql_validation/definitions/<pod_area>/<entity>/sql/<check>.sql` (e.g.
  `discovery_product_platform/brand/sql/catch_all_brand_impressions_has_required_fields.sql`).
  The ticket links the exact file as **Check SQL**.
- **Runbook**: "Logging Event Validators Runbook" (Notion, under Clearinghouse Failure Runbooks) —
  the `runbook_url` on in-scope checks; page-visit checks use "Monitoring Jira Ticket Runbook".
  Example ticket: `FD-273664`.
- **Airflow DAG**: typically `sql_validation_daily` (Astronomer deployment `dzgnxuxm`).
- **Reporting back**: this skill runs as a Jira automation — post findings as a **comment on the
  ticket** rather than messaging Slack. (The team's `#discovery-logging` channel still exists for
  human follow-up, e.g. confirming an alert is "expected" or requesting a monitor threshold change,
  but the bot's deliverable is the ticket comment.)

## Getting the failing events (don't hand-write the query first)

The validator already has the exact SQL. Get it instead of guessing:

1. **Preferred**: open the ticket's **Check SQL** link → the `.sql` file in `Faire/datascience`.
   It contains the `FAILURE_REASON` `CASE` and the exact `from analytics.kinesis...` source.
2. **Fallback**: ticket → **Airflow DAG** link → Astronomer (request access via `/opal` in Slack if
   needed). Find the failed run for the ticket date (pink box = validation failure; red = different
   failure; adjust the date picker to the ticket creation date). **Logs** tab → copy from
   `Running statement:`. (The Airflow MCP `dag_run_task_logs` works too, but a check's task may be
   `skipped`/paginated in a given run, so the Check SQL link is usually faster.)
3. Run it (or a `COUNT`/`GROUP BY path` variant) in Snowflake against `analytics.kinesis.<table>`.
4. `FAILURE_REASON` = which check failed; the `CASE` maps each reason to a `PARAMETERS[n]`/column.

> Scope to the failure window (around ticket creation), not a fixed 24h/30d. Widen only to classify
> new-vs-pre-existing, using `COUNT`s (DB viewers truncate to 100 rows; wide single-surface scans
> can time out — keep windows to a few days).

> **The Snowflake MCP times out at ~60s.** Multi-day joins against `analytics.kinesis.*` (the parity
> checks in particular) exceed it. Run one query per day and aggregate the counts yourself rather than
> one wide query, and prefer a single-day window plus a per-day onset scan over a multi-day join. A
> timeout is not evidence of anything — do not report a timed-out query as a zero result.

## Validated impact query (FD-350788, BRAND_IMPRESSIONS / missing_brand_surface_container)

```sql
-- Affected surfaces in the ticket window
SELECT path, COUNT(*) AS missing_rows
FROM analytics.kinesis.brand_impressions
WHERE created_at >= '2026-06-17' AND created_at < '2026-06-19'
  AND (brand_surface_container IS NULL OR brand_surface_container = '')
GROUP BY path ORDER BY missing_rows DESC;

-- New-vs-pre-existing for one surface (keep the window narrow)
SELECT DATE_TRUNC('day', created_at) AS day, COUNT(*) AS missing_rows
FROM analytics.kinesis.brand_impressions
WHERE created_at >= '2026-06-14' AND created_at < '2026-06-19'
  AND path = '/category-page/global_browse_recommended_brands'
  AND (brand_surface_container IS NULL OR brand_surface_container = '')
GROUP BY 1 ORDER BY 1;
```

## Shareable link to the SQL run

After running the impact query, produce a link so reviewers can open the exact run (results + query
profile) without re-running it:

1. **Get the query ID (or a ready-made link).** If the Snowflake MCP response already includes a
   shareable result/query URL, use that directly. Otherwise grab the executed statement's query ID
   (e.g. a `query_id` / `queryId` field, or in the result metadata). If neither is returned, run
   `SELECT LAST_QUERY_ID();` in the same session immediately after the impact query.
2. **Build the Snowsight query-detail URL** using that ID:

   ```text
   https://app.snowflake.com/<org>/<account>/#/compute/history/queries/<query_id>/detail
   ```

   `<org>/<account>` are the same identifiers in your own Snowsight browser URL when you open
   Snowflake (the host segment before `#/`). Reuse them verbatim — don't guess. The link opens the
   query in **Query History → query detail**, showing the SQL, results, and profile.

3. **Include the link in the output** next to the affected-surfaces breakdown so the numbers are
   reproducible.

> If your team prefers a saved **worksheet** link instead, save the query as a worksheet and share
> its `…/#/worksheets/<id>` URL — but the query-detail link above is the lowest-friction option and
> ties directly to the run that produced the breakdown.

## Tables and where the source surface is encoded

| Table                                                             | Platform                 | Surface/source location                                                                                                                                                                                      |
| ----------------------------------------------------------------- | ------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `viewport_impressions`, `events`                                  | Client (web/iOS/Android) | **Revamp**: surface=`PARAMETERS[0]`, surface_variant=`PARAMETERS[2]`, container in JSON blob `PARAMETERS[1]`. **Legacy**: context fields `PARAMETERS[0]`, `PARAMETERS[6]`, `PARAMETERS[7]`, `PARAMETERS[8]`. |
| `product_impressions`, `impression_requests`, `brand_impressions` | Backend                  | `path` field. **Not logged when the user is an impersonating employee.**                                                                                                                                     |
| `brand_page_visits`, `product_page_visits`                        | Client (web/iOS/Android) | Flat columns, no `PARAMETERS` array — read the required-field and entry-point/referrer columns named by the Check SQL; slice by `app_os`.                                                                    |
| `product_search_query_process_results`                            | Backend                  | Flat columns, no `PARAMETERS` array and no `path` — slice by the query-source / surface columns the Check SQL selects.                                                                                       |

Common `FAILURE_REASON` values: `missing_created_at`, `missing_visit_id`, `missing_impression_id`,
`missing_request_id`, `missing_context`, `missing_dwell_time`, `missing_max_visibility_percent`,
`invalid_context_format`, `invalid_layout_element_context_format`, plus field-specific ones like
`missing_brand_surface_container` and `missing_surface_view_id`.

For a table not in this list, the Check SQL is the source of truth: its `SELECT` list names the
surface columns and its `FAILURE_REASON` `CASE` names the failing field. The threshold and
classification rules below are table-independent.

## Triage thresholds (is it even a code bug?)

For each {platform + surface + container} slice, compute failing count and failing %:

- **Roughly <100 events, or under the check's own % threshold** → likely spoofed / low-traffic. Fix =
  tune/allow-list in the validator (`Faire/datascience`), not app code. Example datascience PR:
  #43702. Hand off to `impression-validator-fix-pr` (Path B).
- **All from impersonated employees** (backend events on an unlaunched surface) → mute the monitor
  until the surface/container launches. Done.
- **Non-trivial, real users** → it's a code regression. Hand the surface + missing field + platform
  to `impression-validator-root-cause-analysis`.

> `<100` is a rule of thumb only. Checks set their **own** thresholds, and many scale the cutoff by
> event volume per container/surface — so a low-volume surface can trip a % check while a high-volume
> one with the same absolute count does not. Read the real threshold from the Check SQL, and if a
> slice trips only because it is low-volume, that is a threshold-tune case, not a code bug.

## Worked examples (classification)

- **Real regression** — `FD-350788`, `BRAND_IMPRESSIONS` / `missing_brand_surface_container`, surface
  `/category-page/global_browse_recommended_brands`: ~thousands/day, backend, all traffic → real
  regression → root-cause analysis.
- **Low-traffic threshold artifact** — `FD-353828`, `EVENTS` /
  `catch_all_surface_view_events_has_required_fields` / `missing_surface_view_id`, Android · `BOARDS`:
  24 failing / 1,174 total = 2.04%. Only trips because `BOARDS` is low-volume; the same empty
  `surface_view_id` occurs across Android surfaces at ~0.3–0.5% (well under threshold elsewhere).
  <100 events → Path B threshold tune, not a code fix. **Gotcha:** the value was an **empty string**,
  not `NULL` — test `IS NULL OR = ''`, since an `IS NULL`-only query under-counts.
