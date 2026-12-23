# Phase 5.5: Tracking Integrity

The most common false-positive on a STAT_SIG_DOWN result is a tracking regression:
treatment renders a different code path that simply stopped firing the underlying
analytics event. At the metric layer, a tracking gap and a real product regression
are indistinguishable.

Phase 5.5 must run for every in-scope metric **before** Phase 6 classifies the
outcome. If tracking is broken on a metric, that metric is unreliable for
classification regardless of its lift / CI / p-value.

## Step 1: Resolve the underlying event for each metric

Use `eppo:search_eppo_metric` for the metric name. The metadata exposes:

- `eventName` — the canonical analytics event used to compute the numerator.
- `numerator` / `denominator` SQL when available.
- Owning team.

If `eventName` is missing in the MCP response, fall back to GitHub:

```text
github-remote:search_github_code with `repo:Faire/datascience "<metric_name>"`
```

Capture the SQL/YAML definition file path. The event(s) referenced inside it are
the canonical numerator events.

For composite metrics (ratio, conversion rate, sum-of-events) capture every event
that contributes to the numerator AND the denominator.

## Step 2: Find tracking call sites in code

For each event, search across the four product repos:

```text
github-remote:search_github_code with:
  repo:Faire/frontend "<eventName>"
  repo:Faire/backend "<eventName>"
  repo:Faire/ios "<eventName>"
  repo:Faire/android "<eventName>"
```

Heuristics for what counts as a call site:

- Frontend: `track('<eventName>', ...)`, `analytics.track(...)`, `useTrackEvent(...)`,
  `logEvent(...)`.
- Backend: emit/publish helpers in `events/`, `kinesis/`, or `analytics/` modules.
- iOS: `Analytics.log(.<eventName>)` or `Analytics.track(...)`.
- Android: `Analytics.log(...)`, `AnalyticsLogger.track(...)`.

Capture `(repo, path, line)` for each call site. Cross-reference with the
`implementation_prs` from Phase 3 — a call site that is NOT touched by the
rollout PR is unlikely to be the culprit; a call site that IS touched (or the
component containing it is touched) is the prime suspect.

## Step 3: Snowflake event-per-assignment ratio per arm

Given the assignment window from `get_eppo_experiment_results`
(`assignmentStartDate`, `assignmentEndDate`), the FSL `setting_name`, and the
event_key, run:

```sql
WITH assignments AS (
  SELECT
    bucket_name,
    identifier,
    MIN(created_at) AS first_assigned_at
  FROM analytics.kinesis.setting_assignments
  WHERE setting_name = '<SETTING_NAME>'
    AND created_at >= '<assignmentStartDate>'
    AND created_at < '<assignmentEndDate>'
    AND NOT is_pretest
  GROUP BY 1, 2
),
events AS (
  SELECT
    USER_ID,
    RETAILER_ID,
    CLIENT_CREATED_AT
  FROM analytics.kinesis.events
  WHERE EVENT_KEY = '<event_key from metric definition>'
    AND CLIENT_CREATED_AT >= '<assignmentStartDate>'
    AND CLIENT_CREATED_AT < '<assignmentEndDate>'
)
SELECT
  a.bucket_name,
  COUNT(DISTINCT a.identifier) AS distinct_assigned,
  COUNT(*) AS total_events,
  COUNT(DISTINCT e.RETAILER_ID) AS distinct_eventers,
  COUNT(*)::float / NULLIF(COUNT(DISTINCT a.identifier), 0) AS events_per_assignment,
  COUNT(DISTINCT e.RETAILER_ID)::float / NULLIF(COUNT(DISTINCT a.identifier), 0)
    AS reach_per_assignment
FROM assignments a
LEFT JOIN analytics.canonical.retailers r ON r.token = a.identifier
LEFT JOIN events e
  ON e.RETAILER_ID = r.id
  AND e.CLIENT_CREATED_AT >= a.first_assigned_at
GROUP BY 1
ORDER BY 1;
```

Adapt this template to the experiment's identifier type (`retailer_token`,
`user_token`, `session_token`, `visitor_token`). For backend-only events without
a clear client identifier, join on `USER_ID` instead and drop the
`canonical.retailers` step.

For ratio metrics with a separate denominator event, run a second query for the
denominator and report both per-arm ratios.

## Step 4: Classify status

For each metric:

| Status         | Definition                                                                                                                                                                             | Action                                                                                                                            |
| -------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------- |
| `ok`           | `events_per_assignment` ratio for treatment is within 10% of control AND `reach_per_assignment` is within 10%.                                                                         | Metric is reliable for classification.                                                                                            |
| `tracking_gap` | Treatment ratio is materially below control (>10% relative drop) AND assignment counts are healthy AND no Phase 5 metric-definition change explains it.                                | Metric is UNRELIABLE. Do NOT classify it as a regression. Set `top_hypothesis: tracking_gap`, `recommended_action: HOLD_AND_FIX`. |
| `inconclusive` | Sample size is too small to detect a 10% gap (each arm has fewer than ~1,000 events), the event is not findable in code, or the metric is composite and we couldn't isolate one event. | Note the limitation in `tracking_validation.notes`. Do not classify the metric as a regression with HIGH confidence.              |

Treat `tracking_gap` as a strict gate: if the primary metric has
`status: tracking_gap`, the Phase 6 outcome is effectively `HOLD_AND_FIX` even if
the lift looks negative. The negative is an artifact.

## Step 5: Output

Populate `tracking_validation` in the output contract — one entry per in-scope
metric. Always include event_name (or null with a note), call sites, per-arm event
counts, per-arm assignment counts, ratio by arm, status, and notes.

When `status: tracking_gap` for any metric, surface this as the top entry of the
readout's `*Other Insights*` bullet under `*Learnings & Next Steps*`, e.g.:

```text
- Tracking integrity: BROKEN on `<metric_name>` (treatment fires `<event>` 0.31
  per assignment vs control 0.78). Hold ship; fix tracking, then rerun.
```

## Edge cases

- **Backend metrics**: if the metric is purely backend (e.g. `Order Confirmed`),
  call-site search across iOS/Android is irrelevant. Skip those repos and rely on
  backend + Snowflake counts only.
- **Speed scores**: UPLT/CLS/INP scores are computed from RUM, not a discrete
  event. Skip Phase 5.5 for these metrics; rely on Datadog RUM in Phase 7.4.
- **Conversion rate metrics**: when the denominator event itself diverges between
  arms (e.g. fewer treatment users reach checkout), the rate metric can still be
  unreliable. Check both numerator and denominator and call this out explicitly.
- **Identifier mismatch**: if the assignment table uses `retailer_token` but the
  event table only has `USER_ID`, you must join through `analytics.canonical.retailers`
  or `analytics.canonical.users`. Document the join and the risk in `notes`.
