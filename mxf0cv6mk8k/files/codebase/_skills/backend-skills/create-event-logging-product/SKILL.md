---
name: create-event-logging-product
description: >
  Backend product impression logging — storeImpressionRequest, recordProductTiles,
  ProductSurfaceContainer values, and per-candidate impression IDs. Use for any product grid, carousel,
  feed, or search results whose impressions are new, missing, or mis-attributed.
paths:
  - protos/src/main/proto/faire/logging/surfaces/product_*
  - core/core-impressions/**
  - "**/ProductTileImpressionRecorder*.kt"
  - core/core-layout/**/ProductSurfaceContainerConverter.kt
  - search/src/main/kotlin/com/faire/search/endpoints/**
  - "**/*SduiProducerRecommender.kt"
  - "**/*PageComposer.kt"
user-invocable: true
metadata:
  product_area: IMPRESSION_LOGGING
  id: 73b9c282-386f-41fd-8bd9-cb5d0cc4c53f
  version: 4
---

# Product impression logging (backend)

Product impressions feed the canonical impressions datasets — VPC, the long-term destination, and
CPI, which is being migrated off but still live. They attribute order volume to surfaces and train
retrieval and ranking models, and they cannot be backfilled: a surface that ships without them looks
like a surface nobody used.

Every data fetch needs two kinds of row — one **impression request** describing the fetch, and one
**product impression** per product served. The request row is what makes the impression rows
joinable, so the order of the steps below is not stylistic. Brand tiles take the other path
(`recordBrandTiles`, `BrandSurfaceContainer`) and share this surface's one data fetch.

Read `create-event-logging/references/ui-hierarchy.md` before adding enum values, and
`create-event-logging/references/identifiers.md` for identifier semantics.

## Step 1 — Get the container values

Find or add, in `protos/src/main/proto/faire/logging/surfaces/`:

- a `Surface` value for the page, if the page is new;
- a `ProductSurfaceContainer` value named `<SURFACE>_<CONTAINER_NAME>`;
- a `ProductContainerVariant` value named `<CONTAINER>_<VARIANT>`, only if two instances of this
  container differ in content in a way analysts need separated; otherwise
  `PRODUCT_CONTAINER_VARIANT_EMPTY`.

Run `SurfaceContainerNamingConventionTest` after editing — its allow-list is frozen, so a prefix
violation has to be fixed in the proto.

## Step 2 — Make sure every tile carries a data fetch candidate ID

Each served product needs its own data fetch candidate ID. Call it that in prose and review; the
field is named `impressionId` — `ProductImpression.impressionId`, the `impression_id` column, and
`impressionId` on the tile returned to the client — but that name is legacy. The recorded row and the
returned tile have to carry the same value, and that is what attributes a click, add-to-cart, or
board save back to the tile that produced it.

Minting it is the caller's job. `ProductTileImpressionRecorder` copies `tile.product.impressionId`
onto the row and never generates one, and the brand path's `populateImpressionIdsForBrandTiles` has
no product equivalent, so a tile that arrives without an ID is recorded with a null ID and loses its
attribution silently.

- **Search-backed surfaces** already have one: ranking assigns `PostRankingProduct.impressionId`
  from `trackingInfo.searchCandidateId` and it flows through enrichment onto the tile. Ads
  candidates carry a `ppi_`-prefixed ID from `generateImpressionId(forAdImpression = true)`, which
  `ImpressionsRecorder.isAdsImpressionId` recognizes downstream. Pass both through untouched —
  regenerating breaks the join to the ads and ranking logs.
- **Everything else** mints one per tile at tile-build time, as `TrendsLeanProductTilesProducer` and
  `TileService.fetchLeanProductTilesWithoutImpressionRecording` do:

```kotlin
val rpcProducts = productTokens.map { token ->
    RpcProduct(
        token = token,
        promotedBy = listOf(),
        isPromoted = false,
        impressionId = impressionsRecorder.generateImpressionId(),
    )
}
```

Two rules keep the ID useful:

- **Mint early**, at candidate generation rather than once the page is final. IDs on candidates that
  ranking or filtering later drops are not wasted — they let offline analysis join a candidate back
  to earlier logs such as `elasticsearch_candidates`.
- **Mint once, and carry the ID on the candidate object.** The tile in the response and the recorded
  row have to carry the same value, and the recorder's maps keyed by impression ID
  (`overridePositionsByImpressionId`, `originatingDataFetchIdByImpressionId`) miss silently when it
  differs or is null. An index-keyed map has to be re-keyed on every filter or reorder, and one that
  forgets shifts every ID onto the wrong product.

## Step 3 — Publish the container to clients

**SDUI surfaces.** Set the definition on the component's logging data so the client never hardcodes
a container name:

```kotlin
componentContainerDefinition = ComponentContainerDefinition(
    productContainerDefinition = ProductContainerDefinition(
        productSurfaceContainer = ProductSurfaceContainer.TREND_DETAILS_PAGE_GRID,
        productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
    ),
)
```

Always also register the container so a caller holding only a component name can resolve it.
`ComponentContainerDefinitionConverter` keeps no mapping of its own and only delegates, so the arm
goes in the converter for the entity type — `getProductSurfaceContainer` in
`core/core-layout/src/main/kotlin/com/faire/layout/products/ProductSurfaceContainerConverter.kt` for
products, and `getBrandSurfaceContainer` in the sibling `brands/BrandSurfaceContainerConverter.kt`
for brands. Add a matching arm to `getProductContainerVariant` when the container has a variant.

Registering it is not the same as calling it. Hardcode the `ComponentContainerDefinition` directly,
as above, whenever the container is known in the current scope. Call the converter only when the
grouping is generic — the component or container name arrives from an upstream caller and the
function building the payload cannot know which container it is.

**Non-SDUI surfaces.** Accept the container and variant as request parameters when the client knows
them, and always return the `requestId` in the response so the client can attach it to its own
events.

## Step 4 — Record

Generate (or reuse) a `requestId` at the start of request processing → store the request once, on the
top-level server hop of the data fetch → record once per container at the end, right before the
response is returned.

```kotlin
val requestId = generateRequestId()

val recordedImpressionRequest = impressionsRecorder.storeImpressionRequest(
    request = request,
    path = impressionsPath,
    requestId = requestId,
    componentContainerData = listOf(
        ComponentContainerData.forProduct(
            productSurfaceContainer = productSurfaceContainer,
            productContainerVariant = productContainerVariant,
        ),
    ),
)

impressionsRecorder.recordProductTiles(
    recordedImpressionRequest = recordedImpressionRequest,
    containerName = productSurfaceContainer.name,
    tiles = leanProductTiles,
    brandsByToken = brandsByToken,
    productSurfaceContainer = productSurfaceContainer,
    productContainerVariant = productContainerVariant,
)
```

The arguments worth thinking about:

- **`request`** — the parameters that produced these candidates, which is not necessarily the request
  this hop received. When search is downstream, this has to match what was sent to search, so the
  logged filters describe what actually ranked. When search is not downstream, pass whatever
  parameters the surface was called with. `null` is right only when there were no parameters.
- **`path`** — identifies the endpoint rather than the surface. It is what the CPI surface is
  generated from and the field tests filter on, and it is a debugging-only field in VPC. Keep it
  stable across releases.
- **`componentContainerData`** — every container this one request will record for: three carousels
  means three entries, and still one `storeImpressionRequest` call.
- **`containerName`** — the name identifying the container that produced the rows, conventionally
  `productSurfaceContainer.name`. Set it on every call, including on a surface with a single
  container: it is what tells rows apart as soon as a second container is added, so leaving it out
  costs a migration later. Plenty of existing call sites pass `null` and the parameter's own
  documentation still permits it for a single container — do not copy either. A few legacy surfaces
  pass a free-form string instead (`SideCartRecommendationsService`, `RealBrandUtils`); prefer the
  container name over inventing a new one.
- **`tiles`** and **`brandsByToken`** — the `LeanProductTile`s and the brands behind them, which
  populate brand-level attributes such as Insider (empty map when the surface shows no brand
  information). A handful of legacy tile types have a `toLeanProductTileForImpressions()` conversion
  in `LeanProductTileImpressionExtensions.kt`; anything else should be a real lean tile.
- **`recordedImpressionRequest`** — the witness from `storeImpressionRequest`, nullable by design
  (no session, impersonation, perf dark read). Pass the nullable value straight through.

Record as close to the API response as possible, and record the same objects you returned, so what
you log is what you served and the impression IDs from step 2 match.

### Adding the first container to a surface

1. Call `storeImpressionRequest` on the top-level server hop of the data fetch.
2. Keep that call above any early return in the fetch, such as one on an empty candidate list.
3. Declare the container in `componentContainerData`.
4. Pass `containerName` (conventionally `productSurfaceContainer.name`) to `recordProductTiles`.

Worked examples: `layout/src/main/kotlin/com/faire/trends/producers/TrendsLeanProductTilesProducer.kt`
(single container, stored and recorded in the producer that builds the tiles) and
`backend/backend-recommendations/src/main/kotlin/com/faire/recommendations/RecommendationsApi.kt`
(non-SDUI endpoint taking the container from request params).

Two things not to copy from the Trends producer. It returns early when `productTokens.isEmpty()`
before storing anything, so an empty fetch logs no impression request at all — the second rule above
is the part it gets wrong. And its container is defined twice, not once: the `ProductContainerDefinition`
used for recording lives in that producer, while the `ComponentContainerDefinition` the client
receives is a separate literal in `TrendsTileWrapperComponentsProducer`. Changing one and not the
other is what makes client events carry a different container than the rows.

### Adding another container to a surface that already has one

1. Move the existing `storeImpressionRequest` call out of the tile producer or fetcher that owns it,
   up to the top-level server hop.
2. Move it above any early return in the fetch, such as one on an empty candidate list.
3. Declare every container in that one call's `componentContainerData`.
4. Set `containerName` (conventionally `productSurfaceContainer.name`) on every `recordProductTiles`
   call, including any that previously passed `null`.
5. Pass the same `RecordedImpressionRequest?` to every one of those calls.

Worked example: `layout/src/main/kotlin/com/faire/layout/recommendations/LayoutRecommendationSectionFetcher.kt`
(multi-carousel SDUI, `containerName` per carousel). It returns `emptyHostViewLayout` when
`carouselResults.isEmpty()` before it stores the request, so follow it for the per-carousel wiring
and not for that ordering.

### Producer graphs

A graph with one container can store and record in the producer that builds the tiles, the way
`TrendsLeanProductTilesProducer` does — the only Layout producer recording product tiles today. Split
the two once more than one producer records, so the request is still stored exactly once:

1. Give the impression request its own `Producer` whose `@Produces` output is
   `ImpressionsRecorder.RecordedImpressionRequest?`.
2. Declare it in the graph as `@Dependency(<Recorder>::class, <Recorded>::class)`, where `<Recorded>`
   is a qualifier annotation and not the `RecordedImpressionRequest` type — in the example below it is
   `BrandPageSearchSuggestionsImpressionRecorded`.
3. Take that output as a parameter on every producer that records tiles, so the graph orders the
   request before the rows.

That wiring comes from `search/src/main/kotlin/com/faire/search/suggestions/`, where
`BrandPageSearchSuggestionsImpressionRecorder` produces the witness and
`BrandPageSearchSuggestionsResponseProducer` takes it as a parameter it never reads. Copy the shape
but not the arguments: it records search suggestions, so it passes `componentContainerData = listOf()`
and never calls `recordProductTiles`, while a product grid has to declare every container in that
list. No product surface uses this split yet, so expect to be first.

`SearchBrandLeanProductTilesResponseProducer` shows the other shape — it constructs a
`RecordedImpressionRequest` inline from an upstream request ID because
`BrandPageResponseImpressionsRecorder` already stored the request earlier in the search pipeline.
That is only correct when the request row is genuinely stored on an earlier hop, and it gives up the
happens-before edge the graph would otherwise enforce.

## Step 5 — Test it

`ImpressionTester` (`core/core-impressions/src/testFixtures/kotlin/com/faire/events/ImpressionTester.kt`)
reads the fake Kinesis streams. Assert both row types — a test that only checks the impression rows
passes while the request row is missing, which is the failure that actually happens:

```kotlin
val impressionRequest = impressionTester.getImpressionRequests().single { it.path == impressionsPath }
assertThat(impressionRequest.requestId).isNotNull()
assertThat(impressionRequest.requestId).isEqualTo(response.requestId)
assertThat(impressionRequest.productSurfaceContainers).isEqualTo(productSurfaceContainer.name)
assertThat(impressionRequest.productContainerVariants).isEqualTo(productContainerVariant.name)

val servedTiles = response.productTiles
val productImpressions = impressionTester.getProductImpressions().filter { it.path == impressionsPath }
assertThat(productImpressions).hasSameSizeAs(servedTiles)
assertThat(productImpressions.map { it.requestId }).containsOnly(impressionRequest.requestId)
assertThat(productImpressions.map { it.impressionId }).doesNotContainNull()
assertThat(productImpressions.map { it.impressionId }).doesNotHaveDuplicates()
assertThat(productImpressions.map { it.impressionId })
    .containsExactlyInAnyOrderElementsOf(servedTiles.map { it.product?.impressionId })
```

Read the response type for the accessor rather than assuming: the recommendations responses expose
`productTiles`, and other endpoints return tiles under their own names and nesting, so `servedTiles`
above stands in for whatever that endpoint calls them. Rows are not logged in any guaranteed order,
so compare them with the in-any-order variants; `position` is the field to assert on when order
itself matters.

The ID assertions are the ones nothing else in the system will complain about, and they are needed
together. Parity alone passes when both sides are null, which is the missing-ID failure itself;
without the duplicate check, one ID reused across every row also passes. Tying every row's
`requestId` back to the request row is what catches rows recorded against the wrong fetch.

`FaireSourceCartRecommendationsServiceTest` in `backend/backend-recommendations/src/integrationTest`
is the closest thing to this block in the repo today.

Logging doesn't need endpoint-level coverage: a component test can install
`ImpressionsRecorderModule` and read the recorded rows through `ImpressionTester`
(`core/core-impressions/src/testFixtures/`), as `InsiderBrandsRecommenderComponentTest` in
`backend/backend-insider/src/componentTest` does. Load the `kotlin-testing` skill to choose the level
for the assertions above, and bind `NoopImpressionsRecorder`
(`core/core-impressions/core-impressions-api/src/testFixtures/`) in tests that exercise the surface
but do not assert on logging.

## Gotchas

| Symptom                                                                                            | Cause                                                                                                                                                                                                                                                    |
| -------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `Attempted to record product impressions without an impression request.`                           | `storeImpressionRequest` is missing or ran after the tiles; the witness was null and the rows were dropped                                                                                                                                               |
| Impression request row exists, impression rows do not                                              | `recordProductTiles` never ran, or ran with an empty tile list                                                                                                                                                                                           |
| Rows exist but downstream joins are empty                                                          | Container or variant disagrees between the request, the rows, and the client                                                                                                                                                                             |
| `impressionId` null on the rows, or `[EnrichmentProduct] Missing impression id for <token>` logged | The tile reached the recorder with no candidate ID — nothing mints one for you on the product path, and enrichment logs the miss when an upstream producer drops it                                                                                      |
| Rows have IDs, but clicks still do not attribute                                                   | IDs minted twice, so the recorded value differs from the client's — or `requestId` was not returned                                                                                                                                                      |
| IDs land on the wrong products                                                                     | An index-keyed ID map was not re-keyed after a later filter or reorder                                                                                                                                                                                   |
| Container recorded as `PRODUCT_SURFACE_CONTAINER_UNKNOWN`                                          | The value handed to `storeImpressionRequest` and `recordProductTiles` was null or unresolved — a nullable container threaded through, or a converter lookup that missed because the container was never registered in `ProductSurfaceContainerConverter` |
| Rows carry the right container but client events carry none                                        | The `ComponentContainerDefinition` was never published on the component, so the client has nothing to read it from                                                                                                                                       |
| Naming-convention test fails                                                                       | Container not prefixed with a `Surface` value, or variant not prefixed with its container                                                                                                                                                                |
| Two containers on one page produce indistinguishable rows                                          | `containerName` left null on both calls, or only one container declared                                                                                                                                                                                  |

## Related recorders

`ImpressionsRecorder` covers more than tiles. Use the narrower method when it fits, rather than
forcing a product-tile shape:

| Method                           | Use for                                                        |
| -------------------------------- | -------------------------------------------------------------- |
| `recordFlashSales`               | Flash-sale tiles (stores its own impression request)           |
| `recordProductReviewImpressions` | Product review lists and carousels                             |
| `recordFilterImpression`         | Filter chips offered on a request                              |
| `recordSuggestionImpressions`    | Search suggestion / typeahead rows                             |
| `recordLayoutImpression`         | SDUI layout elements (sections, carousels) as opposed to tiles |
| `recordPromoLabelImpression`     | Promo label text rendered on tiles                             |
| `recordProductEmailImpression`   | Products in an outbound email                                  |
