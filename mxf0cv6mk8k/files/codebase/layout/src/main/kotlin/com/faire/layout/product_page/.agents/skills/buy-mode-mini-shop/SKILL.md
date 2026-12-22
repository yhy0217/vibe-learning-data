---
name: buy-mode-mini-shop
description: >-
  Behavior guide for journey-aware Buy Mode PDP recommendations. Use when changing
  BuyModePdpTreatmentProducer, MiniShopProductAllocator, the new-since-last-order
  carousel, or PDP cross-brand suppression.
metadata:
  product_area: PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS
  spec_kind: feature-guide
  id: df50d96e-1d96-41cc-b21c-9df1638a53da
  version: 1
paths:
  - "layout/src/main/kotlin/com/faire/layout/product_page/BuyMode*.kt"
  - "layout/src/main/kotlin/com/faire/layout/product_page/MiniShop*.kt"
  - "layout/src/main/kotlin/com/faire/layout/product_page/ProductPageMiniShop*.kt"
  - "layout/src/main/kotlin/com/faire/layout/product_page/ProductPageRecommenderSource.kt"
  - "layout/src/main/kotlin/com/faire/layout/product_page/ProductPageContinueYourBrandPageSearchSduiProducerRecommender.kt"
  - "layout/src/main/kotlin/com/faire/layout_compiler/producers/ProductPageViewLayoutProducerGraph.kt"
  - "layout/src/main/kotlin/com/faire/layout/actions/GetLayoutV3ProductPageLayoutAction.kt"
  - "layout/src/main/kotlin/com/faire/layout/product_page/ProductPageProductsYouMightKnowSduiProducerRecommender.kt"
  - "layout/src/main/kotlin/com/faire/layout/product_page/ProductPagePopularWithStoresLikeYoursSduiProducerRecommender.kt"
  - "layout/src/main/kotlin/com/faire/layout/product_page/ProductPageEcoFriendlySduiProducerRecommender.kt"
---

# Buy Mode mini shop

## Feature summary

Eligible retailers see same-brand PDP recommendations based on their history with
that brand. New-to-brand retailers see bestsellers; returning retailers see
products added since their last order. Both can see a collection and the brand grid.

## Scope and boundaries

`GetLayoutV3ProductPageLayoutAction` serves Buy Mode through `GET /api/v3/layout/product-page`.
The legacy POST and the two standalone `more-from-brand` GET routes use the legacy fetcher and compiler,
not the Buy Mode graph. The POST allows all roles despite the compiler's `LoggedOut` name.
This feature does not change shared Brand Page recommendation services or similar products.
See [PDP routing](../../../../../../../../../../.agents/skills/pdp-routing/SKILL.md) for the other PDP read paths.
Visible Continue Your Search data supplies the allocator's highest-priority slot.
The GET action parses `bQ`, `bF`, and `bS` from Brand Page links. Continue Your Search
keeps its own gates, position, five-product minimum, cap of 30, and on-view assignment.
Hidden experiment spacers and below-minimum results claim nothing.

## Eligibility and state

`PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106` selects the bucket only for a retailer
whose account is at least 30 days old. Order status and first-order age do not
determine account eligibility. Missing account age is ineligible.

One graph-produced immutable decision serves all recommenders and is carried in their
data through adjustment and conversion. There is no decision cache or render-time history
lookup. Unexpected treatment-resolution failures keep collection, the more-from-brand grid,
and Shop All in legacy behavior without Buy Mode assignment. Other Buy Mode consumers stay
hidden; unrelated page nodes remain available.
Both eligible buckets resolve the
brand journey through the replica of `retailer_purchased_products`: any ORDERED
purchase makes the journey returning, and the maximum `lastOrderedAt` is the anchor.
`lastPendingAt` does not move the anchor; a pending row's retained `lastOrderedAt`
still contributes. Null purchase states are ignored. Unknown journeys retain control rendering.

## Recommendation flow

Known treatment journeys suppress PDP products-you-might-know, both
popular-with-stores-like-yours variants, and eco-friendly recommendations.
Control and Unknown treatment can still render those components. A visible component
can assign Buy Mode for a known control journey; Unknown never emits a Buy Mode assignment.
Assignment-only PSLY placeholders keep their own experiment assignment but do not
assign Buy Mode, because no carousel is visible.
Ineligible requests retain existing behavior without the Buy Mode assignment.

The mini shop renders grid, journey carousel, then collection. Each new carousel
needs six distinct products after higher-priority visible-row claims. The allocator
evaluates drop subsets from the original candidates, including carousels initially
hidden below six. It tries fewer forced drops first, with collection before journey,
skipping subsets with absent sections. The first subset reaching
`min(6, max(gridTarget, 0))` wins. Otherwise the largest grid wins, with ties keeping
the fewest drops, then the same collection-before-journey preference. No-benefit
drops retain the baseline. Each allocation is evaluated at most once.
Only each carousel's first six products are reserved; tails may overlap other visible rows, tails, and the grid.
Claim priority is Continue Your Search → collection → journey → grid; Continue Your Search is not droppable.
Grids retain distinct unclaimed products in input order and may stay short or empty without CYS top-up.
The standalone Shop All button uses the allocated treatment grid's presence for spacing;
the SDUI brand header uses it for the grid explanation.
Treatment bypasses the independent legacy CYS dedupe; control retains its 25% repeat rule.
Only Treatment with a known journey requests the expanded More From Brand candidate pool
(sparse-Swing personalized backfill and 100-item personalized retrieval) on the legacy
helper path (`MFB_SEARCH_MIGRATION_260707` off; the search-service path manages its own
pool). Control, Unknown, and Ineligible keep the default 10-item pool without sparse-Swing
backfill, and the ranked and personalized retrieval caches are partitioned by that flag and
pool size.

Returning search uses an exclusive first-purchasable timestamp and first-purchasable-date sorting,
not the fixed New Arrivals category. Without Search's `firstPurchasableFilterApplied` acknowledgement,
hide the carousel rather than label unfiltered results as new. The carousel has no CTA or trailing tile.
Only the new-since carousel uses `DISCOVER_NEW_SINCE_LAST_ORDER_FOCUS` through its
legacy recommender badge override, with Evaluate tiles and its dedicated badge scope.
Its highest-priority badge shows the localized first-purchasable date, with a year
outside the current retailer-local year; a missing timestamp produces no date badge.
Session state/province, then country, determines the timezone, with Eastern fallback.
Other carousels, grids, and Shop All retain their own badge policies and cache entries.
The carousel title shows the last-order anchor date in the request timezone, localized
with a year when it differs from the current local year. Legacy and SDUI titles match.

## Settings and assignment

History lookup runs in both eligible buckets, including control. The setting's definition default is false;
environment values in `LayoutServiceSettingConfigurationModule` decide the actual bucket. The production
configuration excludes retailer iOS versions below 26.47. Pin the setting in tests instead of relying on either
the definition or the environment. The staging test segments are `enabled` and `disabled`.
The Buy Mode setting is PUBLIC and exposed to retailer web, iOS, Android, and web
session recording; rendered components carry on-view assignment.
Known treatment journeys bypass the legacy bestseller gate and its kill switch.
On control and fallback paths, Bestsellers and Collection share one lazy slot decision
per PDP request. Neither triggers the lookup off-template. The gate owns the Bestsellers
Search identity; a failed Search leaves Collection eligible.
Subtitle and Buy Mode on-view assignments compose without replacing one another.
An independent invisible spacer assigns Buy Mode on view at the start of the mini shop,
after Continue Your Search and before either brand header. Both eligible buckets with
a known journey receive this component even when the header or grid is absent.
Ineligible retailers, unknown journeys, and failed treatment resolution receive no assignment component.
The header retains only its existing view actions, including subtitle assignment.
Continue Your Search keeps only its own experiment assignment.
Assignment stays component-view based, not page based; the recorder deduplicates
repeated setting assignment tokens.
Allocation keeps its dropped-slot metrics without a per-request log. Returning search
failures retain their counters and original throwable/context in a throttled WARN.

## Where to work and how to test

Journey queries belong beside the layout purchase replica. Retrieval stays in
`SearchBrandProductsClient`; allocation remains a pure operation behind
`MiniShopLayoutPlanProvider`, which coordinates both Buy Mode and control mini-shop slots
(including brand header visibility and Shop All `hasGrid`) per action.
`ProductPageRecommenderSource` and `ProductPageViewLayoutProducerGraph` both register slots.

```shell
bazel test //layout/src/test/kotlin/com/faire/layout/product_page:layout_product_page_unit_test --config=remote_cache
bazel test //layout/src/integrationTest/kotlin/com/faire/layout/product_page:product_page_sdui_test --config=faire_remote_executor
```

1. In `ProductPageSDUITest`, use a 31-day-old retailer, a brand with six distinct products per visible slot,
   and `GET /api/v3/layout/product-page?productToken=<token>`. Pin Buy Mode `true`; no order gives bestsellers,
   while a shipped purchase plus acknowledged filtered Search results gives the new-since carousel.
2. Pin Buy Mode `false` for the same eligible retailer. Confirm the legacy recommendations and the known-journey
   on-view action. In treatment, hide the new-since slot with fewer than six products or absent acknowledgement;
   a known journey can still get the spacer, but the hidden carousel does not assign.
3. Use an underage account or return an Unknown journey. Check for no spacer or Buy Mode on-view action.
   Unknown retains control rendering; an assignment-only PSLY placeholder keeps only its own experiment action.
