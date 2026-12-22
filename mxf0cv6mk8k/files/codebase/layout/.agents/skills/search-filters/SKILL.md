---
name: search-filters
description: >-
  Behavior spec for the search-page filter sidebar and pill bar in the layout service. Use when
  changing `POST /api/v3/layout/search-refinements`, the refinements event on `search-stream`,
  `LayoutSDUISearchPageFetcher.getSearchFilters`, mission filter merging,
  `SduiRefinementResponseBuilder`, or `RefinementSectionDeduplicator`.
metadata:
  product_area: SEARCH
  spec_kind: feature-guide
  id: e38310aa-d6a1-474e-9fb3-eafdcd18896a
  version: 7
paths:
  - "layout/src/main/kotlin/com/faire/layout/actions/GetLayoutV3SearchPageAction.kt"
  - "layout/src/main/kotlin/com/faire/layout/actions/SduiRefinementResponseBuilder.kt"
  - "layout/src/*/kotlin/com/faire/search/LayoutSDUISearchPageFetcher.kt"
  - "layout/src/*/kotlin/com/faire/search/LayoutSDUISearchPageStreamingFetcher.kt"
  - "core/core-search/core-search-filters-api/**"
---

# Search filter sidebar and pill bar

## Feature summary

Layout serves the filter sidebar and pill bar for the retailer search page. The search service
builds the sections, pills, and counts; layout splits that payload into a sidebar menu and a
horizontal pill bar.

## Scope and boundaries

| Endpoint                                                 | What the client renders                                                                                    |
| -------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------- |
| `POST /api/v3/layout/search-refinements`                 | Filter sidebar and pill bar for a query or mission.                                                        |
| Refinements event on `POST /api/v3/layout/search-stream` | The same sidebar and pill bar, fetched in parallel with the results grid unless `skipRefinements` is true. |
| `POST /api/v3/layout/search-filters`                     | DEPRECATED. Legacy filter sections only; never returns refinement pills.                                   |

- **Results grid, stream, and view-layout** are the `layout-search` guide.
- **Section contents, facet counts, and inferred filter keys** are owned by the search service.
  Layout does not invent options or re-count facets.
- **Brand-page refinements** (`POST /api/v3/layout/brand-page-refinements`) reuse the same builder
  with different menu exclusions. That caller is `brand-page-layout`.
- **Refinement cards** are carousels in the product grid, not this sidebar or pill bar. They live
  in `layout-search`.

## Terminology

- **Identifier:** a **query** or a **mission** token. The request carries exactly one.
- **`search-refinements`:** sidebar menu of sections, horizontal pill bar, product counts, and
  selected-key count.

## Availability and eligibility

- `search-refinements` accepts `UserRole.ALL` and **serves logged-out sessions**. That is the
  opposite of the results grid, which returns empty without a retailer.
- A request MUST carry a query or a mission token.

## Key behaviors and flows

1. Product queries fetch filter sections from search with inferred keys added to the request keys.
2. Missions fetch filters per expanded query and show the union of sections and pills by id; a
   shared one keeps the first query's copy, and totals come from the first query with refinements.
   A query whose selected filters don't apply comes back empty and is skipped. The mission resolves
   the same way as the results grid (live row, then sent email candidate; see `layout-search`); an
   unresolved mission gets an empty sidebar and pill bar.
3. Layout splits search's payload into sidebar and pill bar by viewport.
4. Stream runs the same path in parallel with the results grid. Failures surface as SSE errors; they
   do not empty the grid.

## Where to work

| Change                                | Where                                                                                           |
| ------------------------------------- | ----------------------------------------------------------------------------------------------- |
| Sidebar and pill bar contract         | `apiGetSearchPageSDUIRefinements` and the stream refinements event                              |
| Fetch, mission merging, inferred keys | `LayoutSDUISearchPageFetcher.getSearchFilters` / `getMissionFilters`, `MissionRefinementMerger` |
| Menu vs bar split, sort viewports     | `SduiRefinementResponseBuilder`. Search uses defaults; do not copy brand-page exclusions here   |
| Badge count                           | `SelectedKeyCounter`                                                                            |

## Data and state

- Search is the source of truth for options, facet counts, and total product count.
- Mission filter requests must use the same post-ranking cache key as mission product search (see
  `layout-search`).

## Settings, flags, and overrides

Search experiments should run with separate NAM and non-NAM segments. Speed XP is a separate
fast track, but it must also run in separate geo segments unless first aligned with S&A.

## Conventions and constraints

- **New sidebar and pill-bar fields go on `search-refinements`.**
- **Do not pass brand-page builder arguments on search.**
- **Impressions.** Product filter sidebar and pill bar do not record filter impressions.

## Common pitfalls

- **Recording assignment on the server when it belongs on view or on action.** Stamp an
  `AssignSettingAction` on the SDUI component (`onView` or the action that triggers the change).
  The client records when that fires. `getAndRecordAssignment` on the request assigns retailers who
  never saw the change.
- **New UX on the treatment arm only.** Put the action on the new component for treatment. The
  control arm must still serialize an invisible component that carries the same action, or control
  never assigns.
- **Empty sidebar and pill bar, no error.** Mission gate off, no mission query with filters, or an
  empty search container all look the same. Check the "No mission query returned filters" warning
  before assuming search failed.
- **Assuming no retailer token means empty.** Refinements still call search. The grid does not.

## How to test

```bash
bazel test //layout/src/integrationTest/kotlin/com/faire/layout/actions:get_layout_v3_action_search_refinements_test
bazel test //layout/src/test/kotlin/com/faire/layout/actions:layout_actions_unit_test
```

Manually, as a logged-in retailer on staging:

1. `POST /api/v3/layout/search-refinements` with query `candles`. Expect a sidebar, a pill bar, and
   a product count.
2. `POST /api/v3/layout/search-stream` with `skipRefinements` unset. Expect a refinements SSE event
   matching step 1.
