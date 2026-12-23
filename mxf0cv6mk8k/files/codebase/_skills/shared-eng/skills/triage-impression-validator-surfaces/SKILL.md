---
name: triage-impression-validator-surfaces
description: >
  Use when an event-logging data-quality Jira ticket from the sql_validation_daily DAG needs to be
  triaged into which surfaces are affected and what field or counterpart event is missing — e.g. "I
  was assigned this impression logging issue: <link>, what's broken?" or "triage this validator
  alert for me". Covers every logging check in that DAG: required-fields, parity/matching,
  surface-view, page-visit, and search-query-result logging. Runs the validator's own SQL in
  Snowflake and classifies each failing slice as spoofed traffic vs. real regression. Step 1 of 3,
  before impression-validator-root-cause-analysis. Not for the DAG's non-logging checks, runtime
  stack-trace bugs (→ backend-rca-generalist), or CI failures (→ classify-ci-failure).
metadata:
  id: 4ccac633-f08f-48eb-a77c-29e00305565f
  version: 2
  product_area: PRODUCT_TILE
---

# Find the affected surfaces for a logging validator alert

This is **step 1 of a three-skill workflow** for event-logging data-quality alerts (Jira tickets from
the Discovery SQL-validation framework reporting that a logged event is missing a required field or
its matching counterpart). "Impression validator" in these skill names is historical — the workflow
covers every logging check in `sql_validation_daily`, impressions included:

1. **triage-impression-validator-surfaces** (this skill) — run the validator's SQL, find the
   affected surfaces/containers, and identify which required field is missing. Classify each slice
   as spoofed traffic vs. real regression.
2. `impression-validator-root-cause-analysis` — for real regressions, trace the emitting code and
   find the introducing PR.
3. `impression-validator-fix-pr` — implement the fix and open the PR.

This skill stops once you know **where** the failure is and **what** is missing. Hand real
regressions to `impression-validator-root-cause-analysis`.

## Prerequisites

- **The Snowflake MCP is required.** This skill's core step is running the validator's impact query
  against `analytics.kinesis.*` in Snowflake, so an authenticated Snowflake MCP server must be
  connected before you start. Without it you cannot quantify impact, classify spoofed-vs-regression,
  or produce the shareable link to the run — the rest of the workflow depends on those numbers.
  - Verify the Snowflake MCP is connected and its query tool (e.g. `snowflake_query`) is available.
    If it's missing or in an error state, stop and ask the user to connect/authenticate it first (in
    Cursor: add the Snowflake MCP and complete its login; for cloud agents it needs a non-interactive
    credential rather than browser OAuth). Don't substitute hand-run SQL or guess at counts.
- Access to the Jira ticket (or its details) and to the validator definition in `Faire/datascience`
  (the **Check SQL** link) or the Airflow/Astronomer run logs.

This skill runs as a **Jira automation**: it is triggered by the validator ticket, and it reports
back by **posting its investigation as a comment on that ticket** (via the Jira/Atlassian MCP or the
automation's comment action) — it does not message Slack. See the Output section.

Reference runbook: "Logging Event Validators Runbook" (Notion) — the `runbook_url` carried by
in-scope checks; the page-visit checks use "Monitoring Jira Ticket Runbook". Validator definitions
live in `Faire/datascience` under `airflow/dags/sql_validation/definitions/`, spread across
`brand_listing`, `browse`, `discovery_product_platform`, `evaluate`, `inspire`,
`logging_monitoring`, `retailer_order_placement`, and `retailer_pos_integrations`.

## When to use this skill

Use when a Jira ticket reports an **event-logging validator failure**. The in-scope check families:

- **Required fields** — `*_has_required_fields` / `*_have_required_fields` on `events`,
  `viewport_impressions`, `product_impressions`, `impression_requests`, `brand_impressions`
  (bookend-event variants included), flagging `missing_request_id`, `missing_context`,
  `missing_visit_id`, `missing_impression_id`, `invalid_context_format`,
  `missing_brand_surface_container`, etc.
- **Parity / matching** — `*_legacy_match_revamp_*`,
  `*_viewport_impressions_match_product_impressions`, `missing_matching_request_events`,
  `missing_matching_request_viewport_impressions`, `missing_brand_matching_request_events`,
  `missing_brand_matching_impression_events`.
- **Surface view and referrer** — `catch_all_surface_view_events_has_required_fields` (missing
  `surface_view_id` / `dwell_time`), `catch_all_surface_view_events_valid_surfaces` (unknown surface
  token or variant), `missing_search_referrer_type`.
- **Page visits** — `brand_page_visits`, `product_page_visits` on the
  `analytics.kinesis.*_page_visits` tables.
- **Search query results** — `product_search_query_results_has_required_fields` on
  `analytics.kinesis.product_search_query_process_results`.

Confirm the actual check from the failure comments / `idempotenceKey`, not just the ticket title —
the Airflow→Jira integration sometimes mislabels the title with a different check than the one that
failed. Do **not** use for: `sql_validation_daily` checks that are not logging checks (financial,
invoice, order, payment-plan and payout consistency; Insider membership rules; brand-onboarding or
fraud-review state; product-taxonomy spikes; POS referral freshness / row-count floors; fulfillment
and shipping; ML feature coverage such as `origination_feature_coverage`, which reads
`analytics.machine_learning.*` — route those to the check owner); an Airflow task that _crashed_ with
an exception/stack trace (that's a validator-SQL or infra bug — route to the check owner, not this
skill); production runtime defects (→ `backend-rca-generalist`); single-PR CI triage unrelated to a
validator (→ `classify-ci-failure`).

## Hard rules

- **Scope SQL to the ticket/monitor window, not a fixed lookback.** Match the date to the ticket
  creation / failed-run date (the runbook says to adjust the Astronomer date to the ticket date).
  A short recent window (hours–days around the failure) keeps queries fast; widen only when you
  need to classify new-vs-pre-existing, and prefer `COUNT`s over row dumps (viewers truncate at
  100 rows).
- **Prefer the validator's own SQL** (pulled from the Airflow log) over hand-written queries — it
  defines exactly what "missing" means via its `FAILURE_REASON` `CASE` expression.
- **Don't assume the fix is code.** A small failing slice (roughly **<100 events**, or under the
  check's own % threshold, for a platform+surface+container) is usually spoofed/low-traffic.
  **Thresholds are check-specific** and often vary by event volume for a given container/surface —
  read the actual cutoff from the Check SQL rather than relying on a fixed number; `<100` is only a
  rule of thumb.
- **Stop at identification.** This skill produces the affected-surfaces breakdown and a
  classification, not a root cause. Hand real regressions to
  `impression-validator-root-cause-analysis`.

## Monitor-configuration change gate

Avoid changing a validator simply because it fired once. A monitor encodes the current data-quality
contract; frequent threshold changes can hide a new regression and make alerts less actionable.

Request a threshold, allow-list, or mute change only when **all** of these are true:

1. The same {check + platform + surface + container + failure reason} slice has failed in at least
   **three independent monitor runs within 14 days**. This is the minimum recurrence threshold; a
   one-off or two failures should be documented and observed, not changed.
2. The failures are consistently low-volume/spoofed, with no evidence of a genuine code regression.
   Compare daily counts and rates across the 14-day window rather than relying on one aggregate
   count.
3. The validator's existing Check SQL and historical volume support the proposed cutoff. Prefer the
   smallest narrow change: a per-slice minimum-volume gate or a specific documented exclusion,
   rather than a global threshold increase or broad mute.
4. The proposed query still catches a representative high-volume or high-rate failure. Re-run the
   validator/impact query with the proposed rule and retain the Snowflake link as evidence.
5. The check owner agrees. Do not request another configuration change for the same check within
   **30 days** unless a new, separately evidenced failure mode appears.

If these conditions are not met, leave the monitor unchanged. Post the counts, recurrence history,
classification, and the date on which the slice should be reassessed; a later run can re-evaluate the
same evidence. Never use a threshold change to suppress a real regression.

## Workflow

### Phase 1 — Get the failing events from the validator run

1. From the ticket, note the **failing query name** (e.g. `catch_all_brand_impressions_has_required_fields`),
   the **table** (e.g. `BRAND_IMPRESSIONS`), and the **failing field(s)** (the `missing_*` /
   `invalid_*` reasons — check the comments too; one check can fail on multiple reasons).
2. Get the validator's SQL. The ticket links it multiple ways — use whichever you can reach:
   - **Check SQL** link (preferred) → the definition in `Faire/datascience` at
     `airflow/dags/sql_validation/definitions/<pod_area>/<entity>/sql/<check>.sql`. Source of truth
     for the `FAILURE_REASON` `CASE` and what each `PARAMETERS[n]`/column means.
   - **Airflow DAG** link → Astronomer (DAG is typically `sql_validation_daily`). Open the failed
     run for the ticket date, find the check's task, open **Logs**, copy the `Running statement:`
     `select ... from analytics.kinesis...`. The Airflow MCP `dag_run_task_logs` also works, but a
     given check's task can be `skipped`/paginated in a run — the Check SQL link is usually faster.
3. Run the impact query in Snowflake against `analytics.kinesis.<table>` (see `reference.md`),
   scoped to the ticket window. (Tool: the Snowflake MCP; see `snowflake-investigation`.)
4. **Capture a shareable link to the run.** Grab the query ID the Snowflake MCP returns for the
   impact query (or run `SELECT LAST_QUERY_ID();` right after) and build the Snowsight
   query-detail URL so reviewers can open the exact run, results, and query profile. See the
   "Shareable link to the SQL run" section in `reference.md` for the URL format. Include this link
   in the output.
5. Use the `FAILURE_REASON` definition to confirm which field is missing and which
   `PARAMETERS[n]`/column it maps to.

### Phase 2 — Localize the surface, identify the platform, and quantify impact

Decode where the failing events come from (see `reference.md` for the parameter map):

- **Client tables** `viewport_impressions`, `events`: surface/context in `PARAMETERS[0]`, variant in
  `PARAMETERS[2]`, container JSON in `PARAMETERS[1]` (revamp) or context fields `PARAMETERS[6..8]`
  (legacy).
- **Backend tables** `product_impressions`, `impression_requests`, `brand_impressions`: surface in
  the `path` field. (Not logged for impersonating employees.)
- **Page-visit tables** `brand_page_visits`, `product_page_visits`: one row per page visit, already
  flattened — read the check's own required-field columns directly rather than a `PARAMETERS` array,
  and slice by `app_os` plus whichever entry-point/referrer column the check names.
- **Search-query-result table** `product_search_query_process_results`: backend-emitted, one row per
  processed search query. Slice by the check's own dimensions (query source / surface columns); there
  is no `PARAMETERS` array and no `path`.

For any table not listed above, read the Check SQL's `SELECT` list and `FAILURE_REASON` `CASE` to see
which columns carry the surface and the failing field, and group by those. The classification rules
below do not depend on the table.

**Identify the emitting platform for each failing slice** and include it in the breakdown — this is
the single most useful hand-off to step 2, because most impression regressions are **client-side**,
and the platform decides which repo to investigate:

- **Client**: `web` / `iOS` / `Android` — read the `app_os` column on the client tables (`events`,
  `viewport_impressions`); `GROUP BY app_os`. A single-platform failure (e.g. Android only) usually
  means a client bug on that app; all-platform usually points to a shared/backend cause.
- **Backend**: the `path`-based tables (`product_impressions`, `brand_impressions`,
  `impression_requests`) with no `app_os` split.

For each {platform + surface + container} slice, compute **failing count and failing %** with
`COUNT`s. **Always break down by platform and by container as well as surface** — a null/empty
container is a separate failure mode, and `app_os` tells the next step where to look. Classify:

- **Spoofed / low-traffic** (roughly <100 events, or under the check's own threshold — see Hard
  rules): not a code bug. Apply the monitor-configuration change gate. Hand off to
  `impression-validator-fix-pr` for a narrowly scoped threshold/allow-list change only after the
  recurrence minimum and all other gate conditions are met; otherwise record and reassess.
- **Impersonation-only** (backend events, all from impersonated employees on an unlaunched
  surface): recommend muting the monitor until launch. Done.
- **Real regression**: this is a genuine code bug. Optionally widen the window (COUNT per day) to
  confirm it's new and find the onset date, then hand off to
  `impression-validator-root-cause-analysis`.

Attach a **confidence level** (high / medium / low) to each classification with a one-line rationale
(e.g. "high — 14k events/day across all platforms, new since the onset date"; "low — 30 events on one
low-traffic Android surface, could be transient"). The fix step only auto-drafts a code fix at high
confidence.

## Output

**Post the report as a comment on the Jira ticket** (via the Jira/Atlassian MCP or the automation's
comment action) so the investigation lives with the alert. The comment should cover:

- **Affected surfaces** with failing counts/% per {platform + surface + container}
- **Platform** (web / iOS / Android / backend) for each slice — the key input for step 2
- **Missing field / interface** for each slice (the required field the events lack, e.g.
  `brand_surface_container`, `request_id`, `context`)
- **Shareable link to the SQL run** — the Snowsight query-detail URL for the impact query, so
  reviewers can reproduce the numbers (see `reference.md`)
- **Classification** of each slice (spoofed / impersonation-only / real regression) **with a
  confidence level** (high / medium / low) and one-line rationale
- **Next step** per slice:
  - spoofed / low-traffic that meets the monitor-configuration change gate → hand off to
    `impression-validator-fix-pr` for a narrow datascience threshold/allow-list tune on the linked
    Check SQL (example PR in `reference.md`)
  - spoofed / low-traffic that does not meet the gate → leave the monitor unchanged; include the
    recurrence count and reassessment date
  - impersonation-only → mute the monitor until launch
  - real regression → "hand off to `impression-validator-root-cause-analysis` for surface
    `<path>` / field `<field>`"

Stop here. Do not trace the emitting code or implement a fix — those are steps 2 and 3.
