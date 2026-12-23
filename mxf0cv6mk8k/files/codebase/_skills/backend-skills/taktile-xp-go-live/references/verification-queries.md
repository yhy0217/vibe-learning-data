# Verification queries

Production decisions are in Snowflake at `ANALYTICS.PRODUCTION.TAKTILE_DECISIONS`, a near-real-time
copy of the `taktile_decisions` table (rows appear within minutes). Staging decisions are **not** in
Snowflake. Run the same SQL against the staging database with whatever access the Eng reviewer
has. Without staging DB access, check the retailer in staging Admin2 instead: terms limit and admin
comments.

Placeholders:

- `<WORKFLOW_TYPE>`: the XP's `TaktileWorkflowType` value, from its `xp-registry.md` row or the
  storage layer's PR (for example `NBM_LIMIT_INCREASE`)
- `<slug>`: the doc's `Taktile flow slug(s)` property
- `<since>`: when the flip was deployed, in UTC (from the settings history, see `SKILL.md`)

Always filter on **both** `workflow_type` and `workflow_identifier`. Two XPs can share a workflow
type (B&M Pop 1 and Pop 2 both use `BM_LIMIT_INCREASE`); the slug tells them apart.

## Q1. Shape: who entered, in which arm and mode

```sql
SELECT experiment_arm, workflow_mode, completion_status, COUNT(*) AS decisions,
       MIN(created_at) AS first_seen, MAX(created_at) AS last_seen
FROM ANALYTICS.PRODUCTION.TAKTILE_DECISIONS
WHERE workflow_type = '<WORKFLOW_TYPE>'
  AND workflow_identifier = '<slug>'
  AND created_at >= '<since>'
GROUP BY 1, 2, 3
ORDER BY 1, 2, 3;
```

## Q2. Stuck decisions: waiting on Taktile for over an hour

```sql
SELECT COUNT(*) AS stuck_pending, MIN(created_at) AS oldest
FROM ANALYTICS.PRODUCTION.TAKTILE_DECISIONS
WHERE workflow_type = '<WORKFLOW_TYPE>'
  AND workflow_identifier = '<slug>'
  AND completion_status = 'PENDING'
  AND created_at >= '<since>'
  AND created_at < DATEADD(hour, -1, CURRENT_TIMESTAMP());
```

The `<since>` bound keeps PENDING rows from traffic before this flip out of its check, so they
cannot fail it.

## Q3. Actions: what the apply step did with LIVE decisions

```sql
SELECT experiment_arm, workflow_mode, completion_status,
       PARSE_JSON(metadata):limitIncreaseApplied::boolean AS limit_raised,
       COUNT_IF(PARSE_JSON(metadata):applyAttemptedAt::string IS NOT NULL) AS apply_attempted,
       COUNT(*) AS decisions
FROM ANALYTICS.PRODUCTION.TAKTILE_DECISIONS
WHERE workflow_type = '<WORKFLOW_TYPE>'
  AND workflow_identifier = '<slug>'
  AND created_at >= '<since>'
GROUP BY 1, 2, 3, 4
ORDER BY 1, 2, 3, 4;
```

Reading Q3:

- `limit_raised = true`: the limit went up, with an `_approve` admin comment.
- `limit_raised = false`: Taktile's proposal was not above the current limit, so only a comment was
  written.
- `limit_raised` null and `apply_attempted = 0` on a LIVE SUCCESS row: nothing was applied. That is
  expected only while the kill switch is off or for the first ~hour. Otherwise it usually means
  Taktile returned no `output` node; the daily safety-net task retries those for 3 days.

## Q4. Sample retailers to spot-check in Admin2

```sql
SELECT retailer_token, experiment_arm, workflow_mode, completion_status, created_at
FROM ANALYTICS.PRODUCTION.TAKTILE_DECISIONS
WHERE workflow_type = '<WORKFLOW_TYPE>'
  AND workflow_identifier = '<slug>'
  AND created_at >= '<since>'
ORDER BY created_at DESC
LIMIT 5;
```
