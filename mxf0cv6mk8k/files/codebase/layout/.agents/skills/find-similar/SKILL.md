---
name: find-similar
description: >-
  Behavior spec for find-similar and image-search results in the layout service. Use when changing
  `GetLayoutV3FindSimilarAction` (`POST /api/v3/layout/find-similar`, `GET /api/v3/layout/find-similar/view-layout`),
  `LayoutSDUIFindSimilarPageFetcher`, find-similar page templates, or visually similar product
  compose and impressions.
metadata:
  product_area: SEARCH
  spec_kind: feature-guide
  id: 7687b360-c089-415a-8e90-aefa0369e678
  version: 1
paths:
  - "layout/src/*/kotlin/com/faire/search/find_similar/**"
  - "layout/src/main/kotlin/com/faire/layout/actions/GetLayoutV3FindSimilarAction.kt"
  - "layout/layout-migrating/src/main/kotlin/com/faire/layout/page_template/FindSimilarPageTemplates.kt"
  - "layout/layout-migrating/src/main/kotlin/com/faire/layout/page_template/MobileAppFindSimilarPageTemplates.kt"
---

# Find similar and image search

## Feature summary

Layout serves one SDUI results page for two client surfaces that share `POST /api/v3/layout/find-similar`:

- **Find similar:** the retailer taps a product. The request anchors on `parentProductToken`.
- **Image search:** the retailer uploads a photo from the search bar. The request anchors on
  `imageBase64`.

Search ranks visually similar products; layout composes tiles, the parent-product banner (find
similar only), pagination, and impressions.

## Scope and boundaries

| Endpoint                                                     | What the client renders                                                                        |
| ------------------------------------------------------------ | ---------------------------------------------------------------------------------------------- |
| `POST /api/v3/layout/find-similar` with `parentProductToken` | Find-similar results: parent-product banner on page 1, then product tiles.                     |
| `POST /api/v3/layout/find-similar` with `imageBase64`        | Image-search results: product tiles, no parent-product banner.                                 |
| `GET /api/v3/layout/find-similar/view-layout`                | FPS shell: an empty `FilterablePaginatedSection` that the client fills with the POST response. |

- **Search results page** (query or mission) is `layout-search`.
- **Filter sidebar and pill bar** is `search-filters`. Find similar has no filters.
- **Search-box list and placeholder queries** are `search-suggestions`.
- **Search service** owns visually similar retrieval and ranking (`getVisuallySimilarProducts`).
  Layout does not re-rank.
- **Find-similar CTA on product tiles elsewhere** (search grid, PDP) is owned by those surfaces.
  Hide and education for `PRODUCT_TILE_VISUAL_OVERWHELM_CLEANUP_XP_260915` is
  `find-similar-visual-overwhelm`. This guide is the results page after that tap or after an image
  upload.

## Terminology

- **Anchor:** exactly one of `parentProductToken` (find similar) or `imageBase64` (image search).
- **Parent-product banner:** page-1 header above the grid on find similar, showing the product the
  retailer came from.

## Availability and eligibility

- Both endpoints require `UserRole.RETAILER`. A session without a retailer token returns empty.
  Nothing is thrown.
- The POST requires `paginationData.pageNumber`. Clients must not set page size; layout takes it
  from the find-similar page template.
- Product-anchored requests require `parentImpressionId`. Image-anchored requests do not.

## Key behaviors and flows

1. The action requires exactly one anchor and calls `LayoutSDUIFindSimilarPageFetcher`.
2. Layout asks search for visually similar products, hydrates tiles with the same pipeline as the
   search results page, and stamps impressions. Find similar logs under find-similar containers;
   image search logs under image-search containers.
3. Page 1 of find similar adds the parent-product banner above the grid. Image search does not.
4. Empty search results still record an impression request and return the empty-page header.
5. Nested find-similar on result tiles is on when `FIND_SIMILAR_ON_FIND_SIMILAR_PAGE_260203` is on
   (product-anchored). Image-search tiles always keep the find-similar action.

## Where to work

| Change                                   | Where                                                                                                            |
| ---------------------------------------- | ---------------------------------------------------------------------------------------------------------------- |
| Request validation                       | `GetLayoutV3FindSimilarAction`                                                                                   |
| Compose, banner, empty page, impressions | `LayoutSDUIFindSimilarPageFetcher`                                                                               |
| Row layout and page size                 | `FindSimilarPageTemplates`, `MobileAppFindSimilarPageTemplates`, `PageTemplateSelector` (`isFindSimilar = true`) |
| Tile hydrate                             | `SearchPageProductEnricher` and `SearchPageSDUIComponentHelpers` (same as `layout-search`)                       |
| Visually similar ranking                 | Search service, not here                                                                                         |

There is no producer graph on this path. Do not route it through `GetLayoutV3SearchPageAction`.

## Data and state

- Search returns ranked products and pagination; layout owns presentation and impression state.
- Image-search assignment for `FIND_SIMILAR_IMAGE_SEARCH_260508` is a client gate. Layout does not
  read it; the POST already accepts `imageBase64`.

## Settings, flags, and overrides

| Setting                                     | Effect                                                                                                        |
| ------------------------------------------- | ------------------------------------------------------------------------------------------------------------- |
| `FIND_SIMILAR_ON_FIND_SIMILAR_PAGE_260203`  | Off: product-anchored result tiles do not carry a nested find-similar action. Image-anchored tiles always do. |
| `MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103` | Tighter grid on the FPS shell and tiles.                                                                      |
| `FIND_SIMILAR_IMAGE_SEARCH_260508`          | Client-only. Layout does not branch on it.                                                                    |

Search experiments should run with separate NAM and non-NAM segments. Speed XP is a separate
fast track, but it must also run in separate geo segments unless first aligned with S&A.

## Common pitfalls

- **Recording assignment on the server when it belongs on view or on action.** Stamp an
  `AssignSettingAction` on the SDUI component (`onView` or the action that triggers the change).
  The client records when that fires. `getAndRecordAssignment` on the request assigns retailers who
  never saw the change.
- **New UX on the treatment arm only.** Put the action on the new component for treatment. The
  control arm must still serialize an invisible component that carries the same action, or control
  never assigns.
- **Setting page size on the request** is rejected. Page size comes from the template.

## How to test

```bash
bazel test //layout/src/integrationTest/kotlin/com/faire/layout/actions:get_layout_v3_find_similar_action_test
bazel test //layout/src/integrationTest/kotlin/com/faire/layout/actions:get_layout_v3_find_similar_view_layout_test
```

Manually, as a logged-in retailer on staging:

1. From a product tile, open find similar. `POST /api/v3/layout/find-similar` with
   `parentProductToken`. Expect a parent-product banner on page 1 and a grid of similar products.
2. Upload a photo from the search bar. `POST /api/v3/layout/find-similar` with `imageBase64`. Expect
   a grid and no parent-product banner.
3. `GET /api/v3/layout/find-similar/view-layout` (with or without `parentProductToken`). Expect one
   `filterablePaginatedSection`.
