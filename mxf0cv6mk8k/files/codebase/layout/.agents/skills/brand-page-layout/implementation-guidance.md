# Brand Page Infinite Scroll — backend implementation guidance

This file is steering for how `Faire/backend` satisfies Brand Page Infinite Scroll. Requirements live in
`reference/`; do not restate them here.

## Authoritative decisions

- Use `BrandPageFeedLayoutCompiler` plus `BrandPageFeedViewLayoutProducerGraph`. Search, grid, and every BOTTOM
  recommender are first-class producer nodes with typed search inputs; one producer per key guarantees one search per
  compile. Control remains unchanged.
- Reuse `BRAND_PAGE_GRID_INFINITE_SCROLL_260827`; add no platform-specific identifier. Treatment requires
  `BRAND_PAGE_GRID_SDUI_ENABLED_260706`, so the treatment grid MUST NOT assign it; only control's first tile does.
- Treated clients skip legacy BOTTOM. Backend also returns empty BOTTOM in treatment for mixed-version safety while
  retaining the endpoint and full control behavior.
- Feed positions and assignments are server-provided; clients add no offsets or last-tile heuristics. Impression
  positions are page- and container-local.
- Backend uses search's ceiling page count and 10k cap, viewport columns from `BrandPageGridPageTemplates`, wrapping
  `Component.style.backgroundColor`, and per-request action scope; it never treats action scope as a cross-POST cache.
- Compact nonempty carousel sources only when the template receives produced components. Keep all sources during
  template discovery, and evaluate candidates on every possible insertion page to preserve order across independent
  page requests. Skip candidate retrieval when the catalog total rules out all insertion points on that page.
- Gate only render-only work on insertion indices from 0 through the source's original slot. The referral tile uses
  this narrower gate; BYML's similar-brands producer keeps the full candidate gate because it determines availability.
- Availability remains request-local. A timeout or result change between pages can repeat or omit a carousel;
  no shared availability cache is maintained. Extra retrieval also applies to traffic enabled through setting overrides.
- For a 5,000-product catalog, pages 2 and 3 evaluate 16 recommender candidates combined instead of 8.
  Cheap eligibility exits can avoid remote calls. [EVA-2109](https://linear.app/faire/issue/EVA-2109) tracks a
  separate cache optimization; it does not remove the extra load. No generic cheaper presence probe is available.
- STANDARD rollout; live traffic starts at 0% and is stepped up in Settings Boss. Backend emits inline carousels,
  and treated clients auto-load and skip duplicate BOTTOM. Control remains available for the experiment's lifetime.

## Stack order (this repository)

1. Rollout gating, page-fetch mode, and experiment assignment (this PR).
2. Empty BOTTOM safeguard.
3. Feed compiler, producer graph, and search-once grid.
   Treatment filtered-components compile through
   `BrandPageFeedLayoutCompiler` /
   `BrandPageFeedViewLayoutProducerGraph` with one
   `SearchBrandProductResponse` producer key consumed by
   `BrandPageFeedGridRecommender`. The template frames the tiles with the
   results header and category-nav carousel recommenders, which reuse the control producers.
   Control still uses
   `BrandPageGridFilteredComponentsProducerGraph`.
4. Placement producer and page template. The feed template interleaves grid
   chunks around three carousel slots, with per-viewport collapse and the
   `BrandPageGridPageSizeResolver` page size. Slots 2–3 convert to a styled
   placeholder with a unique instance identifier until later stack PRs promote
   those recommenders.
5. First carousel promotion (`BrandPageBrandsYouMayLikeSduiRecommender`).
   The legacy SDUI class is itself a `ComponentProducerRecommender` with a typed
   `BrandPageCarouselGate` input, reused by control
   (`BrandPageViewLayoutProducerGraph`) and treatment
   (`BrandPageFeedViewLayoutProducerGraph`). Treatment gets `BrandPageCarouselGate.FeedPlan` from
   `BrandPageFeedPlacementProducer` and skips retrieval when no carousel can appear
   on the page. Control satisfies the input with `BrandPageCarouselGate.TemplateOnly` from
   `BrandPageTemplateCarouselGateProducer`. `convert()` builds the
   live similar-brands carousel or grid, and `BrandPageFeedLayoutCompiler.decorateRecommenderComponents` styles the slot
   via `BrandPageFeedCarouselSlotStyle.wrap`.
6. Promote three more carousel recommenders.
   Slots 2 and 3 are the converted
   `BrandPageBrandsWithSimilarAttributesSduiRecommender`,
   `BrandPagePosProductsYouMightKnowSduiRecommender`, and
   `BrandPageProductsYouMightKnowSduiRecommender` (POS and PYMK share slot 3).
7. Remaining carousels and Faire Source single-row treatment shape.
   Converted BOTTOM SDUI recommenders are first-class producer nodes on both
   graphs. Treatment emits Faire Source as a single-row `carouselComponent` on
   the same pages as the first rec carousel; control keeps the two-row product
   grid.
8. Impression and pagination hardening.
   Treatment records page- and container-local positions, as every paginated
   compile except the home feed does, and the compile request keeps
   `paginationData` so the warehouse can derive absolute positions. On-wire
   `TileLoggingData.tilePosition` is already page-local.
   Response `paginationData` is the search product tuple, using search's
   ceiling `pageCount`.

## Assumptions

- Collections and Reorder continue to skip SDUI (`POST /api/v2/search/products/from-brand`) and therefore never see
  brand-page `pageFetchMode`.
- Experiment assignment on the 20th product tile on mobile web and the 60th elsewhere (by absolute position, from page
  number and page size) uses `settingsToAssignOnView` / `AssignSettingAction` with identifier
  `BRAND_PAGE_GRID_INFINITE_SCROLL_260827`, independent of the SDUI-grid assignment on the first tile.
