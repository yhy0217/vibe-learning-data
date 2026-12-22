# PR #339384: [FBF-345607] Register catalogs named brand event backfill filters and params proto

- **URL**: https://github.com/Faire/backend/pull/339384
- **State**: OPEN (Draft)
- **Branch**: `hanyu.yao/fbf-345607-catalogs-named-brand-backfill-filters` -> `hanyu.yao/fbf-345607-fulfillment-preferences-brand-index` (HEAD `423425cd51bf`)
- **Author**: hanyuy-faire
- **Updated**: 2026-12-21T06:12:45Z
- **Changed files (10, fetched full snapshots: 10)**:
  - `catalogs/catalogs-products/src/componentTest/kotlin/com/faire/catalogs/products/backfill/BUILD.bazel` (+67/-0)
  - `catalogs/catalogs-products/src/componentTest/kotlin/com/faire/catalogs/products/backfill/BrandEventBackfillFiltersComponentTest.kt` (+323/-0)
  - `catalogs/catalogs-products/src/main/kotlin/BUILD.bazel` (+2/-0)
  - `catalogs/catalogs-products/src/main/kotlin/com/faire/catalogs/products/CatalogsProductsImplementationModule.kt` (+2/-0)
  - `catalogs/catalogs-products/src/main/kotlin/com/faire/catalogs/products/backfill/BrandEventBackfillFiltersModule.kt` (+21/-0)
  - `catalogs/catalogs-products/src/main/kotlin/com/faire/catalogs/products/backfill/BrandFulfillmentPreferencesEventBackfillFilter.kt` (+75/-0)
  - `catalogs/catalogs-products/src/main/kotlin/com/faire/catalogs/products/backfill/BrandNonDeletedProductsEventBackfillFilter.kt` (+41/-0)
  - `catalogs/catalogs-products/src/main/kotlin/com/faire/catalogs/products/backfill/BrandProductOptionsEventBackfillFilter.kt` (+39/-0)
  - `protos/src/main/proto/faire/catalogs/BUILD.bazel` (+22/-0)
  - `protos/src/main/proto/faire/catalogs/products/brand_backfill_filter_params.proto` (+16/-0)

## Description

<!-- CURSOR_AGENT_PR_BODY_BEGIN -->
- **Linear:** FBF-345607
- **Eng Design:** [M1.1 Named Filtered Event Backfill RPC](https://app.notion.com/p/4312efb5c25a80669745eee868634206)

### Why

Downstream services such as `shipping` need to backfill brand-scoped `catalogs` product, option, and fulfillment preference events on demand without scanning full tables or exposing raw query predicates over RPC. Registering typed, indexed named event backfill filters in `catalogs` keeps query shapes and orphan-row handling owned by the source service while allowing callers to trigger targeted backfills through `StartNamedEntityBackfill`. Keeping `BrandBackfillFilterParams` in its own `catalogs` proto target lets callers validate and serialize parameters without depending on the core event backfill proto or unrelated `catalogs` RPCs.

Resolves FBF-345607
<!-- CURSOR_AGENT_PR_BODY_END -->

<div><a href="https://cursor.com/agents/bc-fa2bcdfb-e494-5b4a-862c-4480f35d7a1f?cursor_ref=pr_footer&cursor_cta=open_in_web"><picture><source media="(prefers-color-scheme: dark)" srcset="https://cursor.com/assets/images/open-in-web-dark.png"><source media="(prefers-color-scheme: light)" srcset="https://cursor.com/assets/images/open-in-web-light.png"><img alt="Open in Web" width="114" height="28" src="https://cursor.com/assets/images/open-in-web-dark.png"></picture></a>&nbsp;<a href="https://cursor.com/background-agent?bcId=bc-fa2bcdfb-e494-5b4a-862c-4480f35d7a1f&cursor_ref=pr_footer&cursor_cta=open_in_cursor"><picture><source media="(prefers-color-scheme: dark)" srcset="https://cursor.com/assets/images/open-in-cursor-dark.png"><source media="(prefers-color-scheme: light)" srcset="https://cursor.com/assets/images/open-in-cursor-light.png"><img alt="Open in Cursor" width="131" height="28" src="https://cursor.com/assets/images/open-in-cursor-dark.png"></picture></a>&nbsp;</div>



## Issue Comments (2)

### linear-code (2026-12-11T02:15:26Z)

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
<p><a href="https://linear.app/faire/review/fbf-345607-register-catalogs-named-brand-event-backfill-filters-and-7c25f0f2b3ba?openGuide=true">Review in Linear</a></p>


### faire-github-actions (2026-12-21T06:12:44Z)

This pull request has been automatically marked as stale due to inactivity. It will be closed if no further activity occurs.

## Reviews (0)

## Inline Review Comments (0)
