---
name: msrp-brand-batch-runs
description: >-
  Behavior guide for MSRP brand batch outcomes. Use when changing IngestMsrpViolationBrandBatchJobHandler,
  MsrpViolationBatchRunService, or the ordering and reconciliation of brand_msrp_violation_batch_runs.
metadata:
  product_area: PRICING_PARITY
  spec_kind: feature-guide
paths:
  - "catalogs/src/**/pricing_parity/ingestion/**"
  - "catalogs/src/**/msrp_batch_run/**"
---

# MSRP brand batch runs

Data Science sends one S3 pointer per brand and policy run. The batch history explains why a delivery
created no issues and prevents replaying completed work. It does not decide which issues qualify or
how a cycle opens. Admin cycle activity reads the separate summary in the cycle metadata.

## Behavior and settings

`MSRP_VIOLATION_BRAND_BATCH_MODE` controls the handler. OFF and UNKNOWN acknowledge without reading;
SHADOW plans without writing. ON ingests validated pointers. With `ENABLE_MSRP_BATCH_RUN_HISTORY_261215`
off, a partial unique index keeps one legacy row per brand and DAG (`PROCESSED` with null skip counts),
including writes from old workers. Apply this guard before dropping the original unique index. Enable
history only once every worker understands multiple runs per brand and DAG. Disabling history reuses the
legacy row and preserves audited runs. Do not roll back to a single-row reader after enabling history.

With history enabled, `(brand_token, dag_id, run_id)` identifies one outcome:

- `PROCESSED` records creation counts, issue and parse skips separately, and the cycle token only when a
  cycle opens. A blocked brand can have zero creations and every parsed issue counted as `BrandProgramBlocked`.
  Null reason maps on pre-history rows mean unknown, not zero.
- `READ_FAILED` records the expected issue count and a bounded reason, never the input or exception message.
  `ingested_at` is the attempt time for these rows. The newest **processed** `run_at` controls ordering;
  an eligible retry replaces the failure in place and clears its reason.
- Repeated or older deliveries skip S3 and preserve any existing outcome. An unseen late delivery records
  all expected rows as `NotNewerThanLatestRun` without parsing them.

## Where to work

`IngestMsrpViolationBrandBatchJobHandler` validates the pointer and checks the batch. `MsrpViolationBatchRunService`
records outcomes through `BrandMsrpViolationBatchRunQueries` and `DbBrandMsrpViolationBatchRun`. The Catalogs
CockroachDB allowlist in `Faire/platform-configs` controls replication to Snowflake.

## Reconcile scheduled Shopify deliveries

Use the scheduled policy IDs of interest. The snapshot counts selections; check the delivery status before
interpreting a missing match. A missing row is distinct from a zero-creation outcome. History cannot restore
overwritten runs or previously unrecorded failures.

```sql
WITH sent AS (
    SELECT s.policy_run_id, s.brand_token, COUNT(*) AS selected_count,
           'mq_shopify_non_sync_overpriced_targeting_policy' AS dag_id,
           TRANSLATE(LEFT(SPLIT_PART(s.policy_run_id, '__', 2), 19), '-:', '') AS run_ts
    FROM analytics.etl_datascience.mq_shopify_non_sync_overpriced_targeting_policy_snapshot s
    WHERE s.candidate_outcome = 'SELECTED'
      AND s.policy_run_id IN ('scheduled__2026-11-30T12:00:00+00:00', 'scheduled__2026-12-07T12:00:00+00:00')
    GROUP BY s.policy_run_id, s.brand_token
)
SELECT s.policy_run_id, s.brand_token, d.status AS delivery_status, s.selected_count,
       r.status, r.read_failure_reason, r.issue_count, r.created_count,
       r.skipped_count_by_reason, r.parse_skipped_count_by_reason, r.cycle_token
FROM sent s
LEFT JOIN analytics.etl_datascience.mq_shopify_non_sync_overpriced_policy_score_resolutions d
    ON d.policy_run_id = s.policy_run_id
LEFT JOIN analytics.catalogs.brand_msrp_violation_batch_runs r
    ON r.brand_token = s.brand_token AND r.dag_id = s.dag_id AND r.run_id = s.dag_id || '/' || s.run_ts
ORDER BY s.policy_run_id, s.brand_token;
```

## How to test

```bash
module=//catalogs/src/integrationTest/kotlin/com/faire/catalogs/pricing_parity
bazel test "$module/ingestion:ingest_msrp_violation_brand_batch_job_handler_test" --config=faire_remote_executor
```

The fixture sets ON mode, uploads gzipped JSON lines to the test S3 bucket and invokes the handler. Check
that a malformed line leaves a retryable failure, a corrected delivery updates the same row, and a blocked
brand records skip reasons without a cycle.
