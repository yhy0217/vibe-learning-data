---
name: backend-rca-retailer-pos-clover
description: >
  Root cause analysis workflow for Clover retailer POS integration defects:
  OAuth/auth failures, token refresh issues, puller/webhook sync failures, and
  link state transitions in shop-integration. Use for production Clover incidents.
disable-model-invocation: true
user-invocable: false
metadata:
  product_area: AI_TOOLS
  id: e8af419f-4eb5-43aa-a8ad-6ec33576918d
  version: 5
---

# Retailer POS Clover RCA Specialist

Specialized RCA for Clover retailer POS integration defects in `shop-integration`, including
OAuth setup, token refresh, webhook ingestion, and Clover product/inventory synchronization.

## Prerequisites

Before running this skill, locate the **rca-protocol** skill which defines the self-selection
logic:

1. Check `.agents/skills/rca-protocol/SKILL.md` (backend-local copy, if present)
1. If not found, check `shared-eng/skills/rca-protocol/SKILL.md` (cross-repo shared copy)
1. If neither is available, **halt** and inform the user that the rca-protocol skill is missing.

## When to use this skill

Use for tickets involving:

- Clover connect/reconnect OAuth failures
- Clover authorization failures (`401 Unauthorized`) and relink/unlink loops
- Clover token refresh failures
- Clover product, item stock, tax, location, or deleted-product sync failures
- Clover webhook ingestion/processing failures
- Clover-specific product publish constraints (for example, category capacity limits)

### Out of scope — defer to a sibling specialist

- Shopify, Square, Lightspeed POS issues → [backend-rca-retailer-pos-shopify](../backend-rca-retailer-pos-shopify/SKILL.md), [backend-rca-retailer-pos-square](../backend-rca-retailer-pos-square/SKILL.md) or [backend-rca-retailer-pos-lightspeed](../backend-rca-retailer-pos-lightspeed/SKILL.md)
- Pure UI Clover surface with no `shop-integration` backend signal → [backend-rca-generalist](../backend-rca-generalist/SKILL.md)

## Required inputs

- `ticket_key` — Jira ticket ID (for example, FD-289197)
- `prompt` (optional) — extra context from the caller

## Domain context (Clover POS key systems)

- OAuth flow and CSRF token validation:
  - `syncpos/clover/CloverOAuthAction`
- Access token lifecycle:
  - `syncpos/clover/client/CloverTokenRefresher`
  - `syncpos/clover/client/CloverPosLinkAuthenticationFailureListener`
- Clover error response parsing:
  - `syncpos/clover/client/CloverErrorMessage`
- Pullers/jobs:
  - `syncpos/clover/CloverSyncIntegrationModule`
  - item stock, product, deleted products, tax, location pullers under `syncpos/clover/{inventory,product,tax,location}/`
- Retailer product pusher (shares the job queue with pullers but has its own class):
  - `link/retailer/sync/clover/RetailerCloverProductPusher`
- Retailer link state transitions and relink logic

## Evidence contract

- Do NOT claim a root cause without code or production evidence.
- Distinguish Clover API auth/availability issues from internal queue/job defects.
- Distinguish product data validation failures from transport/auth failures.
- If evidence is insufficient, set `confidence=low` and populate `missing_info`.

## Available MCP tools

- Jira: `jira:fetch_jira_issue`, `jira:search_jira_issues`
- Datadog logs/metrics: `datadog:get_datadog_logs`, `datadog:get_datadog_event_aggregation`,
  `datadog:get_datadog_metrics_search`, `datadog:get_datadog_metric_query`,
  `datadog:get_datadog_monitor_search`, `datadog:search_datadog_dashboards`
- Datadog APM traces: `datadog:get_datadog_metric_query` with APM span metrics
  (e.g. `trace.servlet.request.hits{service:shop-integration-web,resource_name:*clover*}`)
  to detect request-level error spikes and latency regressions.
- GitHub: `github-remote:search_github_code`, `github-remote:search_github_pull_requests`,
  `github-remote:fetch_github_pull_request`
- Slack: `slack:fetch_slack_thread`

Production evidence only; exclude staging/test logs.

---

## Operation: assess_relevance

Fetch Jira ticket `ticket_key` with comments via `jira:fetch_jira_issue`.

Mark relevant (`skipped=false`) when ticket mentions:

- Clover retailer POS setup/relink failures
- Clover OAuth callback/auth/token failures
- Clover sync jobs failing (product/inventory/tax/location/deleted-products)
- Clover webhooks failing or backlogged
- Labels/components indicating Clover integration (`Fairesync Integration Clover`,
  `Retailer Link Clover`)

Mark not relevant (`skipped=true`) when:

- The issue is Shopify, Square, or Lightspeed specific
- Non-POS Clover surface with no backend sync/auth implications
- Pure UI issue with no integration backend signal

Extract: `summary`, `description_excerpt` (first ~600 chars), `error_messages`,
`affected_services`, `timeline_hint`.

---

## Operation: analyze_code

Depends on: `assess_relevance` (when not skipped).

Search Kotlin only. Focus directories:

- `shop-integration/src/main/kotlin/com/faire/shop_integration/syncpos/clover/`
- `shop-integration/src/main/kotlin/com/faire/shop_integration/link/retailer/sync/clover/`
- `shop-integration/src/main/kotlin/com/faire/shop_integration/faire/retailer/`

Prioritize signatures:

1. OAuth/auth/token: `CloverOAuthAction`, `CloverTokenRefresher`,
   `CloverPosLinkAuthenticationFailureListener`
2. Pullers/jobs: `CloverItemStockPuller*`, `CloverProductPuller*`, `CloverDeletedProductPuller*`,
   `CloverTaxPuller*`, `CloverLocationPuller*`
3. Webhooks: `CloverWebhook*`
4. Clover error parsing and request/response mismatch handling

Limit `suspected_code_areas` to the 2 most relevant files.

Outputs: `suspected_code_areas`, `root_cause_hypothesis`, `recent_relevant_prs` (≤2),
`confidence_hint`.

---

## Operation: correlate_logs

Depends on: `analyze_code` (when `assess_relevance` not skipped).

Correlate in Datadog:

1. Use `affected_services` from `assess_relevance` to scope the Datadog `service:` filter; default
   to `shop-integration-web` and `shop-integration-worker` when none is given.
2. Filter for queue/job names containing `clover`.
3. Search for auth signatures — log patterns that indicate an authentication or authorization
   failure, such as HTTP `401` status codes, the literal string `token refresh` in log messages,
   or OAuth callback error strings (e.g. `invalid_grant`, `token_expired`).
4. Group by identifiers when available (`@faire.retailer.token`, `@faire.brand.token`,
   `@faire.pos_link.token`) to estimate impact.

> **Backtick notation**: names written in backticks (e.g. `` `CloverTokenRefresher` ``,
> `` `@faire.retailer.token` ``) are Kotlin class/method names or Datadog log field names —
> not variables you configure. Use them as literal search terms in code search or Datadog queries.

Focus on:

- First point of auth degradation or token refresh regression
- Puller retry spikes, deadletters, timeout clusters
- Webhook backlog and repeated parse/validation failures
- Known Clover constraints (for example, category capacity errors) and incidence

Quantify: `first_occurrence`, `error_count`, `affected_retailers_count`,
`affected_brands_count`, `log_patterns`, `datadog_links`, `missing_info`.

---

## Operation: synthesize_rca_report

Depends on: `correlate_logs` (when `assess_relevance` not skipped).

Output guidelines:

- Confidence: high (code + logs align), medium (single strong signal), low (insufficient evidence).
- Distinguish upstream Clover outage/auth issues from internal deterministic defects.
- Distinguish data constraint/product-shape failures from infrastructure failures.
- Ownership is **Shipping** (per `FAIRESYNC_INTEGRATION_CLOVER` proto ownership:
  `FAIRE_POD_SHIPPING`); override only if the ticket clearly pins ownership elsewhere.

---

## Future: ECL / link history investigation

A planned shared sub-skill (`investigate-retailer-pos-link-history`) will cover reading the
External Catalog Link (ECL) history for a given retailer token: past linking/relinking state
transitions, job run history, and `RetailerLink` state machine events. This sub-skill will be
invocable by all POS specialist skills (Clover, Shopify, Square, Lightspeed) to avoid duplicating
this investigation logic across each one. Until it is available, retrieve link history manually
from Datadog using `@faire.retailer.token` and `@faire.pos_link.token` filters on
`shop-integration-web` / `shop-integration-worker`.
