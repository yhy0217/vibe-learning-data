---
name: search-suggestions
description: >-
  Behavior spec for the search-box suggestion list and search-input placeholder queries in the layout
  service. Use when changing `GetLayoutV3SearchSuggestionsEmptyPageAction`
  (`POST /api/v3/layout/search/suggestions`, empty-page-suggestions, dismiss),
  `SearchSuggestionsLayoutFetcher`, `SearchSuggestionsEmptyPageFetcher`, the typeahead or empty-state
  producer graphs, selection policy, or suggestion impression recording.
metadata:
  product_area: SEARCH_SUGGESTIONS
  spec_kind: feature-guide
  id: 9ea4da85-2575-4a27-b11d-b08fdc34c25c
  version: 7
paths:
  - "layout/src/*/kotlin/com/faire/search_suggestions/**"
  - "layout/src/main/kotlin/com/faire/layout/actions/GetLayoutV3SearchSuggestionsEmptyPageAction.kt"
---

# Search suggestions

## Feature summary

Layout fills two parts of the search box:

- The **list under the search box** (recents, brands, query suggestions).
- The **placeholder text inside the search input** before the retailer types (`Search for "…"`).

The search service supplies query suggestions, recents, and recommended queries; layout ranks and
composes them as SDUI.

## Scope and boundaries

| Endpoint                                                                                 | What the client renders                                                                                                                           |
| ---------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------- |
| `POST /api/v3/layout/search/suggestions` with a **blank** query                          | Recents and visited brands in the **list under the search box**.                                                                                  |
| `POST /api/v3/layout/search/suggestions` with a **non-blank** query                      | Typeahead in that same list (recents, brands, query suggestions).                                                                                 |
| `GET /api/v3/layout/search/empty-page-suggestions/{retailer_token}` `recommendedQueries` | Cycling **placeholder text in the search input** before the retailer types.                                                                       |
| `GET /api/v3/layout/search/empty-page-suggestions/{retailer_token}` `viewLayout`         | Recents, brands, and trending in the **list under the search box**. Clients that have moved to `POST /suggestions` for the blank query ignore it. |
| `POST /api/v3/layout/search/empty-page-suggestions`                                      | Dismiss a recent term or visited brand.                                                                                                           |
| `DELETE /api/v3/layout/search/suggestions`                                               | Dismiss a recent term or visited brand.                                                                                                           |
| `GET /api/v3/layout/search/suggestions-placeholder`                                      | DEPRECATED.                                                                                                                                       |

- **Search results page** is `layout-search`. **Filter sidebar and pill bar** is `search-filters`.
- **Brand-page typeahead** (`POST /api/v3/layout/brand-page-search/suggestions`) is a different
  action and is out of scope.
- **Recently viewed products and related queries** are sibling actions, not in scope.

## Terminology

- **Typeahead:** a non-blank query on `POST /suggestions`.
- **Control typeahead** (`TYPEAHEAD_HETEROGENEOUS_RANKING_261116` off): recents and query
  suggestions in one list (recents first, then query suggestions). Brands in a separate list under
  a Brands header.
- **Heterogeneous typeahead** (`TYPEAHEAD_HETEROGENEOUS_RANKING_261116` on): recents, brands, and
  query suggestions in one list, ordered by SageMaker score with brands after recents and query
  suggestions. A recent search or query suggestion matching a brand's name shows alongside it. No
  Brands header.
- **Independent brand cap:** recents and query suggestions share one count budget; brands are not
  counted against that budget.

## Availability and eligibility

- `POST /suggestions` accepts `UserRole.ALL` but returns empty without a retailer session.
- Empty-page GET and both dismiss routes require `UserRole.RETAILER`. GET empty-page 403s if the
  path token is not the session retailer.
- Dismiss is a 400 while an employee is impersonating anywhere except local, sandbox, and test.

## Key behaviors and flows

1. **Blank query.** Recents and visited brands in one list, ordered by most recent activity, with
   brands kept visible near the top. On web, `SearchSuggestionsLayoutFetcher` can add a Recent
   title above the list.
2. **Typeahead.** Control or heterogeneous list per `TYPEAHEAD_HETEROGENEOUS_RANKING_261116`. If
   SageMaker scoring fails under heterogeneous, the list stays merged with no Brands header.
   Query suggestions are text-only; they do not carry product images.
3. **Dismiss** removes a recent term or visited brand from later responses.

## Where to work

| Change                                         | Where                                                                                           |
| ---------------------------------------------- | ----------------------------------------------------------------------------------------------- |
| List under the search box (POST routing, SDUI) | `SearchSuggestionsLayoutFetcher`                                                                |
| Typeahead sources and order                    | `TypeaheadSearchSuggestionsProducerGraph`, `TypeaheadPillsProducer`, `TypeaheadSelectionPolicy` |
| Blank-query POST list                          | `EmptyStateSearchSuggestionsProducerGraph`, `EmptyStatePillsProducer`                           |
| Placeholder queries and GET `viewLayout` list  | `SearchSuggestionsEmptyPageFetcher` and its producer graph                                      |
| Dismiss                                        | `SearchSuggestionsEmptyPageRecorder`                                                            |
| Caps and control vs heterogeneous typeahead    | `TypeaheadMaxResultsResolver`, `IndependentBrandCapGate`, `HeterogeneousRankingGate`            |
| Brand-page typeahead                           | Not here                                                                                        |

## Data and state

- Recents and query suggestions come from the search service. Brand visits are layout's retailer
  brand-visit store.

## Settings, flags, and overrides

| Setting                                                   | Effect                                                                                                                                                                                                          |
| --------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `TYPEAHEAD_HETEROGENEOUS_RANKING_261116`                  | On: heterogeneous typeahead. Off: control typeahead. Disables the independent brand cap when on.                                                                                                                |
| `CONSOLIDATE_SEARCH_SUGGESTIONS_LAYOUT_V2_260831`         | Backend no longer reads it; `POST /suggestions` always returns `items`. Kept only because web still reads and assigns it.                                                                                       |
| `MOBILE_TYPEAHEAD_INDEPENDENT_BRAND_CAP_260812`           | Toggle, on for non-NAM only. Recents and query suggestions share a count budget; brands do not. Apps cap server side; web caps the mobile viewport only.                                                        |
| `SEARCH_SUGGESTIONS_RECENT_SEARCH_SUBTITLE_261116`        | "Searched X days ago" subtitle on recents in heterogeneous typeahead only, in calendar days in the retailer's time zone. None past `SEARCH_SUGGESTIONS_RECENT_SEARCH_SUBTITLE_MAX_DAYS` or without a timestamp. |
| `SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_{MOBILE,WEB}`   | Control typeahead list length (`TYPEAHEAD_HETEROGENEOUS_RANKING_261116` off). Heterogeneous typeahead uses the `HETERO_MAX_RESULTS_*` pair.                                                                     |
| `SEARCH_SUGGESTIONS_EMPTY_STATE_MAX_RESULTS_{MOBILE,WEB}` | Blank-query list length.                                                                                                                                                                                        |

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
- **Heterogeneous typeahead failure.** Do not restore the Brands header when SageMaker fails.
- **Empty `POST /suggestions` with no error** is a missing retailer session, not a 403.

## How to test

```bash
bazel test //layout/src/integrationTest/kotlin/com/faire/layout/actions:get_layout_v3_search_suggestions_empty_page_action_test
bazel test //layout/src/test/kotlin/com/faire/search_suggestions:search_suggestions_unit_test
```

Manually, as a logged-in retailer on staging:

1. Leave the search box empty. Expect cycling placeholder text from
   `GET /empty-page-suggestions` `recommendedQueries`.
2. Focus the box with a blank query. Expect recents and brands in one recency-ordered list.
3. Type a prefix. Control typeahead: recents and query suggestions together, brands under a header.
   Heterogeneous typeahead: one mixed list, no Brands header.
4. Dismiss a recent search. Reload the blank-query list; that term is gone.
