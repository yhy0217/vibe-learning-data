# Additional Checks (Pre-Handoff)

When `generate_hypotheses` finishes Phase 7 with no hypothesis at HIGH confidence,
walk this checklist BEFORE recommending `NEEDS_HUMAN_RCA`. Each check exercises a
combination of tools we already have (Eppo MCP, Snowflake MCP, GitHub remote,
Datadog, PostHog, Notion). Many of them have caught real issues that the standard
8-hypothesis taxonomy missed.

Stop walking the moment one check produces a HIGH-confidence signal — re-run the
relevant Phase 7 hypothesis with the new evidence and finalize.

## Eppo + Snowflake

### 1. Eppo↔Snowflake assignment reconciliation

Compare Eppo's `assignmentCount` per variation against Snowflake's
`analytics.kinesis.setting_assignments` row count for the same window.

```sql
SELECT bucket_name, COUNT(DISTINCT identifier) AS distinct_assigned
FROM analytics.kinesis.setting_assignments
WHERE setting_name = '<SETTING_NAME>'
  AND created_at BETWEEN '<assignmentStartDate>' AND '<assignmentEndDate>'
  AND NOT is_pretest
GROUP BY 1;
```

A material mismatch (>5%) indicates a broken assignment pipeline OR an Eppo
metric configuration error. Either way the Eppo lifts are not trustworthy.

### 2. Identifier-stability audit

For each retailer/user appearing in `setting_assignments`, count the distinct
buckets they were assigned to in the window:

```sql
SELECT
  identifier,
  COUNT(DISTINCT bucket_name) AS bucket_count,
  ARRAY_AGG(DISTINCT bucket_name) AS buckets
FROM analytics.kinesis.setting_assignments
WHERE setting_name = '<SETTING_NAME>'
  AND created_at BETWEEN '<assignmentStartDate>' AND '<assignmentEndDate>'
  AND NOT is_pretest
GROUP BY 1
HAVING bucket_count > 1
ORDER BY 2 DESC
LIMIT 100;
```

Any identifier with `bucket_count > 1` is bucket-flipping — they shouldn't exist.
A non-zero count signals a stability bug in the assignment hashing or session
handoff. Maps to `wrong_audience` or escalates to `faire_rca`.

### 3. Pretest contamination

Confirm that `is_pretest = TRUE` rows are excluded from Eppo metrics. Compare
total assignments with and without the filter:

```sql
SELECT
  is_pretest,
  bucket_name,
  COUNT(*) AS rows,
  COUNT(DISTINCT identifier) AS distinct_identifiers
FROM analytics.kinesis.setting_assignments
WHERE setting_name = '<SETTING_NAME>'
  AND created_at BETWEEN '<assignmentStartDate>' AND '<assignmentEndDate>'
GROUP BY 1, 2
ORDER BY 1, 2;
```

If pretest assignments are non-zero AND the metric definition does not exclude
them, the metric is biased.

### 4. Numerator / denominator decomposition for ratio metrics

When a conversion-rate / per-user / per-session ratio metric moved, decompose it
to find which side moved. For each arm:

- count of users who satisfied the numerator (e.g. placed an order)
- count of users in the denominator (e.g. visited the page)

If only the numerator dropped, the surface is broken. If only the denominator
grew, the audience was diluted with non-converters.

### 5. GMV / order-value distribution comparison

For metrics like "Gross USD within 30d of first order", aggregate sums hide tail
movements. Pull per-arm distributions:

```sql
SELECT
  bucket_name,
  COUNT(*) AS orders,
  AVG(gmv_usd) AS mean_gmv,
  PERCENTILE_CONT(0.5) WITHIN GROUP (ORDER BY gmv_usd) AS p50_gmv,
  PERCENTILE_CONT(0.9) WITHIN GROUP (ORDER BY gmv_usd) AS p90_gmv,
  PERCENTILE_CONT(0.99) WITHIN GROUP (ORDER BY gmv_usd) AS p99_gmv
FROM <orders_table>
JOIN <assignments_table> USING (retailer_id)
GROUP BY 1;
```

A flat mean/P50 with a tanked P90/P99 means treatment lost the head (large
buyers). A flat P90 with a tanked P50 means treatment lost the long tail.

### 6. Time-of-day / day-of-week heterogeneity

Slice the primary metric by day-of-week or hour to detect deploy-time-correlated
regressions. If the regression sharply begins on a specific timestamp inside the
window, cross-reference deploy logs and the rollout PR merge time.

### 7. Downstream-channel sweep

Refunds, cancellations, complaints, and chargebacks live downstream of the
primary metric and may not be captured by Eppo guardrails. Pull per-arm rates:

```sql
SELECT
  bucket_name,
  COUNT(*) AS orders,
  SUM(CASE WHEN refunded_at IS NOT NULL THEN 1 ELSE 0 END) AS refunded,
  SUM(CASE WHEN cancelled_at IS NOT NULL THEN 1 ELSE 0 END) AS cancelled
FROM <orders_table>
JOIN <assignments_table> USING (retailer_id)
WHERE created_at BETWEEN '<window_start>' AND '<window_end>'
GROUP BY 1;
```

A higher refund/cancellation rate in treatment is a hidden TRADEOFF.

## GitHub

### 8. Shadow-change PR sweep

Find merged PRs in the experiment window that touched files in the rollout PR
diff but were authored separately. These can silently change behavior between
arms:

```text
github-remote:search_github_pull_requests with:
  query: `repo:Faire/<repo> merged:<assignmentStartDate>..<assignmentEndDate>`
  filter to PRs touching files in <rollout PR's files_touched>
```

### 9. Revert detection

Search for hotfix or revert PRs that landed during or after the window:

```text
github-remote:search_github_pull_requests with:
  query: `repo:Faire/<repo> in:title revert <SETTING_NAME>`
  query: `repo:Faire/<repo> in:title hotfix <SETTING_NAME>`
```

A merged revert PR is HIGH-confidence evidence that the rollout broke production.

## Datadog

### 10. Treatment-only error surfaces

Filter Datadog logs by `experiment_variant:<treatment_bucket>` AND
`setting_name:<SETTING_NAME>`. If treatment shows a stack trace pattern that
control does not, that is `implementation_bug` evidence.

```text
datadog:get_datadog_event_aggregation with:
  query: `service:<svc> @experiment.variant:<treatment_bucket> status:error`
  group_by: [`@error.message`]
  time_range: <assignment window>
```

## PostHog

### 11. Session sample from the regressed segment

When property analysis surfaces a single segment (e.g. UK retailers) driving the
loss, pull a small sample of treatment + control sessions for that segment via
PostHog and visually diff them. This is expensive — only do it when no other
check gave a HIGH-confidence answer and the segment is well-defined.

## Notion

### 12. PRD ↔ FSL audience reconciliation

Fetch the PRD via `notion:fetch_notion_page` when it was resolved from Eppo or
provided through `notion_doc_id`, and compare:

- The audience claim in the PRD ("logged-in retailers in the US, brand
  marketplace only").
- The `targetingFilters` in the FSL file fetched in Phase 3.

If the PRD says "US only" but the FSL exposes the experiment to all geos, that's
a `wrong_audience` HIGH-confidence signal.

## Stop conditions

After walking this list:

- If at least one check produced a HIGH-confidence signal, re-run the
  corresponding Phase 7 hypothesis with the new evidence and finalize.
- If only MEDIUM signals exist, set `top_hypothesis.confidence: MEDIUM` and
  recommend the most evidence-backed action (`HOLD_AND_FIX`, `RE_RUN`,
  `EXTEND`, etc.).
- If everything remained LOW or you ran out of applicable checks, only THEN set
  `top_hypothesis.name: needs_human_investigation` and
  `recommended_action: NEEDS_HUMAN_RCA`. Document in `handoff.reason` which
  checks were tried and which were skipped (with a one-line reason).
