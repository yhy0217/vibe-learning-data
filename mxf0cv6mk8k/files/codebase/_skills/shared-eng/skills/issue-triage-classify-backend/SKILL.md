---
name: issue-triage-classify-backend
description: >
  Classification rules and investigation methodology for backend bug tickets (Jira or Linear).
  Use this skill when the ticket involves backend services, APIs, database issues,
  or server-side errors. Covers classification into BUG, ONE_OFF, WORKS_AS_INTENDED,
  NEEDS_INFO, and ASSISTANCE_REQUIRED categories using Datadog and Snowflake queries
  to determine scope of impact.
metadata:
  id: ec227525-9580-4372-a717-2743eb3ebb02
  version: 1
  product_area: AI_TOOLS
---

# Backend Bug Classification

## Classification Categories

**BUG**: Genuine code defect affecting multiple users. Confirmed by Datadog error volume (5+ distinct users in 48h) or recent PR regression.

**ONE_OFF**: Single-user data issue. Confirmed by Datadog/Snowflake showing exactly 1 affected user. Typically: corrupted data, account-specific configuration, one-time sync failure.

**WORKS_AS_INTENDED**: Expected system behavior. Patterns: rate limiting responses, eventual consistency delays, cache TTL behavior, intentional feature restrictions.

**NEEDS_INFO**: Ticket lacks reproduction steps, user tokens, error messages, or expected vs actual behavior. Cannot investigate without more data.

**ASSISTANCE_REQUIRED**: Too complex for automated classification. Includes: experiment/feature flag involvement (fix = "turn off the flag"), multi-service issues crossing domain boundaries, ambiguous scope.

## Investigation Methodology

### For database/data issues ("unable to X", data inconsistency)

1. Search the backend repo for the relevant entity or table:
   `github-remote:search_github_code` for the entity name (e.g. `"messenger" "table" path:*.kt`)
2. Identify the Snowflake table from the code (entity mappings, DAO classes, table annotations)
3. Query Snowflake: `snowflake:snowflake_query` with `SELECT COUNT(DISTINCT <user_token_field>) FROM <table> WHERE <error_condition> AND created_at >= DATEADD('hour', -48, CURRENT_TIMESTAMP())`
4. Apply thresholds: 1 user -> ONE_OFF. 2-4 users -> ASSISTANCE_REQUIRED (flag for review). 5+ users -> BUG.

### For API/service failures (500 errors, exceptions, timeouts)

1. Search the backend repo for the endpoint:
   `github-remote:search_github_code` for the action class or endpoint path
2. Identify the Datadog service name from code (`@Service`, `@Controller` annotations, deployment configs)
3. Query Datadog: `datadog:get_datadog_logs` for `service:<name> status:error` in last 48h
4. Count distinct affected users from log attributes. Apply same thresholds.

### For potential regressions

1. `github-remote:search_github_pull_requests` for files related to the affected area, merged in last 7 days
2. If nothing found, widen to last 30 days
3. Stop there -- beyond 30 days, let `faire_rca` handle deep investigation
4. Recent PR found -> likely regression -> classify as BUG

## Resolution Playbooks

**ONE_OFF**: Post investigation findings as a ticket comment (what the Datadog/Snowflake query showed -- user count, error pattern). Suggest manual fix approach. Tag pod engineers.

**WORKS_AS_INTENDED**: Search for similar closed tickets to verify. Post explanation of expected behavior citing code/specs. Flag documentation update if HC article is missing or misleading.

**NEEDS_INFO**: Request specific missing data: tokens (brand_token, retailer_token), error messages, reproduction steps, timestamps.

## Resilience Rules

**CRITICAL**: If any MCP query (Datadog, Snowflake, GitHub) fails or times out, default classification to BUG. Never classify as ONE_OFF without a successful data query confirming 1 affected user. False negatives (bugs entering RCA) are cheap. False positives (systemic bugs skipping RCA) are expensive.

**Volume spike**: If search finds 10+ tickets with `auto-triaging` label created in the last 5 minutes for the same pod, add `classification:volume-spike` label and recommend manual review.

## GitHub API Budget

Maximum 3 GitHub API calls per ticket: 1 code search + up to 2 tiered PR searches (7 days first, then 30 days). The pr-bot proxy shares rate limits across all agents.
