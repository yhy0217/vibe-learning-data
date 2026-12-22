---
name: brand-page-layout
description: >-
  Behavior spec for how the logged-in Brand Page composes its product grid and recommendation carousels in the
  layout service. Use when changing the brand-page grid producer graph, the brand-page carousel compiler,
  brand-page recommenders, page templates, or the brand-page layout endpoints.
metadata:
  product_area: BRAND_PAGE
  spec_kind: feature-spec
  id: 3ab6797b-2cb1-4500-a22c-de25f00ffe7b
  version: 12
paths:
  - "layout/src/main/kotlin/com/faire/layout/brand_page/**"
  - "layout/src/main/kotlin/com/faire/layout/actions/GetLayoutV3BrandPageGridAction.kt"
  - "layout/src/main/kotlin/com/faire/layout/actions/GetLayoutV3BrandPageLayoutAction.kt"
---

# Brand Page layout

This spec describes **what the layout service does today**. Infinite-scroll page-fetch mode, mixed product/carousel
feed compilation, and experiment assignment are gated by a STANDARD rollout that Settings Boss steps up from 0%.

---

## Purpose and scope

The layout service composes the logged-in Brand Page's two content blocks: the product grid and the recommendation
carousels. It serves server-driven UI to web, iOS, and Android, so clients render what they are sent rather than
deciding layout themselves.

**In scope:** the brand-page grid producer graph, the brand-page carousel compiler, brand-page recommenders, the grid
page templates, and the five brand-page layout endpoints.

**Out of scope, owned elsewhere:** product ranking and retrieval (search service); the generic layout-compiler framework
itself, which the brand page consumes but does not own; the logged-out brand page; Collections and Reorder grids, which
skip SDUI entirely and still use the legacy `POST /api/v2/search/products/from-brand`. The category tree sidebar is
`GetLayoutV3BrandPageCategoryNavigationAction`, not this spec; so are the header banner and brand-page search
suggestions.

---

## Mental model and vocabulary

**The brand page is two independent serving stacks, not one.** They do not share a compile, a request, or a search. This
is the single most important thing to know before changing anything here, because the obvious assumption — that one
compiler builds the page — is false.

- **Grid stack.** `BrandPageGridLayoutFetcher`. Control filtered-components run
  `BrandPageGridFilteredComponentsProducerGraph`, a producers-framework DAG. Treatment
  (infinite scroll) compiles tiles through `BrandPageFeedLayoutCompiler` /
  `BrandPageFeedViewLayoutProducerGraph`, with the category-nav carousel as the
  template's first group. This is where the catalog search runs.
- **Carousel stack.** `BrandPageLayoutCompiler`, a `LayoutCompiler`, reached through `BrandPageLayoutFetcher`. Runs
  `ViewLayoutProducerGraph`. It never touches the catalog search.

Filters are a third path that belongs to neither. `GetLayoutV3BrandPageGridAction` owns three methods — the grid shell,
the filtered components, and the refinements — and the refinements method skips the producer graph entirely, calling the
search service directly.

Vocabulary, used consistently below:

- **Producer** — a `@Singleton` class with one `@Produces` method. Its parameters are inputs, its return type is its
  output. The framework builds a DAG by matching types, and runs each node once per graph invocation.
- **Recommender** — a content source for the compiler stack. On the carousel stack this is
  `ComponentProducerRecommender`: a recommender that is itself a `Producer`, declaring a `@Produces` node in the
  compiler's `ViewLayoutProducerGraph` instead of running through the legacy `update()` pipeline.
- **`LayoutCompilerContext`** — the per-request context object threaded through a compile. **Action-scoped**, bound via
  `ActionScopedProviderModule` and injected as `ActionScoped<LayoutCompilerContext>`.
- **Page template** — the compiler's layout description, built by `getPageTemplate(context)`. Its sections builder
  receives a `SourceComponentMap` of components grouped by recommender source.

---

## Key behaviors and flows

### Grid: `POST /api/v3/layout/brand-page-filtered-components`

`GetLayoutV3BrandPageGridAction` requires a brand token and a page number, then `BrandPageGridLayoutFetcher` checks the
SDUI setting and translates pagination into graph inputs. Inside the graph:

1. `BrandPageGridPageTemplatesProducer` builds the templates from `SessionData` and `RequestInformation`: the nav-UX
   setting, and the 4-column tablet layout, which every non-app request gets.
2. `BrandPageGridPageSizeProducer` coerces the requested size down to the template's 60.
3. `BrandProductSearchProducer` runs the catalog search — **once**.
4. `BrandPageProductTilesProducer`, `ProductTileComponentsProducer`, `BrandPageResultsHeaderProducer`, and
   `LayoutAssemblyProducer` each take that one `SearchBrandProductResponse` as a typed input.
5. `BrandPageGridFilteredComponentsComposer` emits tiles, or a no-results header when the total is zero, and echoes
   search's pagination onto the response.

The nav carousel is appended after the tiles in the component list when gated on, not placed by a template section,
but its full-width layout config is prepended, so it renders above the tiles.
`GatesProducer` gates it on IFF the nav-UX treatment is on, `clientSize` is `MOBILE`, the request is not from the iOS or
Android app (mobile web only), the surface is `LANDING`, the page is 1, the query is blank, and the only category filter
key, if any, is `category:All Products`. Featured tabs, taxonomy categories, and Preorder seasons MUST NOT receive it;
sorting keys do not affect the gate.
Its image tiles MUST be category shortcuts only: top-level Preorder and Available-to-ship nodes. Featured nodes —
Bestsellers, New, Customizable, Sale, Collections, Previously Ordered — never become tiles; clients render them as text
tabs from `GetLayoutV3BrandPageCategoryNavigationAction`.
Control runs `GatesProducer` and `NavCarouselProducer` in the grid graph and
`LayoutAssemblyProducer` passes the carousel into compose, swallowing lookup
failure. Treatment declares the same `GatesProducer`, `NavCarouselProducer`, and
`BrandPageResultsHeaderProducer` as nodes of the feed producer graph, fed by small `BrandPageFeed*Producer`
adapters that read request fields off the compiler context. The navigation lookup does not depend on catalog
search, so it overlaps it, and first-page category-nav rules stay identical. `BrandPageFeedNavCarouselRecommender`
and `BrandPageFeedResultsHeaderRecommender` render their node's `Result`, dropping only that component on
failure. The feed template places the nav carousel and then the header ahead of every tile group, both full width,
so the nav carousel renders at the top of page 1 as it does on control.

First-page grid requests also schedule a best-effort brand-product typeahead trie warm-up in Search.
Control schedules it in the filtered-components fetcher; treatment schedules it only in the feed catalog producer,
using the compiler context's effective page before the translated request page and defaulting an absent page to 1.
Later pages, read-only requests, and performance dark reads do not schedule it. The lifecycle-managed background
executor does not propagate request scope, is bounded (4 threads, 128 queued warm-ups, rejected work is logged and
dropped), and the dedicated RPC has a 100 ms timeout. Search retains its existing
region, per-brand cache setting, and debounce gates; no new toggle is introduced. This side effect does not delay
or fail the grid, and the legacy REST search path is unchanged.

### Carousels: `GET` and `POST /api/v3/layout/brand-page`

`GetLayoutV3BrandPageLayoutAction` serves both verbs off the same path, and they are **not** interchangeable. `GET`
(`apiBrandPageSDUI`) is the SDUI contract: it returns a `ViewLayout` and defaults `carouselsToReturn` to
`BOTTOM_CAROUSELS` when the query param is omitted. `POST` (`apiBrandPageLayout`) is the legacy contract kept for
existing clients: it returns a `BrandPageLayoutResponse` of `LayoutElement`s and defaults the same field to
`ALL_CAROUSELS`. Changing that default, or collapsing the two, changes which recommenders run for current `POST`
callers.

`carouselsToReturn` selects the recommender set — `BOTTOM_CAROUSELS`, `NOT_BOTTOM_CAROUSELS`, or both.
`BrandPageLayoutCompiler.getPageTemplate` stacks every selected carousel in source order in a single `stackSection`; it
ignores `SourceComponentMap`. Bottom carousels render below the grid, above reviews. `NOT_BOTTOM` is the samples
carousel on landing only. Requesting `ALL_CAROUSELS` is deprecated.

### Filters: `POST /api/v3/layout/brand-page-refinements`

`apiGetBrandPageSDUIRefinements`, the third method on `GetLayoutV3BrandPageGridAction`, serves the filter sidebar and
the pill bar. It takes `brandToken`, `query`, `filterKeys`, and `clientSize` — no page number — and returns
`GetBrandPageSDUIRefinementsResponse`: a `menu` of sidebar `RefinementSection`s, a `bar` of horizontal
`refinementPills`, `totalResultsCount`, `formattedTotalResultsCount`, and `selectedKeyCount`. Per-option facet counts
ride on `RefinementOption.resultsCount`; sort is a SORTING popover pill on desktop and a menu section on mobile nav UX.

`BrandPageGridLayoutFetcher.getRefinements` calls `BrandPageRefinementsClient` and the search RPC
`GetBrandPageRefinements` with `RetrievalTarget.FILTERS`, and `SduiRefinementResponseBuilder` splits the result into
menu and bar. `TOP_CATEGORY_PILLS` are excluded from the menu so they stay bar-only.

It is a separate client request from the grid, on its own schedule: it shares the `BRAND_PAGE_GRID_SDUI_ENABLED_260706`
killswitch with the other two methods but not the producer graph, and its `totalResultsCount` is the count for the
current query and filters rather than anything about a grid page. The grid's own `showFilters` flag controls whether
the sidebar and pill bar render and carries no menu or bar payload.

### Feed placement (infinite-scroll treatment)

`BrandPageFeedPlacement` plans nonempty BOTTOM slots after catalog positions 60/90/120/150 in priority order.
Empty slots reserve no insertion point, including an absent Faire Source carousel. It evaluates the
two-full-rows collapse independently per viewport (mobile 2, tablet 4 on web and 5 on apps, desktop 5, xLarge 6
columns). Each insertion point rounds up to that viewport's next full row
before the collapse check, so no row before a carousel is partly filled: at 4 columns the 90 and 150 slots land
after 92 and 152, and the other column counts already divide every insertion point. Isolated
insertions at a page boundary (`insertionPoint == pageStart`) lead that page; collapsed slots stack after the
remaining products on the last page. Zero-result catalogs assign every carousel to page 1 only.

`BrandPageFeedLayoutCompiler.getPageTemplate` compacts populated carousel sources from `SourceComponentMap` before it
plans responsive grid chunks. Template discovery keeps all sources registered. Each independent insertion-page request
evaluates all candidates so earlier carousel availability determines the same compacted order on later pages.
Pages that cannot contain any insertion skip carousel retrieval through `BrandPageCarouselGate.FeedPlan` (produced by
`BrandPageFeedPlacementProducer` on the feed graph); on the control carousel graph,
`BrandPageTemplateCarouselGateProducer` supplies `BrandPageCarouselGate.TemplateOnly`, which gates on page-template
membership only. Tabs on `BrandPageFeedPlacementProducer`'s carousel
opt-out list plan zero carousel slots, so the feed holds only product tiles and every page skips carousel retrieval.
Today the list holds only the Preorder tab (`category:Preorder`, alone or as a `category:Preorder|…` scoped key),
matched like search's tab resolver: first `category:` key, ignoring case. Render-only work uses the narrower range from
insertion index 0 through the source's original index: sources can move earlier, but never later.
The BYML referral tile uses this range, so a 219-product catalog calls its candidate service on page 2, not page 3.
BYML's similar-brands retrieval still runs on both pages because its availability determines later source placement.
Page size is resolved once in the fetcher with `BrandPageGridPageSizeResolver.resolveInfiniteScroll` and carried on
the compile context, so template math matches search and the placement producer. An explicit client size is kept,
capped at 60. When the size is omitted, the iOS and Android apps get 10 and every other client gets 60. iOS always
sends its own size, so in practice only Android omits it.
The first carousel source is
`BrandPageBrandsYouMayLikeSduiRecommender`: `convert()` builds the live similar-brands carousel,
and `BrandPageFeedLayoutCompiler.decorateRecommenderComponents` styles every carousel slot via
`BrandPageFeedCarouselSlotStyle.wrap`. The mobile app and the mobile web viewport drop the fill and bracket each
recommender's non-empty output with a `DividerComponent` hairline above and below (`XXS` on each hairline's outer side
toward the grid and none on the side facing the content, which has no vertical padding either; when two slots stack,
`collapseStackedDividers` keeps the first hairline, so only its `XXS` remains between them; a carousel keeps its own
horizontal spacing under grid immersion and drops it otherwise, since the grid section then supplies the gutter).
Slot decoration is skipped not only when a recommender emits nothing, but also when it emits only assignment
placeholders (invisible assignment spacers or `NO_OP_LAYOUT_ELEMENT`).
On wider web viewports it outlines the carousel
(`CarouselStyle.border` `BORDER_MUTED`, `RADIUS_M`, no fill, no outer spacing, so the outline lines up with the grid
and the web carousel's own padding sits inside it); non-carousel slots keep the
`CORE_BACKGROUND_SECONDARY` band with `L` padding. The layout request carries no client viewport, so web gates by
viewport instead of platform: dividers and the flush copy of a non-carousel slot set `Component.viewports` to `MOBILE`,
the band copy to tablet and wider, and the carousel border sets its own `viewports` to tablet and wider so one
carousel component serves every viewport. The page template drops gated components from other viewports, so the
compiler sizes each carousel group for two extra components per recommender on every app viewport and on mobile web
only. Every feed carousel with server-sized tiles also shows one more whole tile per slide on tablet and
wider (gen-1 `responsiveTilesPerSlide` and Slate `itemsPerView` both get +1, peek unchanged, e.g. 6 desktop / 7 XL
for products), while mobile keeps the control count (2.25 products, 2 brands); carousels containing
`ImmersiveBrandTile`s are the exception and use `1.3 / 3.3 / 4 / 4` (`1 / 3 / 4 / 4` Slate) on the feed
(vs. `1.3 / 3.3 / 5 / 5` at the bottom of the grid) while still getting feed dividers and outline framing, and the
BYML referral tile's last-visible-slot placement uses the same per-viewport count. Recommenders read inline-carousel
mode and per-viewport visible tile counts through `context.brandPageCarouselPresentation`.
Carousels stack back to back when slots collapse onto the last page or a slot has several non-empty
recommenders, so `collapseStackedDividers` drops each divider that directly follows another in a
viewport's flow order and stacked carousels share one hairline. On every platform the feed Faire Source slot holds only
`BrandPageFaireSourceMiniShopProductGridSduiRecommender`, which renders one carousel carrying the mini-shop header
copy, "how it works" link, and shop-all CTA inline (`BrandPageFaireSourceMiniShopHeaderSduiRecommender` runs only on
the carousel stack). The app gets the arrow-icon header CTA.
Slots 2–3 still emit that wrapper only, with a per-slot `componentInstanceIdentifier` so identical placeholders do not
collapse in `FlowSectionRenderer`.

### Grid shell: `GET /api/v3/layout/brand-page-grid`

Returns an empty `FilterablePaginatedSection`. No search, no compile. Mobile apps in the
nav-UX treatment get `filterBarMode = SCROLL_AWAY`; other clients get `STATIC`. The section's screen-edge padding and
inter-page spacing come from `ProductListingGridStyleResolver` and `MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103`: an `R`
gutter outside immersion, edge to edge under it. The results header and no-results header add their own `R` only under
immersion.

### Brand preview

When the session's `brandOrEditAsBrandToken` is the requested brand (the brand's own user, or an admin with
`?edit_as_brand=`), all three methods skip the killswitch and the brand-`active` check, as the legacy
`POST /api/v2/search/products/from-brand` does. Search receives the brand session, so ranking, visibility, counts,
and pagination match from-brand.

Brand sessions (any `brandOrEditAsBrandToken` without a retailer token) always get the nav-UX treatment, so the
preview matches what retailers see. `BrandPageCategoryNavigationUxEligibility` owns that rule for layout, search, and
brand view. Logged-out sessions stay on control.

---

## Where to work

- Grid composition, pagination, results header, nav carousel →
  `layout/src/main/kotlin/com/faire/layout/brand_page/producers/`; treatment compiles
  the same results header and nav carousel as feed recommenders in `BrandPageFeedRecommenderSource`
- Carousel membership and order → `BrandPageRecommenderSource`
- Individual carousels → the `BrandPage*SduiProducerRecommender` classes
- Row geometry and page size → `BrandPageGridPageTemplates`
- Filter sidebar and pill bar → `BrandPageGridLayoutFetcher.getRefinements` and `SduiRefinementResponseBuilder`; the
  filter sections themselves are built search-side
- Endpoints → `GetLayoutV3BrandPageGridAction` (grid shell, filtered components, refinements) and
  `GetLayoutV3BrandPageLayoutAction` (carousels, both the SDUI `GET` and the legacy `POST`)

Do not route brand-page traffic through the generic `GetSDUIFilteredComponents`; that path is for browse and category.

---

## Data and state

The catalog search returns product **tokens plus pagination**, not hydrated products; in control
`BrandPageProductTilesProducer` hydrates them. In treatment, `BrandPageFeedGridRecommender` hands the tokens to the
layout compiler as product-tile recovery keys and builds the tiles in `convert`. Both arms build tile components
through `BrandPageGridTileComponentsBuilder`. To keep tiles identical to control, the treatment grid MUST fetch with
the filter-dependent `BRAND_PAGE_GRID` rendering config (`badgeRenderingConfig`). Those configs share control's EVALUATE
tile and badge configs, and their `BRAND_PREFERENCE` image orientation makes enrichment orient each grid tile by its
brand's vertical image preference. It MUST NOT use the compiler's DISCOVER default. Orientation is keyed by product
token, so a same-brand copy of a grid product elsewhere in the compile shares the grid's orientation, as it should.
`totalResults` is capped at Elasticsearch's 10,000-result window by `SearchPaginationCalculator`, so it is a capped
count and not a true catalog size.

`BrandPageSearchPostRankingCacheV3` caches one ranked _big page_ of tokens plus `totalResults` and `pageCount` in Redis
for 10 minutes, keyed by session token, locale, query, filters, sort, brand, and big-page number and size. It **never
reads on page 1** — page 1 always runs Elasticsearch, and only writes the entry for later pages. It does not dedupe two
searches within one layout request, because each layout-to-search RPC is a separate search-service action.

Refinements (`POST /api/v3/layout/brand-page-refinements`) is a separate request that always hits Elasticsearch and
never reads that cache.

Tile back-in-stock (notify-me) state reads layout's replica of `back_in_stock_subscriptions`, which is fed by
`EventSubscriptionEvent`. A tile MUST carry a non-null `isSubscribedToBackInStockNotification` IFF the viewer is
logged in, the product is `SALES_PAUSED`, and it has a single quick-add option; clients render notify-me only then.
When no option is purchasable now, a product's only published sold-out option MUST be its quick-add option, so the
tile's `quickAdd.quickAddOption.optionToken` names the option to subscribe, matching search's tiles.

While any `ship_date:` filter key is applied, `ENABLE_BRAND_PAGE_SHIP_DATE_FILTER_261028` is on, and the session is a
logged-in retailer, a tile whose product is not preorderable but has ship-now stock MUST carry
its in-stock lead time in `expectedShippingDate`, worded like the cart's in-stock shipment ("Ships in 2-3
days", "Ships within 3 days", "Ships Today"); otherwise those tiles carry none. Preorderable products, including
ones that mix preorder and ship-now variants, keep their preorder text. Both arms resolve the text through
`BrandPageInStockLeadTimeTextResolver`. The lead time is per product, as in the cart: when the brand has custom
per-product lead times on, a product's override replaces the brand's bounds it sets; otherwise the brand's apply. A
product missing either effective bound gets "Ships ASAP".

---

## Settings, flags, and overrides

| Setting                                     | Effect                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                              |
| ------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `BRAND_PAGE_GRID_SDUI_ENABLED_260706`       | Killswitch. All three `GetLayoutV3BrandPageGridAction` methods — grid shell, filtered components, and refinements — 404 when off, except for the brand's own preview (see Brand preview).                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |
| `BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514`  | Selects the nav-UX template variant. Changes `isNavUxTreatment`, **not** row geometry. On refinements it moves sort between the bar and the menu, and empties the bar on mobile when off. On the grid shell, mobile apps get `SCROLL_AWAY` filter bar mode; other clients stay `STATIC`.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
| `BRAND_PAGE_GRID_INFINITE_SCROLL_260827`    | Relaunched again with re-randomized buckets (hash override `relaunch_261202`). The `client viewport logged` and `client viewport logged relaunch` audiences are concluded on control; the `relaunch 261202` audience is at 100% traffic with the standard rollout pattern (1% → 10% → 100%). The relaunch is on all platforms: web, iOS ≥ 26.48 (the first iOS app with the native brand page scroll indicator), and Android ≥ 26.48 (the first Android app with the brand page scroll bar fixes); everyone else gets off. When on (with SDUI grid on), resolver advertises Automatic page-fetch for every client/surface; when off, the per-client map applies. Experiment assignment is on the 20th product tile on mobile web and the 60th everywhere else: the last tile before control's first Show More on that client (mobile web pages are 20 tiles, every other client's control page is 60), whatever page size the client requests. Catalogs shorter than that never assign. It is separate from SDUI-grid assignment on the first tile. |
| `ENABLE_BRAND_PAGE_SHIP_DATE_FILTER_261028` | Retailer toggle for the Ship date filter section. Also gates the in-stock lead time text on ship-now tiles while a `ship_date:` key is applied; logged-out sessions never get it.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   |

`BrandPagePageFetchModeResolver` picks `pageFetchMode` per client and surface unless infinite scroll is on.
On-demand — the Show More control — is returned for iOS landing, iOS category navigation, and Android landing.
Automatic is returned for iOS search and for
Android search and category navigation. Web, and any unknown or absent surface, is left unset. Treatment requires the
SDUI grid killswitch; the grid endpoints 404 when it is off, so infinite-scroll treatment cannot apply.

---

## Common pitfalls

- **Assuming control filtered-components use `LayoutCompiler`.** They do not.
  Treatment filtered-components compile through `BrandPageFeedLayoutCompiler`.
  The page template places the category-nav carousel and results header first,
  then product tiles interleaved with the carousel slots.
  `composeFeed` only rebuilds layout on zero results. `HomeFeedLayoutFetcher` is
  the other production caller of `LayoutCompiler.getSDUIFilteredComponents`.
- **Running the catalog search more than once per grid request.** Every consumer takes `SearchBrandProductResponse` as a
  producer input rather than searching again. A duplicate search on page 1 is a second full Elasticsearch ranking query
  on the UPLT path, because the big-page cache does not read on page 1.
- **Computing grid pagination instead of using search's own `pageCount`.** `FilteredComponentsResponseConverter`
  computes `pageCount` by truncating integer division and is not on this path; adopting it would under-report the last
  page.
- **Copying the home feed's pagination.** Home passes a constant `HOME_FEED_RETRIEVAL_SIZE` as `totalResults`, and its
  template never reads it. It is not a model for a real catalog count.
- **Taking per-viewport column counts from a design document.** `BrandPageGridPageTemplates` is the source of truth;
  design documents have disagreed with it.
- **Giving web tablet as many columns as desktop.** When the
  side cart or Categories rail takes a column on desktop and up, web renders the layout this backend built for a
  smaller viewport with fewer tiles per row instead of rearranging tiles itself, and reports that viewport on
  impressions. Tablet's 4 columns are the desktop layout with a column taken; matching desktop's 5 leaves web nothing
  to swap to. `BrandPageGridPageTemplates.isFourColumnTablet` drives both the grid rows and the feed's tablet plan and
  tile width, so change them together. It is never set for app sessions, which do not swap layouts.
- **Reading a value another recommender wrote to `LayoutCompilerContext` during `update()`.** Those calls run in
  parallel under `@Batched(1)`, so the read is a race. Order the reader after the writer with a producer dependency
  instead.
- **Assuming `getPageTemplate(context)` sees produced components.** It is not a producer and cannot declare producer
  inputs, and the ordering calls to it pass `SourceComponentMap.empty()`. Only the `ViewLayoutProducer` call has a
  populated map.
- **Offsetting impression positions by page on the server.** Like control, treatment stores the request with the
  resolved page number and page size (even when the client omits the size, as Android does) and logs page-local
  positions; the warehouse derives the absolute position from that request. The recorder must not add page offsets
  too; only the home feed gets a page offset, and every other paginated compile records page- and container-local
  positions. `startIndex` only gates page-level setting
  assignment and `isRequiredForInteractivity`; on-wire `tilePosition` already restarts on every page.
- **Reaching for an `@ActionScoped` holder to share work between recommenders.** `ComponentProducerRecommender` lets a
  recommender be a graph node and declare typed inputs, which the framework then runs once.

---

## How to test

Grid, one page:

```bash
bazel test //layout/src/componentTest/kotlin/com/faire/layout/brand_page:layout_brand_page_component_test
bazel test //layout/src/componentTest/kotlin/com/faire/layout/brand_page/producers:brand_page_producers_component_test
bazel test //layout/src/integrationTest/kotlin/com/faire/layout/actions:get_layout_v3_action_brand_page_grid_test
```

Manually, as a logged-in retailer with `BRAND_PAGE_GRID_SDUI_ENABLED_260706` on: open a brand with more than 60
purchasable products, confirm 60 tiles and a Show More control, then confirm the bottom carousels render below the grid
and reviews below those. Repeat with a search term that returns zero products and confirm the no-results header renders
with no empty grid container. Turn the SDUI setting off and confirm all three `GetLayoutV3BrandPageGridAction` endpoints
404 and the legacy grid serves instead.

---

## Automated coverage

### Unit and component

- Grid composition and fetch: `BrandPageGridLayoutFetcherTest` in
  `layout/src/componentTest/kotlin/com/faire/layout/brand_page/`. It runs under `@MiskTest(startService = false)` and
  binds `BrandPageGridFilteredComponentsProducerGraphImplementation` against a direct graph executor with mockk
  dependencies, so it is the closest thing to end-to-end coverage of the real producer graph.
- Templates and row geometry: `BrandPageGridPageTemplatesProducerTest` — `assertFullWidthColumns` pins the 1/2, 1/5,
  1/5, 1/6 widths, with 1/4 on web tablet
- Composers and resolvers: `BrandPageGridFilteredComponentsComposerTest`, `BrandPageShowFiltersResolverTest`,
  `BrandPagePageFetchModeResolverTest`, and the producer units under
  `layout/src/test/kotlin/com/faire/layout/brand_page/producers/`

### Integration

Layout integration tests share **no base class**. Each one composes the same fixture instead: `@MiskTest(startService =
true)` with `TestLayoutAppModule` as the `@MiskTestModule`, tagged `@TagProductArea(ProductArea.BRAND_PAGE)`.
`TestLayoutAppModule` overrides `LayoutAppCommonModule` with fakes and installs `TestCockroachDbModule`,
`FakeSearchServiceClientModule`, and `TestScenarioModule`. Everything else arrives by injection: `TestSetupHelper`
creates brands, products, and retailers; `RetailerUserTester.Factory` wraps the actions in-process with a seeded session
rather than going over HTTP; `SettingsMutator` writes per-test settings; `TestSearchServiceClient` stubs search. Do not
go looking for a `LayoutCompilerIntegrationTestBase` — none exists.

- Grid endpoints: `GetLayoutV3ActionBrandPageGridTest` in `layout/src/integrationTest/kotlin/com/faire/layout/actions/`.
  This is the **only** integration test that touches `GetLayoutV3BrandPageGridAction`. Its eight tests cover all three
  methods — the grid shell, filtered-components happy path and missing-token validation, and refinements including the
  empty case, the menu/bar-with-counts case, and the 404 when `BRAND_PAGE_GRID_SDUI_ENABLED_260706` is off. It drives
  them through `RetailerUserTester.getBrandPageGridSDUI`, `getBrandPageFilteredComponents`, and
  `getBrandPageRefinements`.
- Carousel endpoints: `GetLayoutV3ActionBrandPageTest` covers `GetLayoutV3BrandPageLayoutAction`, **not** the grid — it
  is the one brand-page action test that uses `TestScenarioRunner` with a nested `BrandPageTestScenario`.
  `GetLayoutV3ActionBrandPageRecommendationTest` and `GetLayoutV3ActionBrandPageValidationTest` sit alongside it.
- Recommender wiring: `layout/src/integrationTest/kotlin/com/faire/layout/brand_page/`. These exercise
  `BrandPageLayoutCompiler` transitively through `BrandPageLayoutFetcher` and add `@RunJobs(optInJobCategories =
[LAYOUT])` plus `TestTaskRunner.runTask<GlobalLayoutCalculatorTask>()` so recommenders have layout-element data. The
  grid tests need neither.

Known gaps: no integration test names `BrandPageGridFilteredComponentsProducerGraph` directly. Treatment mixed-feed
impression continuity, last-page halt, and search pagination are covered by `BrandPageFeedLayoutCompilerImpressionTest`.

Integration tests are built by the `layout_integration_test_faire` macro, which auto-expands one `kt_jvm_test` per
`*Test.kt` plus a `test_suite` named after the package target. A single file's target is the snake_case form of its
filename. They run `size = "large"` with a `cockroachdb` sidecar and `MISK_TEST_REUSE_INJECTOR=true`.

```bash
bazel test //layout/src/integrationTest/kotlin/com/faire/layout/actions:get_layout_v3_action_brand_page_grid_test
bazel test //layout/src/integrationTest/kotlin/com/faire/layout/actions:layout_actions_integration_test
bazel test //layout/src/integrationTest/kotlin/com/faire/layout/brand_page:layout_brand_page_integration_test
```

There is no backend E2E for the brand page; client E2E lives in `frontend` under
`packages/retailer/retailer-e2e/src/e2e/brand/`.

## Product Requirements

Product requirements are located at [reference/product-requirements](reference/product-requirements.ears) and uses
Easy Approach to Requirements Syntax (EARS) notation. User-flow scenarios are in
[reference/product-requirements.feature](reference/product-requirements.feature).
Backend-specific steering is in [implementation-guidance.md](implementation-guidance.md).

---

## Observability and analytics

Product impressions record against `BRAND_PAGE_PRODUCTS` and `BRAND_PRODUCT_SEARCH_RESULTS_PRODUCTS`. Brand tiles in
carousels record on the compiler path. Treatment positions are local to each page and container: the grid's tiles
count from 1 on every page and each carousel counts its own tiles from 1, with product and brand tiles counted
separately (`LayoutImpressionsRecorder` numbers every paginated compile except the home feed this way); clients do not
recompute offsets. Response `paginationData` is search's `pageNumber`/`pageSize`/`totalResults`/`pageCount` (ceiling
page count). `brand_page-show_more_products-click` fires on the Show More control.

Every grid page (`/api/v3/layout/brand-page-filtered-components`, page 1 and later) also records container order via
`ImpressionsRecorder.recordContainerOrdering`, right after `recordProductTiles`, with the same impression request, the
request's page number, and surface `BRAND_PRODUCT_SEARCH_RESULTS` for the `SEARCH` request surface or `BRAND_PAGE`
otherwise. The rows come from the grid page's own `LayoutComponents`, so the nav carousel is its own row and splits the
grid. See the `component-position-logging` feature spec in `core/core-impressions`.

---

## Related docs and entry points

- Producers framework: `.cursor/rules/generated/frameworks/producers.mdc` and the `producers` skill; source in
  `core/core-producers`
- Start reading at `BrandPageGridLayoutFetcher`, then `BrandPageGridFilteredComponentsProducerGraph`, then
  `BrandPageLayoutCompiler` for the other stack
- `LayoutCompilerContext` and `ComponentProducerRecommender` for the compiler framework contract
