# Surface config and mappings

Use this reference for PR 1 of a new FaireSource surface-specific recommendations path.

## Proto: add to `FaireSourceSurface`

File: `protos/src/main/proto/indigofair/search_service.proto`

Find the `SearchFaireSourceProductsRequest` message and its nested `FaireSourceSurface` enum.
Add the new value with the next available field number:

```proto
enum FaireSourceSurface {
    FAIRE_SOURCE_SURFACE_UNKNOWN = 0;
    FAIRE_SOURCE_CART = 1;
    FAIRE_SOURCE_PDP_MINI_SHOP = 2;
    FAIRE_SOURCE_BRAND_PAGE_MINI_SHOP = 3;
    FAIRE_SOURCE_ATC_MINI_SHOP = 4;
    FAIRE_SOURCE_CART_EMAIL = 5;
    FAIRE_SOURCE_EMAIL_CTA = 6;
    FAIRE_SOURCE_MY_NEW_SURFACE = 7;
}
```

## Proto: add to `ProductRecommendationSurface`

File: `protos/src/main/proto/indigofair/search_service.proto`

Find `SearchRecommendedProductsRequest.ProductRecommendationSurface`. Add the new
`FAIRE_SOURCE_*` value with the next available index:

```proto
FAIRE_SOURCE_MY_NEW_SURFACE = 14;
```

## Proto: add to `RetrievalPurpose`

File: `protos/src/main/proto/faire/core_search/retrieval_intent.proto`

Find the existing `FAIRE_SOURCE_*` entries and add:

```proto
FAIRE_SOURCE_MY_NEW_SURFACE = <next available index>;
```

## Kotlin: add to `FaireSourceSurface`

File: `search/src/main/kotlin/com/faire/search/searcher/fairesource/FaireSourceSurface.kt`

Add the enum value and product-recommendation-surface mapping:

```kotlin
enum class FaireSourceSurface {
    // ... existing values ...
    /** Faire Source [description of new surface]. */
    FAIRE_SOURCE_MY_NEW_SURFACE,
}

fun FaireSourceSurface.toProductRecommendationSurface(): ProductRecommendationSurface {
    return when (this) {
        // ... existing mappings ...
        FaireSourceSurface.FAIRE_SOURCE_MY_NEW_SURFACE -> ProductRecommendationSurface.FAIRE_SOURCE_MY_NEW_SURFACE
    }
}
```

## Kotlin: add to `RankingSource`

File: `core/core-ranking/core-ranking-api/src/main/kotlin/com/faire/search/ranking/systems/RankingSource.kt`

Add the enum value:

```kotlin
FAIRE_SOURCE_MY_NEW_SURFACE(source = "faire_source_my_new_surface"),
```

Add it to the `false` branch of `isAdsStrategy()`:

```kotlin
FAIRE_SOURCE_MY_NEW_SURFACE,
-> false
```

## Kotlin: update `FaireSourceProductsSearchTemplateFactory`

File: `search/src/main/kotlin/com/faire/search/searcher/fairesource/FaireSourceProductsSearchTemplateFactory.kt`

This factory configures each surface's ranking source, blending algorithm, and page size.
Retrieval query names and candidate counts do **not** live in a factory Kotlin map. There is no
`getQueryConfigMap()` and no `FAIRE_SOURCE_*_QUERY_CONFIG` constant.

`create()` already calls `FaireSourceRetrievalQuerySizeResolver.resolveQuerySizes` and emits a
template `query { elasticsearchQueryName; candidateSetSize }` block per positive size. That is what
fills `retrievalContext.queryConfigs` and turns on V2 `isConfigured(queryConfigs)` gating.

### Query sizes: setting + resolver

Cart Email uses `FAIRE_SOURCE_CART_EMAIL_QUERIES_SIZE_CONFIGURATION` independently of Cart.
It was outside the cart retrieval experiment and retains its previous 50/50/50 mix even if the
new setting has not reached the runtime configuration yet.

Add a NoIdentifier `ConfigurationSetting<ElasticsearchQuerySizeConfig, Unit>` named
`FAIRE_SOURCE_MY_NEW_SURFACE_QUERIES_SIZE_CONFIGURATION`.

File: `search/search-settings/src/main/kotlin/com/faire/search/settings/FaireSourceSearchSetting.kt`

Model on `FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_QUERIES_SIZE_CONFIGURATION`. Keys are
`ElasticsearchQueryName.name` strings. Keep `defaultValue` as an empty `querySizes` map. Put the
surface's queries in `defaultTestValue`:

```kotlin
val FAIRE_SOURCE_MY_NEW_SURFACE_QUERIES_SIZE_CONFIGURATION:
    ConfigurationSetting<ElasticsearchQuerySizeConfig, Unit> by
    configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Faire Source my new surface Elasticsearch query sizes.",
        defaultValue = ElasticsearchQuerySizeConfig(querySizes = mapOf()),
        defaultTestValue = ElasticsearchQuerySizeConfig(
            querySizes = mapOf(
                ElasticsearchQueryName.FBF_GNN_LONG_TERM_PREFERENCE_QUERY.name to 50,
                ElasticsearchQueryName.FBF_SIMILAR_RETAILERS_BOUGHT_QUERY.name to 50,
            ),
        ),
    )
```

File: `search/search-settings/src/settingsValues/kotlin/com/faire/search/FaireSourceSearchSettingConfigurationModule.kt`

Ship the same map as production/staging `singleValue`.

File: `search/src/main/kotlin/com/faire/search/searcher/fairesource/FaireSourceRetrievalQuerySizeResolver.kt`

Add the exhaustive `when` branch in `resolveQuerySizes`:

- `FAIRE_SOURCE_MY_NEW_SURFACE -> settings.get(FAIRE_SOURCE_MY_NEW_SURFACE_QUERIES_SIZE_CONFIGURATION)`

### Factory `when` branches

Add a page-size setting if the surface has a custom default (see existing
`FAIRE_SOURCE_*_DEFAULT_PAGE_SIZE` settings), then add a branch to each factory `when`:

- `getRetrievalPurpose()`: `FaireSourceSurface.FAIRE_SOURCE_MY_NEW_SURFACE -> RetrievalPurpose.FAIRE_SOURCE_MY_NEW_SURFACE`
- `getRankingSource()`: `FaireSourceSurface.FAIRE_SOURCE_MY_NEW_SURFACE -> RankingSource.FAIRE_SOURCE_MY_NEW_SURFACE`
- `getBlendingAlgorithm()`: `FaireSourceSurface.FAIRE_SOURCE_MY_NEW_SURFACE -> ROUND_ROBIN` or `MAX_SCORES`
- `getDefaultPageSize()`: typically `params.maxNumResults ?: settings.get(FAIRE_SOURCE_MY_NEW_SURFACE_DEFAULT_PAGE_SIZE)`

## Kotlin: update `FaireSourceProductsRequestData`

File: `search/src/main/kotlin/com/faire/search/searcher/fairesource/FaireSourceProductsRequestData.kt`

This maps proto `FaireSourceSurface` to internal `FaireSourceSurface`. Add before the
`FAIRE_SOURCE_SURFACE_UNKNOWN` error case:

```kotlin
ProtoFaireSourceSurface.FAIRE_SOURCE_MY_NEW_SURFACE -> FaireSourceSurface.FAIRE_SOURCE_MY_NEW_SURFACE
```

## Fix exhaustive `when` expressions

Adding new proto values triggers exhaustive `when` failures. Fix all affected call sites.

### `RetrievalPurpose` value

File: `protos/src/main/kotlin/com/faire/proto/search/RetrievalPurposeExtensions.kt`

Add to the false branch in both `isAnyCatnav()` and `isAnyProductSearch()`:

```kotlin
RetrievalPurpose.FAIRE_SOURCE_MY_NEW_SURFACE,
-> false
```

File: `core/core-funnel-metrics/src/main/kotlin/com/faire/search/funnel/metrics/AdsRetrievalPathwayExtensions.kt`

Add to the unknown branch:

```kotlin
RetrievalPurpose.FAIRE_SOURCE_MY_NEW_SURFACE,
-> AdsRetrievalPathway.UNKNOWN
```

### `ProductRecommendationSurface` value

File: `core/core-adlib/src/main/kotlin/com/faire/core/adlib/surface/AdsSurface.kt`

Add before the existing `PDP`, `PDP_SPSB`, etc. cases:

```kotlin
FAIRE_SOURCE_MY_NEW_SURFACE -> null // No ads for Faire Source my new surface recommendations
```

Add the import for `ProductRecommendationSurface.FAIRE_SOURCE_MY_NEW_SURFACE`.

File: `search/src/main/kotlin/com/faire/search/searcher/recommendedproducts/RecommendedProductsSearchTemplateFactory.kt`

This is separate from `FaireSourceProductsSearchTemplateFactory`; it handles the unified
`ProductRecommendationSurface` proto enum. Add `FAIRE_SOURCE_MY_NEW_SURFACE` to these exhaustive
`when` branches:

- `getRetrievalSize()` - alongside other `FAIRE_SOURCE_*` values, use `settings.get(PRODUCT_RECOMMENDATION_RETRIEVAL_SIZE)`.
- `getRetrievalPurpose()` - alongside other `FAIRE_SOURCE_*` values, use `RetrievalPurpose.PRODUCT_RECOMMENDATIONS`.
- `getDefaultPageSize()` - alongside other `FAIRE_SOURCE_*` values, use `settings.get(PRODUCT_RECOMMENDATION_DEFAULT_PAGE_SIZE)`.
- `getCandidateSetSize()` - alongside other `FAIRE_SOURCE_*` values, use `PDP_DEFAULT_MAX_RETRIEVAL_SIZE`.
- `getRankingSource()` - add an explicit branch to `RankingSource.FAIRE_SOURCE_MY_NEW_SURFACE`.
- `getAdsRankingSource()` - alongside other `FAIRE_SOURCE_*` values, use `getRankingSource(surface)`.
- `getAdsRetrievalSourcesWithSize()` - alongside other `FAIRE_SOURCE_*` values, use `mapOf()`.

Add the import for `ProductRecommendationSurface.FAIRE_SOURCE_MY_NEW_SURFACE`.

File: `search/src/main/kotlin/com/faire/search/searcher/recommendedproducts/ranking/RecommendedProductsCandidatesRanker.kt`

Add `RankingSource.FAIRE_SOURCE_MY_NEW_SURFACE` to the non-ads branch alongside other
`FAIRE_SOURCE_*` values.

### Proto `FaireSourceSurface` value

File: `layout/layout-migrating/src/main/kotlin/com/faire/layout/recommendations/FaireSourceProductsService.kt`

Add `FaireSourceSurface.FAIRE_SOURCE_MY_NEW_SURFACE` to the `-> null` branch of
`getRankedProductTokens()`.

## Validation: brand filter support

File: `search/src/main/kotlin/com/faire/search/endpoints/SearchFaireSourceProductsRpc.kt`

Only update this if the surface supports brand filters. Add the new surface to the brand-filter
allowlist:

```kotlin
require(
    request.surface == FaireSourceSurface.FAIRE_SOURCE_PDP_MINI_SHOP ||
        request.surface == FaireSourceSurface.FAIRE_SOURCE_BRAND_PAGE_MINI_SHOP ||
        request.surface == FaireSourceSurface.FAIRE_SOURCE_MY_NEW_SURFACE,
) {
    "Brand filter is only supported on PDP and brand page mini-shop surfaces"
}
```
