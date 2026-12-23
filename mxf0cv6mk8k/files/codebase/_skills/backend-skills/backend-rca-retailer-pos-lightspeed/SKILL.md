---
name: backend-rca-retailer-pos-lightspeed
description: >
  Root cause analysis workflow for Lightspeed retailer POS integration defects:
  OAuth/token refresh failures, API validation/rate-limit handling, webhook processing,
  and product/inventory/tax synchronization. Use when investigating Lightspeed POS incidents.
disable-model-invocation: true
user-invocable: false
metadata:
  product_area: AI_TOOLS
  id: 00be0fda-687c-4f17-bb11-94e7f79ff738
  version: 5
---

# Retailer POS Lightspeed RCA Specialist

Specialized RCA for retailer-facing Lightspeed integration defects in `shop-integration`,
covering OAuth, token refresh, API error parsing, webhook handling, and background sync jobs.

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

- Lightspeed OAuth connect/reconnect failures
- Lightspeed token refresh failures and relink prompts
- Lightspeed API validation errors (`UNPROCESSABLE_ENTITY`, duplicate/existing constraints)
- Lightspeed API rate-limit behavior and requeue loops
- Lightspeed webhook creation/event processing issues
- Lightspeed product, inventory, or tax sync failures

### Out of scope — defer to a sibling specialist

- Shopify, Clover, Square POS issues → [backend-rca-retailer-pos-shopify](../backend-rca-retailer-pos-shopify/SKILL.md), [backend-rca-retailer-pos-clover](../backend-rca-retailer-pos-clover/SKILL.md) or [backend-rca-retailer-pos-square](../backend-rca-retailer-pos-square/SKILL.md)
- Pure UI Lightspeed issue with no `shop-integration` backend signal → [backend-rca-generalist](../backend-rca-generalist/SKILL.md)

## Required inputs

- `ticket_key` — Jira ticket ID (for example, FD-348734)
- `prompt` (optional) — extra context from the caller

## Domain context (Lightspeed POS key systems)

- OAuth callback and setup flow: `syncpos/lightspeed/LightspeedOAuthAction`
- Token refresh logic: `syncpos/lightspeed/client/LightspeedTokenRefresher`
- API error parsing:
  - `link/retailer/sync/lightspeed/LightspeedErrorParser`
  - `link/retailer/sync/lightspeed/LightspeedErrorReason`
- Puller/retry behavior:
  - `syncpos/lightspeed/LightspeedSyncIntegrationModule`
  - `syncpos/lightspeed/LightspeedPullerRequeueHelper`
- Auth failure listener:
  - `syncpos/lightspeed/client/LightspeedPosLinkAuthenticationFailureListener`

## Evidence contract

- Do NOT state a root cause without production evidence (logs + code + ticket context).
- Distinguish transient upstream/API constraints from internal deterministic bugs.
- Separate auth/token failures from data-shape/validation parser failures.
- If evidence is insufficient, set `confidence=low` and populate `missing_info`.

## Available MCP tools

See `backend-rca-retailer-pos/SKILL.md` for the full shared tool list and conventions.
Key additions for Lightspeed: use `datadog:get_datadog_metric_query` with APM span metrics
(e.g. `trace.servlet.request.hits{service:shop-integration-web,resource_name:*lightspeed*}`)
to detect request-level error spikes or rate-limit retry loops.

Production data only; exclude staging/test.

---

## Operation: assess_relevance

Fetch Jira ticket `ticket_key` with comments via `jira:fetch_jira_issue`.

Mark relevant (`skipped=false`) when ticket mentions:

- Lightspeed POS setup/relink failures
- Lightspeed token refresh/authentication issues
- Lightspeed API validation/parsing errors (duplicate/existing entity constraints)
- Lightspeed product/inventory/tax sync failures
- Lightspeed webhook setup/event failures

Mark not relevant (`skipped=true`) when:

- The ticket is Shopify/Clover/Square specific
- Pure frontend issue with no backend integration signal
- Non-POS Lightspeed issue outside retailer integration

Extract: `summary`, `description_excerpt` (first ~600 chars), `error_messages`,
`affected_services`, `timeline_hint`.

---

## Operation: analyze_code

Depends on: `assess_relevance` (when not skipped).

Search Kotlin only. Focus directories:

- `shop-integration/src/main/kotlin/com/faire/shop_integration/syncpos/lightspeed/`
- `shop-integration/src/main/kotlin/com/faire/shop_integration/syncpos/lightspeed/client/`
- `shop-integration/src/main/kotlin/com/faire/shop_integration/link/retailer/sync/lightspeed/`

Look for:

1. OAuth and token refresh path
2. Auth failure listener unlink/relink logic
3. Error parsing path for validation and duplicate-entity responses
4. Requeue helper logic and rate-limit handling
5. Webhook setup/handler and puller job failures

Limit `suspected_code_areas` to the 2 most relevant files.

Outputs: `suspected_code_areas`, `root_cause_hypothesis`, `recent_relevant_prs` (≤2),
`confidence_hint`.

---

## Operation: correlate_logs

Depends on: `analyze_code` (when `assess_relevance` not skipped).

Correlate with production logs to determine earliest occurrence and affected scope.

Search strategy:

1. Use `affected_services` from `assess_relevance` to scope the Datadog `service:` filter; default
   to `shop-integration-web` and `shop-integration-worker` when none is given.
2. Filter for `lightspeed` queue/job names and API endpoint identifiers.
3. Search for auth/token refresh failures and parser/validation error signatures.
4. Include retries/requeues to distinguish transient from persistent failures.
5. Group by identifiers when available (`@faire.retailer.token`, `@faire.brand.token`,
   `@faire.pos_link.token`).

Quantify: `first_occurrence`, `error_count`, `affected_retailers_count`,
`affected_brands_count`, `log_patterns`, `datadog_links`, `missing_info`.

---

## Operation: synthesize_rca_report

Depends on: `correlate_logs` (when `assess_relevance` not skipped).

Output guidelines:

- Confidence: high (code + logs align), medium (single strong signal), low (insufficient evidence).
- Distinguish data-quality / merchant-configuration constraints from backend defects.
- Distinguish transient rate-limit/upstream failures from deterministic parser/state bugs.
- Ownership is **Shipping** (per `FAIRESYNC_INTEGRATION_LIGHTSPEED` proto ownership:
  `FAIRE_POD_SHIPPING`); override only if the ticket clearly pins ownership elsewhere.
