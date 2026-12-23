---
name: backend-rca-brand-shopify
description: >
  Root cause analysis for brand-side Shopify Sales Channel integration defects in the
  `shop-integration` service — where a brand installs Faire's Shopify Sales Channel app and their
  Shopify catalog syncs to their Faire catalog. Covers product & variant import/matching, inventory
  sync, price sync, and content sync (images, GTIN/UPC, title, description). Use for tickets like
  "GTIN not synced to Faire", "Shopify images not syncing", "inventory mismatch between Faire and
  Shopify", "committed units discrepancy", "product import merged two products", "variant not
  importing", or any "[Shopify]" brand integration bug. Investigates current state in Snowflake
  (`ANALYTICS.RETAILERS_POS`, `ANALYTICS.CATALOGS`), historical state via the Entity Change Log, and
  live state via the Shopify Admin API (Faire CLI `manual-request`). NOT for retailer POS
  (Faire-as-POS, retailer connects their Shopify) — use backend-rca-retailer-pos-shopify (`.agents/skills/backend-rca-retailer-pos-shopify/SKILL.md`) for that.
disable-model-invocation: true
user-invocable: true
metadata:
  product_area: BRAND_SHOPIFY_OTHER
  id: 6c7967b3-6a9a-4cce-a04b-ee1cd69f6d4f
  version: 6
---

# Brand Shopify Sales Channel Integration RCA

Investigation playbook for the **brand-side** Shopify integration: a brand installs Faire's Shopify
Sales Channel app on their Shopify store, and their Shopify products/variants/inventory/price/content
sync to (and from) their Faire catalog. The code lives in the `shop-integration` service.

These investigations are **state-reconciliation** problems across three systems. Most of the work is
comparing what each system holds _now_ and _over time_, not reading stack traces. Lean on Snowflake
(current state), the Entity Change Log (history), and the Shopify Admin API (ground truth on
Shopify), then use Datadog + code to explain the discrepancy.

## Prerequisites

Before running this skill, read the **rca-protocol** skill, which defines the self-selection
protocol and investigation principles shared across RCA specialists. This skill defines the
domain-specific investigation procedure and relevance signals.

1. Check `.agents/skills/rca-protocol/SKILL.md` (backend-local copy, if present)
1. If not found, check `shared-eng/skills/rca-protocol/SKILL.md` (cross-repo shared copy)
1. If neither is available, **halt** and inform the user that the rca-protocol skill is missing.

## Self-selection

Per the rca-protocol self-selection protocol, assess relevance before investigating:

- **Relevant (`skipped=false`) → proceed** when the ticket matches a "When to use" signal below.
- **Not relevant (`skipped=true`) → return the rca-protocol skip response immediately** when the
  ticket matches an "Out of scope" signal. Use these `skip_reason` / routing hints:
  - Retailer POS Shopify (Faire _is_ the POS) → `skip_reason="retailer POS Shopify"`, route to
    [backend-rca-retailer-pos-shopify](../backend-rca-retailer-pos-shopify/SKILL.md).
  - Clover / Square / Lightspeed → `skip_reason="<provider> POS"`, route to
    [backend-rca-retailer-pos-clover](../backend-rca-retailer-pos-clover/SKILL.md), [backend-rca-retailer-pos-square](../backend-rca-retailer-pos-square/SKILL.md) or [backend-rca-retailer-pos-lightspeed](../backend-rca-retailer-pos-lightspeed/SKILL.md).
  - Pure frontend / Shopify-app UI bug with no `shop-integration` backend signal →
    `skip_reason="frontend-only, no shop-integration signal"`, route to [backend-rca-generalist](../backend-rca-generalist/SKILL.md).

## When to use

Use for brand Shopify Sales Channel tickets, e.g.:

- Product / variant **import**: a Shopify product didn't import, imported wrong, or two distinct
  Shopify products got merged into one Faire product (or vice versa).
- **Variant matching**: a Shopify variant isn't matched to the right Faire product option.
- **Inventory sync**: counts disagree between Faire and Shopify; inventory not repopulating;
  committed/allocated units look wrong.
- **Price sync**: wholesale/retail price wrong on Faire or not pushed to Shopify.
- **Content sync**: GTIN/UPC, images, title, description, weight, country-of-origin, HS code not
  reflected on Faire.

### Out of scope

- **Retailer POS Shopify** (Faire _is_ the POS; a _retailer_ connects their Shopify store) →
  [backend-rca-retailer-pos-shopify](../backend-rca-retailer-pos-shopify/SKILL.md). Tell-tale: `GetShopifyRetailerApp*`, retailer link state,
  retailer order/inventory pull.
- Clover / Square / Lightspeed → the matching [backend-rca-retailer-pos-clover](../backend-rca-retailer-pos-clover/SKILL.md), [backend-rca-retailer-pos-square](../backend-rca-retailer-pos-square/SKILL.md) or [backend-rca-retailer-pos-lightspeed](../backend-rca-retailer-pos-lightspeed/SKILL.md).
- Pure frontend/Shopify-app UI bugs with no `shop-integration` backend signal → [backend-rca-generalist](../backend-rca-generalist/SKILL.md).

> Note on the retailer/brand split: brand-side Shopify is owned by **BCG (Brand Catalog & Growth)**,
> which is why [backend-rca-retailer-pos-shopify](../backend-rca-retailer-pos-shopify/SKILL.md) hands it off to BCG. The brand Sales Channel code
> lives in `shop-integration` (this skill's scope) and the shop-integration DB replicates to the
> `ANALYTICS.RETAILERS_POS` schema. Use **this** skill to investigate brand-side Shopify, and route
> the conclusion to BCG.

## The three systems and the sync direction

```text
   Shopify store                 shop-integration (mirror + matching)            Faire catalog
   ─────────────                 ────────────────────────────────────            ─────────────
   products       ──pull──▶  pos_products ─┐                          ┌─▶  faire_brand_products      (catalogs.products)
   variants       ──pull──▶  pos_product_options ─┐  brand_product_   ├─▶  faire_brand_product_options (catalogs.product_options)
   inventory      ◀─push/pull─▶                    │  option_matches  │     (+ prices)
   price/content  ◀─push/pull─▶                    └──────────────────┘
                              brand_links  = per-brand integration preferences (all the sync toggles)
                              pos_links    = the Shopify store app install (OAuth token, shop, state)
```

- **`pos_*`** tables = Faire's mirror of the brand's **Shopify** catalog.
- **`faire_brand_*`** tables in shop-integration = a replicated read view of the brand's **Faire**
  catalog (source of truth = the `catalogs` service: `ANALYTICS.CATALOGS.PRODUCTS` /
  `PRODUCT_OPTIONS` / `PRODUCT_OPTION_PRICES`).
- **`brand_product_option_matches`** = the join that links a Shopify variant (`pos_product_option`)
  to a Faire product option (`faire_brand_product_option`). This is the heart of the integration.
- **`brand_links`** = every sync preference/toggle (`pushUpc`, `pushImages`, `inventory_sync_enabled`,
  `pushPrices`, `automaticProductMatching`, …). **Most "X is not syncing" bugs start here:** a sync
  is gated by a toggle that is off, or was turned on after the data was last synced.

See [reference.md](reference.md) for the full table/column catalog, entity↔table↔file mapping, the
Shopify Admin API cookbook, and a query cookbook.

## Tools

- **Snowflake** (`snowflake_query`) — current state and history. Current state under
  `ANALYTICS.RETAILERS_POS.*` (shop-integration) and `ANALYTICS.CATALOGS.*` (Faire catalog); history
  under `ANALYTICS.KINESIS.{FAIRESYNC,CATALOGS}_ENTITY_CHANGE_LOG`.
- **Entity Change Log (ECL)** — for any "when/what was it before" question. The query patterns you
  need are inlined in `reference.md` (the ECL cookbook + `COLUMN_NAME` cheat-sheet), so you don't
  depend on anything else; the standalone **`entity-change-log`** skill in shared-eng
  ([`skills/entity-change-log/SKILL.md`](https://github.com/Faire/shared-eng/blob/main/skills/entity-change-log/SKILL.md))
  has the full mechanism if it's
  installed. Key facts: ECL `ENTITY_ID` = numeric `id` (resolve it from the token first); `TABLE_NAME`
  = the SQL `@Table` name (`brand_links`, `pos_product_options`, …); `COLUMN_NAME` = the Kotlin field
  name; `MDC_OP` links a change to the Datadog operation that made it.
- **Shopify Admin API** via Faire CLI `manual-request` — ground truth on the brand's Shopify store.
  See "Shopify Admin API" below.
- **Datadog** (`get_datadog_logs`, span metrics) — service `shop-integration-web` /
  `shop-integration-worker`. Filter by brand token, pos_link token, product/option tokens, or an
  ECL `MDC_OP`.
- **Jira** (`getJiraIssue`, `searchJiraIssuesUsingJql`) — fetch the ticket and find similar
  past tickets (see "Find similar issues").

## Shopify Admin API (ground truth)

Use the proxy action
`shop-integration/src/main/kotlin/com/faire/shop_integration/syncpos/common/manual_request/PosAdminManualRequestAction.kt`
(`posType` = `shopify`) via the Faire CLI. It forwards a request to the brand's Shopify store using the store's stored OAuth
token, identified by the `pos_link` token (`rpos_…`):

```bash
faire api call -x POST --env production \
  -H "Accept: application/json" -H "Content-Type: text/plain; charset=utf-8" \
  --raw --data='{"query":"{ shop { name myshopifyDomain } }"}' \
  "/shop-integration-api/shopify/admin/<POS_LINK_TOKEN>/manual-request?path=graphql.json"
```

CLI flags: `-x`/`-X` HTTP method, `--env` environment, `-H` header, `--raw`, `--data` body. The
`path` query param selects the Shopify API: `graphql.json` → GraphQL (POST a `{"query":"…"}` body);
a REST path (e.g. `products/123.json`) → REST. `override_api_version` is available.

**Critical constraints:**

- **Read-only GraphQL queries run in production** (`--env production`). In prod, POST is accepted
  only for `path=graphql.json` with query-only bodies — `ShopifyGraphQLMutationGuard` (PR #265893 /
  FD-256942) rejects any mutation/subscription (403 `GraphQL mutation operations are not allowed in
production`), a non-`graphql.json` POST i.e. a REST write (403), and an unparseable / operation-less
  body (400). Most RCAs target the production store, so prefer `--env production` for read queries.
- **Mutations and REST writes require a non-prod env** — use `--env new_staging` (the staging store
  must have a valid link/token). REST **GET** reads work in prod.
- Requires ADMIN role + `DEFAULT_EMPLOYEE` capability; the `pos_link` must be Shopify and not
  `UNLINKED`.
- GraphQL schema: <https://shopify.dev/docs/api/admin-graphql/latest>. Useful queries: `shop`,
  `product(id:)`, `productVariant(id:)`, `inventoryItem`/`inventoryLevels`, `product { media }`.
  See [reference.md](reference.md) for concrete query bodies.

## Investigation workflow

Run these in order; stop early once the discrepancy is explained.

### 0. Self-selection

Apply the self-selection check above. If the ticket is out of scope, return the rca-protocol skip
response and stop.

### 1. Parse the ticket → extract identifiers and area

Pull the ticket (`getJiraIssue`, `responseContentFormat: markdown`) **including comments / Zendesk
tab**. Extract: brand token (`b_…`), product token(s) (`p_…`), product option token(s) (`po_…`),
SKUs, example item names, and which **area** it is (import / matching / inventory / price / content).
Convert relative dates to absolute.

### 2. Establish the identifier chain

From the brand token, resolve the full chain (queries in [reference.md](reference.md)):

- `faire_brands` → the brand row (`brand_token`, numeric id).
- `brand_links` → the integration row and **all sync toggles** + `linkState` + `setupStage`.
- `pos_links` → the Shopify store install (`linkState`, `merchantId`, auth failures, `relinkRequired`).
- For each affected SKU/option: `pos_product_options` (Shopify side), `faire_brand_product_options`
  (Faire side), and the `brand_product_option_matches` row joining them (and its `match_status`).

This alone resolves many tickets — e.g. an unmatched variant (`match_status != MATCHED`), an unlinked
store, or a sync toggle that's off.

**Entity-correlation guard (rca-protocol §2):** before attributing any state or log error to the
ticket's entity, confirm the identifiers actually map. Resolve tokens ↔ numeric ids ↔ `merchantId`
yourself and verify the affected SKU/option in the data is the one the ticket names. When a log error
references a different identifier (e.g. a `merchantId` or pos option id) than the ticket (e.g. a brand
or option token), search for logs containing **both** before concluding they're the same incident —
do not assume the match.

### 3. Check current state in Snowflake

Compare the three systems for the affected entity: Shopify mirror (`pos_*`) vs Faire
(`faire_brand_*` / `ANALYTICS.CATALOGS.*`). Identify _which_ value disagrees and _in which direction_.

### 4. Check live Shopify state

For anything that depends on what Shopify _currently_ holds (and to rule out a stale mirror), query
the Shopify Admin API via `manual-request`. Compare Shopify ground truth vs `pos_*` mirror vs Faire.

### 5. Reconstruct the timeline (ECL)

This is usually the decisive step. Use the ECL query cookbook in `reference.md` (or the standalone
**`entity-change-log`** skill in shared-eng
([`skills/entity-change-log/SKILL.md`](https://github.com/Faire/shared-eng/blob/main/skills/entity-change-log/SKILL.md)),
if installed). Typical questions:

- **When was the gating toggle enabled?** e.g. `brand_links.pushUpc`, `pushImages`,
  `inventory_sync_enabled`, `pushPrices`. If the toggle was enabled _after_ the field last changed on
  Shopify, the value was never (re)synced — often the whole story.
- **When did the source field change?** e.g. `pos_product_options.upc`, `…sku`, inventory.
- **When did the match form/break?** `brand_product_option_matches.match_status` /
  `pos_product_option_id` for that match row.
- Grab the `MDC_OP` of the relevant change and pivot to Datadog (step 6).

### 6. Hypothesize → similar issues → Datadog → code

Open the matching per-area playbook (table below), form a concrete hypothesis, then:

- **Find similar issues** (often the fastest path to a known root cause). JQL examples:
  `project = FD AND text ~ "Shopify GTIN"`, `project = FD AND text ~ "Shopify inventory"`,
  `project = FD AND labels in ("Fairesync Integration Shopify")`. Read resolved ones for the fix.
- **Datadog**: service `shop-integration-worker`/`-web`, filter by brand/pos_link/option token or the
  ECL `MDC_OP`; look at the relevant job (per-area playbooks name them). Production logs only. Apply
  the entity-correlation guard (§2) — confirm any error you cite is for the ticket's entity.
- **Code**: read the gating + sync class for the area to confirm the mechanism.

### 7. Synthesize

Separate **expected behavior / configuration** (toggle off, store unlinked, variant intentionally
unmatched, Shopify-side data missing) from a **true backend defect**, and state that distinction
explicitly. Rate your confidence honestly and call out missing information.

As you work through steps 3–6, **keep every query and command you run** (with the real resolved
ids/tokens, not placeholders) and the key value(s) each returned — reproduce them verbatim in your
evidence so an engineer can re-run them. Do not paraphrase a finding without the query that
produced it.

## Per-area playbooks

Identify the area in step 1, then open the matching playbook for the governing toggles, key tables,
key code, and common root-cause hypotheses:

| Area              | Use when the ticket is about                                                                                       | Playbook                                                                     |
| ----------------- | ------------------------------------------------------------------------------------------------------------------ | ---------------------------------------------------------------------------- |
| Import & matching | a Shopify product/variant didn't import, imported wrong, merged/split, or a variant matched the wrong Faire option | [areas/product-import-and-matching.md](areas/product-import-and-matching.md) |
| Inventory sync    | counts disagree between Faire and Shopify, inventory not repopulating, committed/on-hand mismatch                  | [areas/inventory-sync.md](areas/inventory-sync.md)                           |
| Price sync        | wholesale/retail price wrong on Faire or not pushed to Shopify                                                     | [areas/price-sync.md](areas/price-sync.md)                                   |
| Content sync      | GTIN/UPC, images, title, description, weight, HS code, or country of origin not reflected on Faire                 | [areas/content-sync.md](areas/content-sync.md)                               |

## Ownership and configuration vs. defect

`shop-integration`'s brand Shopify Sales Channel integration (import/matching, inventory, price,
and content sync) is owned by **BCG (Brand Catalog & Growth)**. Retailer-side Shopify belongs to
[backend-rca-retailer-pos-shopify](../backend-rca-retailer-pos-shopify/SKILL.md), not this skill.

Always separate **expected behavior / configuration** (toggle off, store unlinked, variant
intentionally unmatched, missing/invalid Shopify-side data) from a **true backend defect** — state
explicitly which one a discrepancy is, rather than inventing a defect when the data is simply
unsynced by design.

### Reproducibility requirement (do not skip)

Whenever the RCA rests on data, back every claim with the exact query or command that produced
it — Snowflake (current state + ECL), Shopify `manual-request`, and Datadog — **verbatim and
runnable**:

- Paste the **exact** text with the **real resolved ids/tokens filled in** — never the
  `<placeholder>` or templated forms from `reference.md` (e.g. write `ENTITY_ID = 4064`,
  `TABLE_NAME = 'brand_links'`, the real `rpos_…` token), so it can be copy-pasted and reproduced.
- Pair each query with a one-line note on **what it shows** and the **key value(s) it returned** (the
  specific rows/timestamps/fields that matter, not a full dump).
- For Datadog, include the exact query string and an inline link if available; for `manual-request`,
  include the full `faire api call …` command and the relevant response fields.
- If a claim has no query/command behind it, flag it as an assumption, not as evidence.

Example evidence bullet:

```text
Timeline (ECL) — pushUpc was enabled after the Shopify upc last changed, so it was never re-synced:
  SELECT CHANGED_AT, OLD_VALUE, NEW_VALUE, MDC_OP
  FROM ANALYTICS.KINESIS.FAIRESYNC_ENTITY_CHANGE_LOG
  WHERE ENTITY_ID = 4064 AND TABLE_NAME = 'brand_links' AND COLUMN_NAME = 'pushUpc'
  ORDER BY CHANGED_AT DESC;
  → pushUpc flipped false→true at 2026-05-20 14:02 UTC; pos_product_options.upc (ENTITY_ID
    317960575) last changed 2026-03-11 — set before the toggle, so it was never re-synced.
```

Do not assert a root cause unless current state, timeline, or code/logs support it.
