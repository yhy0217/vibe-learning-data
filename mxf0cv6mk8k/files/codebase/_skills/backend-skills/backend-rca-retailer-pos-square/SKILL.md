---
name: backend-rca-retailer-pos-square
description: >
  Root cause analysis workflow for Square retailer POS integration defects:
  OAuth/token renewal failures, insufficient scopes, webhook and puller pipeline incidents,
  and retailer product/order/inventory sync behavior.
disable-model-invocation: true
user-invocable: false
metadata:
  product_area: AI_TOOLS
  id: f9c329ea-252a-4fd7-8e9c-fc8e1ce6ee4d
  version: 5
---

# Retailer POS Square RCA Specialist

Specialized RCA for Square retailer POS integration defects in `shop-integration`.

## Prerequisites

Before running this skill, locate the **rca-protocol** skill which defines the self-selection
logic:

1. Check `.agents/skills/rca-protocol/SKILL.md` (backend-local copy, if present)
1. If not found, check `shared-eng/skills/rca-protocol/SKILL.md` (cross-repo shared copy)
1. If neither is available, **halt** and inform the user that the rca-protocol skill is missing.

Shared conventions (MCP tool list, backtick notation, auth signature definition, Datadog service
defaults, retailer link identifiers) are documented in
`.agents/skills/backend-rca-retailer-pos/SKILL.md` — refer to it if needed.

## When to use this skill

Use for tickets involving:

- Square OAuth setup/reconnect failures
- Square access token renewal and expiration issues
- Square `INSUFFICIENT_SCOPES` or auth failures
- Square webhook ingestion failures
- Square product/inventory/order/catalog/vendor/tax sync incidents
- Repeated relink/unlink requests for Square links

### Out of scope — defer to a sibling specialist

- Shopify, Clover, Lightspeed POS issues → [backend-rca-retailer-pos-shopify](../backend-rca-retailer-pos-shopify/SKILL.md), [backend-rca-retailer-pos-clover](../backend-rca-retailer-pos-clover/SKILL.md) or [backend-rca-retailer-pos-lightspeed](../backend-rca-retailer-pos-lightspeed/SKILL.md)
- Pure UI Square issue with no `shop-integration` backend signal → [backend-rca-generalist](../backend-rca-generalist/SKILL.md)

## Required inputs

- `ticket_key` — Jira ticket ID
- `prompt` (optional) — extra context from the caller

## Domain context (Square POS key systems)

- OAuth callback and link setup:
  - `syncpos/square/SquareOAuthAction`
- Token refresh/renew:
  - `syncpos/square/renew/SquareAccessTokenRenewer`
  - `syncpos/square/renew/SquareRenewAccessTokenJob`
- Auth/scope failure listeners:
  - `syncpos/square/client/SquarePosLinkAuthenticationFailureListener`
  - `syncpos/square/client/SquarePosInsufficientScopesErrorListener`
- Sync jobs and tasks:
  - `syncpos/square/SquareSyncIntegrationModule` (and category/item/order/inventory/tax/vendor pullers)
- Error mapping surfaced to retailer:
  - `faire/retailer/product/RetailerErrorMessageMapper`

## Evidence contract

- Do NOT claim a root cause without concrete code and production evidence.
- Distinguish:
  - expired/revoked token behavior
  - insufficient scopes / capability mismatch
  - internal sync bugs
- If inconclusive, set `confidence=low` and include `missing_info`.

## Available MCP tools

See `backend-rca-retailer-pos/SKILL.md` for the full shared tool list and conventions.
Key additions for Square: use `datadog:get_datadog_metric_query` with APM span metrics
(e.g. `trace.servlet.request.hits{service:shop-integration-web,resource_name:*square*}`)
to detect request-level error spikes or `INSUFFICIENT_SCOPES` failure clusters.

Production evidence only; exclude staging/test logs.

---

## Operation: assess_relevance

Fetch Jira ticket `ticket_key` with comments via `jira:fetch_jira_issue`.

Mark relevant (`skipped=false`) when ticket mentions:

- Square OAuth/login/reconnect failures
- Scope/access issues (`INSUFFICIENT_SCOPES`, unauthorized, revoked token)
- Square sync failures for products/orders/inventory/catalog/tax/vendor data
- Square webhook or background job failures
- Relink requirement caused by Square auth/capability errors

Mark not relevant (`skipped=true`) when:

- The issue is Shopify/Clover/Lightspeed specific
- The issue is frontend-only with no backend integration path
- The issue is not retailer POS integration

Extract: `summary`, `description_excerpt` (first ~600 chars), `error_messages`,
`affected_services`, `timeline_hint`.

---

## Operation: analyze_code

Depends on: `assess_relevance` (when not skipped).

Search Kotlin only. Focus directories:

- `shop-integration/src/main/kotlin/com/faire/shop_integration/syncpos/square/`
- `shop-integration/src/main/kotlin/com/faire/shop_integration/syncpos/square/client/`
- `shop-integration/src/main/kotlin/com/faire/shop_integration/syncpos/square/renew/`
- `shop-integration/src/main/kotlin/com/faire/shop_integration/link/retailer/sync/square/`
- `shop-integration/src/main/kotlin/com/faire/shop_integration/faire/retailer/product/`

Prioritize signatures:

1. OAuth/token lifecycle: `SquareOAuthAction`, token renew/revocation paths
2. Scope failures: `INSUFFICIENT_SCOPES`, capability removal / relink logic
3. Auth listeners: unauthorized/expired token handling
4. Puller and webhook failures: queue and task handlers for core Square entities

Limit `suspected_code_areas` to the 2 most relevant files.

Outputs: `suspected_code_areas`, `root_cause_hypothesis`, `recent_relevant_prs` (≤2),
`confidence_hint`.

---

## Operation: correlate_logs

Depends on: `analyze_code` (when `assess_relevance` not skipped).

Use Datadog to correlate by:

1. `affected_services` from `assess_relevance` (scope the Datadog `service:` filter); default to
   `shop-integration-web` and `shop-integration-worker` when none is given.
2. Queue names containing `square-` or queue tags from the ticket.
3. Auth/scope error signatures from `error_messages`.
4. Identifiers (`@faire.retailer.token`, `@faire.brand.token`, `@faire.pos_link.token`).

Focus on:

- Token renewal failures and retry loops
- Insufficient-scope errors leading to capability changes
- Auth failures causing unlink/relink requests
- Puller/webhook worker failure bursts

Quantify: `first_occurrence`, `error_count`, `affected_retailers_count`,
`affected_brands_count`, `log_patterns`, `datadog_links`, `missing_info`.

---

## Operation: synthesize_rca_report

Depends on: `correlate_logs` (when `assess_relevance` not skipped).

Output guidelines:

- Confidence: high (deterministic code path + matching log signature), medium (single strong
  signal), low (evidence gaps).
- Separate provider-side scope/token constraints from internal bugs.
- Ownership is **Shipping** (per `FAIRESYNC_INTEGRATION_SQUARE` proto ownership:
  `FAIRE_POD_SHIPPING`); override only if the ticket clearly pins ownership elsewhere.
