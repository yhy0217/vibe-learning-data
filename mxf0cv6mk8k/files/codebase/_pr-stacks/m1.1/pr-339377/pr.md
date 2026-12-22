# PR #339377: [FBF-345607] Add brand_token index on product_option_fulfillment_preferences

- **URL**: https://github.com/Faire/backend/pull/339377
- **State**: OPEN (Draft)
- **Branch**: `hanyu.yao/fbf-345607-fulfillment-preferences-brand-index` -> `hanyu.yao/fbf-345606-start-named-entity-backfill-rpc` (HEAD `32881b4664c0`)
- **Author**: hanyuy-faire
- **Updated**: 2026-12-21T06:12:43Z
- **Changed files (1, fetched full snapshots: 1)**:
  - `catalogs/catalogs-database/src/main/resources/db/migration/com/faire/catalogs/v202612110139__catalogs.sqm` (+1/-0)

## Description

<!-- CURSOR_AGENT_PR_BODY_BEGIN -->
- **Linear:** Part of FBF-345607
- **Eng Design:** [M1.1 Named Filtered Event Backfill RPC](https://app.notion.com/p/4312efb5c25a80669745eee868634206)

### Why

`product_option_fulfillment_preferences` currently has no index starting with `brand_token`, so brand-scoped named backfill queries would scan the table. Adding a composite index on `(brand_token, product_option_token)` enables index-backed keyset pagination by brand while keeping the migration isolated ahead of the follow-up PR that registers the `catalogs` named backfill filters.
<!-- CURSOR_AGENT_PR_BODY_END -->

<div><a href="https://cursor.com/agents/bc-a8ff5ae4-b79a-5683-8e3e-7818d1b5e73b?cursor_ref=pr_footer&cursor_cta=open_in_web"><picture><source media="(prefers-color-scheme: dark)" srcset="https://cursor.com/assets/images/open-in-web-dark.png"><source media="(prefers-color-scheme: light)" srcset="https://cursor.com/assets/images/open-in-web-light.png"><img alt="Open in Web" width="114" height="28" src="https://cursor.com/assets/images/open-in-web-dark.png"></picture></a>&nbsp;<a href="https://cursor.com/background-agent?bcId=bc-a8ff5ae4-b79a-5683-8e3e-7818d1b5e73b&cursor_ref=pr_footer&cursor_cta=open_in_cursor"><picture><source media="(prefers-color-scheme: dark)" srcset="https://cursor.com/assets/images/open-in-cursor-dark.png"><source media="(prefers-color-scheme: light)" srcset="https://cursor.com/assets/images/open-in-cursor-light.png"><img alt="Open in Cursor" width="131" height="28" src="https://cursor.com/assets/images/open-in-cursor-dark.png"></picture></a>&nbsp;</div>



## Issue Comments (2)

### linear-code (2026-12-11T01:49:35Z)

<!-- linear-linkback -->
<details>
<summary><a href="https://linear.app/faire/issue/FBF-345607/m11b-catalogs-add-preferences-brand-token-index-and-register-3-named">FBF-345607 M1.1b: [catalogs] Add preferences brand_token index &amp; register 3 named backfill filters</a></summary>
<p>

**Design Sketch:** [M1.1 Named Filtered Event Backfill RPC (core-events + Backfila)](<https://app.notion.com/p/4312efb5c25a80669745eee868634206>)

### Scope (Phase 2 `catalogs` Adoption PR Stack — after M1.1a platform lands)

* **PR 4 (**`catalogs-database`**):** Add CRDB migration creating `INDEX (brand_token, product_option_token)` on `product_option_fulfillment_preferences` (aligned per Q1; keep `products` and `product_options` indexes as-is).
* **PR 5 (**`catalogs`**):**
  * Add `BrandBackfillFilterParams` proto in `catalogs`'s client proto (NOT `event_backfill_service.proto`) with `[(.faire.common.tokenType) = BRAND, (.faire.validation.minSize) = 1, (.faire.validation.maxSize) = 20]`.
  * Register the 3 indexed Yawn named filters (`BRAND_NON_DELETED_PRODUCTS`, `BRAND_PRODUCT_OPTIONS`, `BRAND_FULFILLMENT_PREFERENCES`, with `Preferences` overriding `loadBatch` for `LEFT OUTER JOIN` prefetch + summary warn on orphan rows) via the `MapBinder` registry.
  * Add end-to-end CRDB component tests and close superseded PRs `#334345` / `#335795`.
</p>
</details>
<!-- linear-review-link -->
<p><a href="https://linear.app/faire/review/fbf-345607-add-brand-token-index-on-product-option-fulfillment-9723860f44ab?openGuide=true">Review in Linear</a></p>


### faire-github-actions (2026-12-21T06:12:42Z)

This pull request has been automatically marked as stale due to inactivity. It will be closed if no further activity occurs.

## Reviews (0)

## Inline Review Comments (0)
