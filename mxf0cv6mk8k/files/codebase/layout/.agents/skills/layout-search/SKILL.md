---
name: layout-search
description: >-
  Behavior spec for the SDUI search results page served by the layout service. Use when changing
  `GetLayoutV3SearchPageAction` (search-filtered-components, search-stream, search view-layout),
  `LayoutSDUISearchPageFetcher` results compose, `LayoutSDUISearchPageStreamingFetcher`,
  the search producer graphs under `com.faire.search.producers`, search page templates, refinement
  cards, or search-page impression recording. Filter sidebar and pill bar are the `search-filters` guide.
  Find similar and image search are the `find-similar` guide.
metadata:
  product_area: SEARCH
  spec_kind: feature-guide
  id: c2806f89-9374-4856-8506-5f648a58e8cd
  version: 6
paths:
  - "layout/src/*/kotlin/com/faire/search/**"
  - "layout/src/*/kotlin/com/faire/layout/search/**"
  - "layout/src/main/kotlin/com/faire/layout/actions/GetLayoutV3SearchPageAction.kt"
---

# Layout search results page

## Feature summary

The layout service composes the logged-in retailer search results page as server-driven UI for web,
iOS, and Android. The search service ranks and retrieves; layout turns one ranked page into tiles,
carousels, headers, and impressions. The filter sidebar and pill bar are the `search-filters` guide.

## Scope and boundaries

| Endpoint                                            | What the client renders                                                                                                                  |
| --------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------- |
| `POST /api/v3/layout/search-filtered-components`    | One page of results as SDUI (tiles, tokens, pagination, components above the filter bar).                                                |
| `POST /api/v3/layout/search-stream`                 | The same page as SSE: an early chunk of tiles, then the remainder. A refinements event may ride along; that payload is `search-filters`. |
| `GET /api/v3/layout/search/view-layout/{placement}` | iOS and Android FPS shell: an empty `FilterablePaginatedSection` filled with filtered-components. Only `FPS` returns sections.           |

- **Filter sidebar and pill bar** (`search-refinements`, the stream refinements event, mission
  filter merging) is the `search-filters` guide.
- **Search service** owns query processing, retrieval, ranking, filter-section construction, and the
  post-ranking cache. Layout never re-ranks or re-filters a page.
- **Brand-page search** (`/api/v3/layout/brand-page-*`) is the `brand-page-layout` guide.
- **Search-box list and search-input placeholder queries** are the `search-suggestions` guide.
- **Find similar and image search** (`POST /api/v3/layout/find-similar`, including image-anchored
  `imageBase64` requests from the search bar) are the `find-similar` guide.
- **Find Similar on product tiles** (hide and education for visual-overwhelm cleanup) is
  `find-similar-visual-overwhelm`.
- **Recently viewed and related queries** are sibling actions in `layout/actions/` and are out of
  scope.

## Terminology

- **Identifier:** a **query** (free text) or a **mission** (saved search token `sm_...` that expands
  to several queries). A request carries exactly one.
- **Page template:** the per-page row layout; it fixes page size and where carousels and refinement
  cards sit.

## Availability and eligibility

- Every endpoint accepts `UserRole.ALL`, but a session without a retailer token gets an empty
  response. Nothing is thrown.
- `search-filtered-components` and `search-stream` MUST carry a query or a mission token.
- View-layout is called by iOS and Android only; query and mission are optional there.

## Key behaviors and flows

1. Missions go to the mission graph; product queries always go to the SDUI v2 graph. Sessions without a
   retailer token get an empty response from the search endpoints (`search-filtered-components`,
   `search-stream`) before reaching either graph. Grid-end refinement cards (`GRID_END`) are
   produced inside the page graph; `eligibleForGridEndRefinement` is derived from the unfiltered
   cards (bucket only retailers who got refinements), then `SEARCH_GRID_END_REFINEMENT_CARDS_260820`
   decides what renders. Missions never produce cards.
2. Layout hydrates the ranked page into tiles, carousels, spellcheck and header components and
   stamps impressions.
3. No results from search renders the no-results header and increments the no-results metric.
4. A mission resolves from the retailer's live `search_missions` row, then from their unexpired
   `search_mission_email_candidates` row, so links from a sent email keep working for 30 days after
   the send. A retailer can open only their own missions. A mission that resolves from neither
   renders an "unavailable" no-results header and is never sent to the mission graph.
5. Stream runs the same compose path and splits the page into an early tiles event and a remainder.
   `faire.layout.search_page.product_enrichment.latency` times from the validated request being handed to the
   fetcher. `UNARY_ENRICHMENT_START`
   and `STREAMING_ENRICHMENT_START` should match. `UNARY_COMPLETE` is the unary response;
   `STREAM_FIRST_EVENT` / `STREAM_COMPLETE` are the first-12 tiles event and remainder. Mobile app
   requests are not recorded. Split on `is_page_one` before comparing: page 1 does more work than
   later pages, so unsplit stage averages compare different work.

## Where to work

| Change                                | Where                                                                                                        |
| ------------------------------------- | ------------------------------------------------------------------------------------------------------------ |
| Request validation, response shaping  | `GetLayoutV3SearchPageAction`                                                                                |
| What is fetched and in what order     | `com.faire.search.producers`                                                                                 |
| How results become components         | `LayoutSDUISearchPageFetcher.finishSearchFilteredComponents`                                                 |
| Row layout, page size, carousel slots | `PageTemplateSelector` and `layout/page_template`                                                            |
| Stream chunk boundaries               | `SearchPageStreamProductUtils`                                                                               |
| Filter sidebar and pill bar           | The `search-filters` guide                                                                                   |
| Refinement cards                      | `SearchRefinementCardsProducer`                                                                              |
| Mission search                        | `MissionSearchProducerGraph`; lookup in `SearchMissionResolver`. Mission filter merging is `search-filters`. |
| Mobile FPS section                    | `getViewLayoutByPosition`                                                                                    |

## Data and state

- Search returns ranked tiles and pagination; layout owns presentation and impression state.
- Mission product search and mission filter requests must use the same post-ranking cache key; the
  filter side of that contract is in `search-filters`.

## Settings, flags, and overrides

| Setting                                           | Effect                                                                                             |
| ------------------------------------------------- | -------------------------------------------------------------------------------------------------- |
| `SEARCH_GRID_END_REFINEMENT_CARDS_260820`         | Refinement cards carousel at the end of the grid.                                                  |
| `MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103`       | Mobile apps: tighter grid on the FPS section.                                                      |
| `SCROLL_AWAY_FILTER_BAR_MOBILE_261201`            | Mobile apps: FPS filter bar is `SCROLL_AWAY`, else unset. Assigned on read in the FPS view layout. |
| `MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602`       | Mobile tiles carry image carousel fields.                                                          |
| `ENABLE_IRRELEVANCE_CAROUSEL_RELV2_NEW_UX_260922` | Styling variant of the irrelevance carousel.                                                       |

Search experiments should run with separate NAM and non-NAM segments. Speed XP is a separate
fast track, but it must also run in separate geo segments unless first aligned with S&A.

## Conventions and constraints

- **Primary grid contents belong in search.** A feature that changes or depends on the ranked
  product grid must be implemented in the search service and enter layout as a producer input on
  the existing search result. Independent features (for example refinement cards) can call search
  in a separate RPC; layout joins that payload onto the page.
- **Keep unary and stream in lockstep.** A change that only touches one path ships a web and mobile
  mismatch.

## Common pitfalls

- **Recording assignment on the server when it belongs on view or on action.** Stamp an
  `AssignSettingAction` on the SDUI component (`onView` or the action that triggers the change).
  The client records when that fires. `getAndRecordAssignment` on the request assigns retailers who
  never saw the change.
- **New UX on the treatment arm only.** Put the action on the new component for treatment. The
  control arm must still serialize an invisible component that carries the same action, or control
  never assigns.
- **Empty response, no error** is a missing retailer token. Check the no-results metric and warning
  before assuming search failed.

## How to test

```bash
bazel test //layout/src/integrationTest/kotlin/com/faire/layout/actions:get_layout_v3_action_search_filtered_components_test
bazel test //layout/src/integrationTest/kotlin/com/faire/layout/actions:get_layout_v3_action_search_filtered_components_streaming_test
bazel test //layout/src/integrationTest/kotlin/com/faire/layout/actions:get_layout_v3_action_search_view_layout_test
```

Manually, as a logged-in retailer on staging:

1. `POST /api/v3/layout/search-filtered-components` with query `candles` and page 1. Expect product
   tiles, product tokens, and pagination.
2. `POST /api/v3/layout/search-stream` with the same body. Expect an early tiles event, then the
   remainder.
3. `GET /api/v3/layout/search/view-layout/FPS?query=candles` with mobile app headers. Expect one
   `filterablePaginatedSection`.
