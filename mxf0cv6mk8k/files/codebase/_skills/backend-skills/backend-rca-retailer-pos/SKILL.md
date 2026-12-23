---
name: backend-rca-retailer-pos
description: >
  Dispatcher for retailer POS integration RCA. Reads the Jira ticket, identifies the POS
  provider (Shopify, Clover, Square, or Lightspeed), and delegates to the correct specialist
  skill. Use this as the single entry point for any retailer POS production incident instead
  of calling a provider-specific skill directly.
disable-model-invocation: true
user-invocable: true
metadata:
  product_area: AI_TOOLS
  id: 3c4a0f21-9e8b-4d57-b2f5-1a6c7d8e9f0b
  version: 4
---

# Retailer POS Integration RCA Dispatcher

Single entry point for RCA on any retailer POS integration incident. Determines the POS
provider from the Jira ticket, then delegates to the correct specialist skill.

## When to use this skill

Use when a support ticket involves **any** retailer POS integration failure:

- Retailer cannot connect, reconnect, or stay linked to their POS system
- POS product, inventory, order, or tax data is not syncing to Faire
- POS OAuth or authentication failures
- POS webhook ingestion failures or backlogs
- Retailer link state stuck in `LINKING`, `UNLINKED`, or a relink loop

If you already know the provider, you may read that provider's `SKILL.md` from the routing table directly instead.

## Required inputs

- `ticket_key` — Jira ticket ID (e.g., FD-289197)
- `prompt` (optional) — extra context from the caller

## Routing table

| Provider detected          | Delegate to                                                                                |
| -------------------------- | ------------------------------------------------------------------------------------------ |
| Shopify (retailer POS)     | [backend-rca-retailer-pos-shopify](../backend-rca-retailer-pos-shopify/SKILL.md)           |
| Clover                     | [backend-rca-retailer-pos-clover](../backend-rca-retailer-pos-clover/SKILL.md)             |
| Square                     | [backend-rca-retailer-pos-square](../backend-rca-retailer-pos-square/SKILL.md)             |
| Lightspeed                 | [backend-rca-retailer-pos-lightspeed](../backend-rca-retailer-pos-lightspeed/SKILL.md)     |
| Brand-side Shopify (BCG)   | [backend-rca-generalist](../backend-rca-generalist/SKILL.md) + note `who_should_own="BCG"` |
| Ambiguous / multi-provider | Run the most likely specialist; note uncertainty                                           |

## Prerequisites

Before dispatching, locate the **rca-protocol** skill which defines the self-selection logic:

1. Check `.agents/skills/rca-protocol/SKILL.md` (backend-local copy, if present)
1. If not found, check `shared-eng/skills/rca-protocol/SKILL.md` (cross-repo shared copy)
1. If neither is available, **halt** and inform the user that the rca-protocol skill is missing.

## Dispatch procedure

1. Fetch `ticket_key` via `jira:fetch_jira_issue`.
2. Scan the ticket title, description, labels, and components for provider signals:
   - **Shopify** (retailer): labels `Fairesync Integration Shopify`, `Retailer Link Shopify`;
     keywords `ShopifyRetailerApp`, `GetShopifyRetailerApp`, `shopify-integration` in a retailer
     context. Brand-side Shopify signals (`SalesChannel`, `BCG`, brand catalog, brand OAuth) →
     route to generalist with `who_should_own="BCG"`.
   - **Clover**: labels `Fairesync Integration Clover`, `Retailer Link Clover`; keywords
     `CloverOAuth`, `clover sync`, `CloverPuller`.
   - **Square**: labels `Fairesync Integration Square`, `Retailer Link Square`; keywords
     `SquareOAuth`, `INSUFFICIENT_SCOPES`, `SquarePuller`, `square sync`.
   - **Lightspeed**: labels `Fairesync Integration Lightspeed`, `Retailer Link Lightspeed`;
     keywords `LightspeedOAuth`, `LightspeedPuller`, `UNPROCESSABLE_ENTITY` in a Lightspeed
     context.
3. Read and follow the matching specialist's `SKILL.md`, linked in the routing table, with
   `ticket_key` and any `prompt` context.
4. Return the specialist's result unchanged.

## Shared conventions (apply to all provider specialists)

The following conventions are common across all POS specialist skills.

### Available MCP tools

- Jira: `jira:fetch_jira_issue`, `jira:search_jira_issues`
- Datadog logs/metrics: `datadog:get_datadog_logs`, `datadog:get_datadog_event_aggregation`,
  `datadog:get_datadog_metrics_search`, `datadog:get_datadog_metric_query`,
  `datadog:get_datadog_monitor_search`, `datadog:search_datadog_dashboards`
- Datadog APM traces: use `datadog:get_datadog_metric_query` with APM span metrics
  (e.g. `trace.servlet.request.hits{service:shop-integration-web,resource_name:*<provider>*}`)
  to detect request-level error spikes and latency regressions.
- GitHub: `github-remote:search_github_code`, `github-remote:search_github_pull_requests`,
  `github-remote:fetch_github_pull_request`
- Slack: `slack:fetch_slack_thread`

Production evidence only; exclude staging/test logs.

### Notation

Names written in backticks (e.g. `` `CloverTokenRefresher` ``, `` `@faire.retailer.token` ``)
are Kotlin class/method names or Datadog log field names — not variables you configure. Use them
as literal search terms in code search or Datadog queries.

### Auth signatures

"Auth signatures" means log patterns that indicate an authentication or authorization failure,
such as HTTP `401` status codes, the literal string `token refresh` in log messages, or OAuth
callback error strings (e.g. `invalid_grant`, `token_expired`).

### Default Datadog service scope

When `affected_services` is not specified in a ticket, default to:
`service:(shop-integration-web OR shop-integration-worker)`

### Retailer link state identifiers

Group Datadog results by `@faire.retailer.token`, `@faire.brand.token`, and
`@faire.pos_link.token` to estimate blast radius.

### ECL / link history investigation (planned)

A planned shared sub-skill (`investigate-retailer-pos-link-history`) will cover reading the
External Catalog Link (ECL) history for a given retailer token: past linking/relinking state
transitions, job run history, and `RetailerLink` state machine events. Until it is available,
retrieve link history manually from Datadog using `@faire.retailer.token` and
`@faire.pos_link.token` filters on `shop-integration-web` / `shop-integration-worker`.
