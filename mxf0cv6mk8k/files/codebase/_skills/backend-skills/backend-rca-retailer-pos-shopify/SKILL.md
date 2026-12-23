---
name: backend-rca-retailer-pos-shopify
description: >
  Root cause analysis workflow for Shopify *retailer* POS integration defects only:
  retailer OAuth/CSRF failures, retailer webhook processing, retailer sync pullers, and
  retailer-side product/order/inventory sync. Does NOT cover brand-side Shopify (Sales
  Channel app, brand catalog/imports, brand OAuth) — that is owned by BCG.
disable-model-invocation: true
user-invocable: false
metadata:
  product_area: AI_TOOLS
  id: 4a89a9ab-5844-4fb8-bf6a-bd19ad7b0f7d
  version: 7
---

# Retailer POS Shopify RCA Specialist

Specialized RCA for **retailer** Shopify POS integration defects in `shop-integration`. This
covers the path where a retailer connects their Shopify store to Faire as a POS, including
retailer OAuth install/relink, CSRF validation, retailer webhook ingestion, and retailer
product/inventory/order synchronization.

This skill is **strictly retailer-side**. The brand-side Shopify integration (Shopify Sales
Channel app, brand catalog imports, brand OAuth, brand price/inventory sync) is owned by
**BCG (Brand Catalog & Growth)** and is out of scope — see "Out of scope" below.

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

Use for tickets involving the **retailer** Shopify POS path:

- Retailer Shopify app OAuth failures (connect/reconnect, callback, invalid state)
  — i.e. `GetShopifyRetailerApp*Action` flows
- CSRF token errors during retailer Shopify OAuth (`invalid` / `expired`)
- Retailer Shopify webhook processing issues (inventory/order/product/location/shop updates)
- Retailer POS Shopify product/inventory/order sync failures
- Retailer Shopify app uninstall/reinstall side effects on retailer link state
- Retailer Shopify auth/access token failures that trigger retailer unlink/relink behavior

### Out of scope — defer to a sibling specialist or owner

- **Brand-side Shopify** (Shopify Sales Channel app, brand catalog/imports, brand OAuth,
  brand price/inventory/SOT sync, brand widgets, `link/brand/sync/shopify/`,
  `faire/brand/**/*Shopify*`, `GetShopifySalesChannelApp*`, `GetShopifyBrand*`,
  `GetShopifyImports*`, `GetShopifySellingMethod*`, `GetShopifyPriceSync*`) → owned by **BCG**.
  Defer to [backend-rca-generalist](../backend-rca-generalist/SKILL.md) (or a future BCG-specific skill) and set
  `who_should_own="BCG"` in any handoff.
- Clover, Square, Lightspeed POS issues → [backend-rca-retailer-pos-clover](../backend-rca-retailer-pos-clover/SKILL.md), [backend-rca-retailer-pos-square](../backend-rca-retailer-pos-square/SKILL.md) or [backend-rca-retailer-pos-lightspeed](../backend-rca-retailer-pos-lightspeed/SKILL.md)
- Pure frontend Shopify behavior with no `shop-integration` backend signal → [backend-rca-generalist](../backend-rca-generalist/SKILL.md)

## Required inputs

- `ticket_key` — Jira ticket ID (for example, FD-313085)
- `prompt` (optional) — extra context from the caller

## Domain context (Retailer Shopify POS key systems)

- Retailer OAuth + CSRF validation for retailer install flows
  (`GetShopifyRetailerAppOAuthRedirectAction`, `GetShopifyRetailerAppOAuthResultAction`,
  `GetShopifyRetailerAppReauthorizeRedirectAction`)
- Shopify access token exchange and access scope handling for retailer links
- Retailer auth failure listener and relink/unlink transitions
  (`ShopifyPosLinkAuthenticationFailureListener`)
- Retailer-bound webhook topics: inventory, orders, products/listings, locations, app uninstalled,
  shop update, bulk operations
- Retailer pullers and tasks: products, inventory levels, orders, locations, collections,
  metafields (under `syncpos/shopify/**`)
- Retailer linking state machine: `DRAFT`, `LINKING`, `LINKED`, `UNLINKED`

## Evidence contract

- Do NOT state a root cause unless supported by code, logs, or explicit ticket evidence.
- Distinguish settings/configuration behavior from true backend defects.
- Distinguish Shopify upstream failures from internal parsing/state-machine defects.
- Distinguish retailer-side vs brand-side Shopify code paths — if the failure is brand-side,
  hand off to BCG instead of synthesizing a retailer-POS RCA.
- If evidence is insufficient, set `confidence=low` and populate `missing_info`.

## Available MCP tools

See `backend-rca-retailer-pos/SKILL.md` for the full shared tool list and conventions.
Key additions for Shopify: use `datadog:get_datadog_metric_query` with APM span metrics
(e.g. `trace.servlet.request.hits{service:shop-integration-web,resource_name:*shopify*}`)
to detect request-level error spikes for retailer Shopify endpoints.

Use Datadog MCP tools instead of curl. Production logs only; exclude staging/test.

---

## Operation: assess_relevance

Fetch Jira ticket `ticket_key` with comments via `jira:fetch_jira_issue`.

Mark relevant (`skipped=false`) when the ticket mentions the **retailer** Shopify path:

- Retailer Shopify POS linking/install issues
- Retailer Shopify OAuth callback/authorization failures, CSRF errors
- Retailer Shopify webhook processing failures
- Retailer POS Shopify product/inventory/order/location sync issues
- Labels indicating retailer Shopify integration (for example, `Fairesync Integration Shopify`,
  `Retailer Link Shopify`, `shopify-integration` _in a retailer POS context_)

Mark not relevant (`skipped=true`) when:

- The issue is Clover/Square/Lightspeed specific
- The issue is **brand-side Shopify** (Sales Channel, brand catalog, brand OAuth, brand
  inventory/price sync, brand widgets) — set `skip_reason="brand-side Shopify, owned by BCG"`
  so the dispatcher can route to a BCG specialist or the generalist
- The issue is Shopify-only frontend behavior with no integration backend signals
- The issue is clearly non-POS and unrelated to Shopify integration

Extract: `summary`, `description_excerpt` (first ~600 chars), `error_messages` (exact strings/codes
when present), `affected_services`, `timeline_hint`.

---

## Operation: analyze_code

Depends on: `assess_relevance` (when not skipped).

Search Kotlin only. Focus directories (retailer-only):

- `shop-integration/src/main/kotlin/com/faire/shop_integration/syncpos/shopify/`
  (retailer POS sync, webhooks, pullers)
- `shop-integration/shop-integration-shopify-common/src/main/kotlin/com/faire/shop_integration/pos/shopify/`
  (CSRF token store, signature validator, API key provider)
- `shop-integration/src/main/kotlin/com/faire/shop_integration/link/retailer/sync/shopify/`
  (retailer product pusher and retailer sync job)
- `shop-integration/src/main/kotlin/com/faire/shop_integration/link/retailer/`
  — the retailer-app OAuth entry points
  (`GetShopifyRetailerAppOAuthRedirectAction`, `GetShopifyRetailerAppOAuthResultAction`,
  `GetShopifyRetailerAppReauthorizeRedirectAction`).
  Sales-channel actions under `shopify_sales_channel/oauth/` (`GetShopifySalesChannelApp*`) are
  brand-side and out of scope.

Explicitly **exclude** brand-side directories:

- `shop-integration/shop-integration-brands-shopify/src/main/kotlin/com/faire/shop_integration/link/brand/sync/shopify/`
- `shop-integration/shop-integration-brands-shopify/src/main/kotlin/com/faire/shop_integration/faire/brand/**/*Shopify*`
- Anything matching `*SalesChannel*` or `*BrandShopify*`

Look for:

1. Retailer OAuth/CSRF classes (`GetShopifyRetailerApp*Action`, `ShopifyCSRFTokenStore` in
   `pos/shopify/`)
2. Retailer auth failure listener (`ShopifyPosLinkAuthenticationFailureListener` in
   `syncpos/shopify/client/`)
3. Retailer webhook handlers (`syncpos/shopify/webhook/Shopify*JobHandler`)
4. Retailer puller jobs/tasks (`syncpos/shopify/**/Shopify*Puller*`)
5. Retailer link state transitions and relink request logic

Limit `suspected_code_areas` to the 2 most relevant files.

Outputs: `suspected_code_areas`, `root_cause_hypothesis`, `recent_relevant_prs` (≤2),
`confidence_hint`.

---

## Operation: correlate_logs

Depends on: `analyze_code` (when `assess_relevance` not skipped).

Correlate with production logs to determine first occurrence, scope, and impact.

Search strategy:

1. Use `affected_services` from `assess_relevance` to scope the Datadog `service:` filter; default
   to `shop-integration-web` and `shop-integration-worker` when none is given.
2. Start with ticket error strings (for example, `CSRF token is expired`, retailer webhook/puller
   failures).
3. Search for queue/job names tied to suspected retailer code areas (exclude brand/sales-channel
   queue prefixes).
4. Group by retailer/brand/session tags (`@faire.retailer.token`, `@faire.brand.token`,
   `@faire.pos_link.token`) to estimate impact.

Quantify: `first_occurrence`, `error_count`, `affected_retailers_count`, `affected_brands_count`,
`log_patterns`, `datadog_links`, `missing_info`.

---

## Operation: synthesize_rca_report

Depends on: `correlate_logs` (when `assess_relevance` not skipped).

Output guidelines:

- Confidence: high (code + logs align), medium (single strong signal), low (insufficient evidence).
- Separate configuration expectation mismatches from backend defects.
- Distinguish upstream Shopify API failures vs internal code/state-machine defects.
- Set `who_should_own="Shipping"` — the **retailer** Shopify POS integration is owned by Shipping.
  (Note: the `FAIRESYNC_INTEGRATION_SHOPIFY` proto pod annotation maps to BOAT, but that
  annotation predates the retailer/brand split and is misleading for retailer POS tickets. Use
  Shipping for retailer POS Shopify; use BCG for brand-side Shopify.)
- If the investigation reveals the ticket is actually brand-side Shopify, do **not** synthesize a
  retailer-POS RCA — skip with reason "brand-side Shopify, owned by BCG" and recommend handoff.
