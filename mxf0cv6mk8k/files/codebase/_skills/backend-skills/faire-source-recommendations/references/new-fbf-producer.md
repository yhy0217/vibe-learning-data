# New Fbf\* producer

Use this reference when the new surface requires a data retrieval source that does not exist in any
current `Fbf*` producer, such as a new embedding model or ML signal.

Also read the `producers` skill for DAG mechanics (`@Produces`, composites, qualifiers, graph
`@Dependency`, tests, and KSP). This file overrides that skill on two Faire Source conventions:

- New retrieval leaves extend `SearchResultsProducerV2`. Do not take
  `RecommendedProductsSearcherProducerInput`, and do not gate on `namedQuerySources`.
- Keep the result `@Qualifier` in the same file as the leaf (`Fbf*Results`), matching existing
  Faire Source producers. Do not move it to `producers/qualifiers/`.

Do not copy remaining `Fbf*Producer` classes that still take the legacy input bag. For V2 leaf,
composite, `queryConfigs`, and `executeQuery` shape, model on
`ApparelSimilarityProductsSearchResultsProducer` or
`RecentlyClickedProductsQRPQuerySearchResultsProducer`. For FBF enrollment and category
exclusions, use `FbfElasticsearchFilters`.

## What makes an Fbf\* producer

An `Fbf*` retrieval producer in the `faire_source` package:

1. Extends `SearchResultsProducerV2` and sets `override val namedQuery`.
2. Fetches FBF-eligible products (token list, KNN, or another Elasticsearch query).
3. Applies the FBF enrollment filter via `FbfElasticsearchFilters.fbfEnrollmentFilter`.
4. Applies cart-category exclusions via `categoryExclusions(request.exclusionCategoryPathIdentifiers)`.
5. Short-circuits with `isConfigured(retrievalContext.queryConfigs)` so it runs only when the
   surface template included this named query.
6. Runs the query with `executeQuery` — do not inject `QuerySearcher.Factory` or
   `@ProductSearcher ElasticsearchSingleSearcher`. Those are field-injected on the V2 base.

`queryConfigs` and `maxSizePerSource` come from the surface query-size setting
(`FaireSourceSearchSetting.FAIRE_SOURCE_*_QUERIES_SIZE_CONFIGURATION` →
`FaireSourceRetrievalQuerySizeResolver.resolveQuerySizes` → template `query { }` blocks).
There is no factory `getQueryConfigMap()` or `FAIRE_SOURCE_*_QUERY_CONFIG` Kotlin map.
Gating on `queryConfigs` is the V2 equivalent of the old `namedQuerySources` check.

## Step N1. Add a new `ElasticsearchQueryName`

File: `core/core-search/core-search-retrieval/core-search-retrieval-api/src/main/kotlin/com/faire/search/ElasticsearchQueryName.kt`

Under the `// Faire Source Recommendations Queries` section, add the new named query constant with
an appropriate `defaultRatio`:

```kotlin
// Faire Source Recommendations Queries
FBF_GNN_LONG_TERM_PREFERENCE_QUERY(defaultRatio = 3.0),
// ... existing entries ...
FBF_MY_NEW_SIGNAL_QUERY(defaultRatio = 3.0),
```

`NamedQuery` reads `resultsRatio` from `namedQuery.defaultRatio`. Omit `resultsRatio` unless
this query must override the enum default.

## Step N2. Create the leaf and composite

File: `search/src/main/kotlin/com/faire/search/elasticsearch/querysearcher/producers/faire_source/FbfMyNewSignalSearchResultsProducer.kt`

Name the leaf `FbfMyNewSignalSearchResultsProducer`, matching other V2 query-search
leaves. Do not use the legacy `Fbf*Producer` suffix.

The leaf's `@Produces` method takes the specific DAG values it needs — not
`RecommendedProductsSearcherProducerInput`. Typical Faire Source args:

- `retailer: SearchRetailer?` when the signal is retailer-scoped
- `primaryRelevanceQuery: NamedQuery` as the filter/query base
- `request: RecommendedProductsRequestData` for `exclusionCategoryPathIdentifiers` (and surface, if needed)
- `retrievalContext: SearchRetrievalContext`

Add further args only when the leaf actually uses them (anchor tokens, embeddings, and so on).

```kotlin
@Singleton
internal class FbfMyNewSignalSearchResultsProducer @Inject constructor(
    private val mySignalProvider: MySignalProvider,
) : SearchResultsProducerV2() {
    override val namedQuery = FBF_MY_NEW_SIGNAL_QUERY

    @Produces
    fun produces(
        retailer: SearchRetailer?,
        primaryRelevanceQuery: NamedQuery,
        request: RecommendedProductsRequestData,
        retrievalContext: SearchRetrievalContext,
    ): List<QuerySearchProducerResult> {
        if (!isConfigured(retrievalContext.queryConfigs)) return listOf()

        val retailerToken = retailer?.token ?: return listOf()
        val productTokens = mySignalProvider.get(retailerToken)
        if (productTokens.isEmpty()) return listOf()

        val queryBuilder = FbfElasticsearchFilters.fbfEnrollmentFilter(
            primaryRelevanceQuery.queryBuilder.addIn(
                fieldName = ElasticsearchFields.TOKEN,
                fieldValues = productTokens.map { it.id },
            ),
        ).categoryExclusions(request.exclusionCategoryPathIdentifiers)

        val query = NamedQuery(
            namedQuery = namedQuery,
            queryBuilder = queryBuilder,
        )

        return listOfNotNull(
            executeQuery(
                query = query,
                retrievalContext = retrievalContext,
            ),
        )
    }
}
```

Declare a composite in the same file. It depends on the leaf plus every producer whose output the
leaf consumes. The composite `@Produces` signature must match the graph runtime inputs.

```kotlin
@Dependency(FbfMyNewSignalSearchResultsProducer::class)
@Dependency(MutableRetailerTokenProducer::class)
@Dependency(PrimaryRelevanceQueryProducer::class)
@Dependency(SearchRetailerFromOptionalRetailerTokenProducer::class)
internal interface FbfMyNewSignalCompositeSearchResultsProducer : Producer {
    @Produces
    fun produces(
        request: RecommendedProductsRequestData,
        retrievalContext: SearchRetrievalContext,
    ): List<QuerySearchProducerResult>
}
```

Include `MutableRetailerTokenProducer` and `SearchRetailerFromOptionalRetailerTokenProducer` only
when the leaf takes `SearchRetailer?`. Include `PrimaryRelevanceQueryProducer` only when it takes
`primaryRelevanceQuery`. Do not depend on `RecommendedProductsSearcherInputCompositeProducer`.

Do not use `RetailerGoogleStoreTypeProducer` for checkout or other non-home-feed Faire Source
surfaces: that producer is NUX-home-feed gated and returns null there. If the signal needs Google
Store Type on those surfaces, look it up on the leaf (for example `RetailerGoogleStoreTypeCache`
with `useNewTable = true`).

### Qualifier annotation

Keep `@FbfMyNewSignalResults` in this same file, targeting `VALUE_PARAMETER`, matching other
`Fbf*Results` annotations.

## Step N3. Register the composite and merge results in the combiner

Graph `@Dependency` only tells KSP the node exists. Hits reach ranked results only if
`RecommendedProductsSearchResultsCombiner` takes the qualified list and concatenates it in the
non-ads `responses` branch. Missing that parameter means the producer runs and its hits are dropped.

File: `search/src/main/kotlin/com/faire/search/elasticsearch/querysearcher/RecommendedProductsSearchProducerGraph.kt`

Depend on the composite plus the result qualifier:

```kotlin
@Dependency(
    FbfMyNewSignalCompositeSearchResultsProducer::class,
    FbfMyNewSignalResults::class,
)
```

File: `search/src/main/kotlin/com/faire/search/elasticsearch/querysearcher/RecommendedProductsSearchResultsCombiner.kt`

Add a combiner parameter:

```kotlin
@FbfMyNewSignalResults fbfMyNewSignalResults: List<QuerySearchProducerResult>,
```

Concatenate it in the **non-ads** `responses` branch, next to the other `fbf*` lists (around the
`fbfCategoryBestSellersResults + … + fbfSimilarRetailersBoughtResults` block):

```kotlin
fbfCategoryBestSellersResults +
    // ... existing fbf* lists ...
    fbfMyNewSignalResults +
    fbfSimilarRetailersBoughtResults +
```

Do not add it to the ads `responses` branch.

Then regenerate the graph implementation in Step N5. KSP runs automatically as part of
`bazel build //search/...`; do not run a separate KSP task, and do not inject or invoke the
composite from unit tests. A composite is packaging only.

## Step N4. Put the named query in the surface query-size setting

A positive size both sizes the Elasticsearch request and puts the query in
`retrievalContext.queryConfigs`. Do not add a factory Kotlin `mapOf` or a `getQueryConfigMap()`
method — those do not exist.

### Existing surface

Add `FBF_MY_NEW_SIGNAL_QUERY.name to 50` (or the agreed candidate count) to that surface's
`FAIRE_SOURCE_*_QUERIES_SIZE_CONFIGURATION` in both:

- Definition `defaultTestValue`: `search/search-settings/src/main/kotlin/com/faire/search/settings/FaireSourceSearchSetting.kt`
- Production/staging `singleValue`: `search/search-settings/src/settingsValues/kotlin/com/faire/search/FaireSourceSearchSettingConfigurationModule.kt`

The resolver already maps that surface to the setting in `resolveQuerySizes`.

### New surface

Do this in PR 1 (see `references/surface-config.md`): add a new
`FAIRE_SOURCE_MY_NEW_SURFACE_QUERIES_SIZE_CONFIGURATION` setting, production values, and an
exhaustive `when` branch in `FaireSourceRetrievalQuerySizeResolver.resolveQuerySizes`. `FaireSourceProductsSearchTemplateFactory.create()` already
calls `resolveQuerySizes` and emits `query { }` blocks.

`defaultValue` on these settings is an empty map. Integration tests that need the query must enable
it with `settingsMutator.writeSingleValue` (see Step N6).

## Step N5. Build and compile

- Run `bazel build //search/...` to regenerate KSP output and confirm Kotlin compilation.

## Step N6. Write producer tests

### Unit tests

File: `search/src/test/kotlin/com/faire/search/elasticsearch/querysearcher/producers/faire_source/FbfMyNewSignalSearchResultsProducerUnitTest.kt`

Instantiate the leaf only. `SearchResultsProducerV2` / `AbstractSearchResultsProducerV2` populate
`querySearcherFactory` and `elasticsearchSingleSearcher` with `@Inject lateinit`; set them with
the same reflection helper as `SearchEvalCatNavQuerySearchResultsProducerTest.injectBaseFields`
and `ApparelSimilarityProductsSearchResultsProducerUnitTest`.

Call `produces` with the leaf's specific args. Put the named query in
`retrievalContext.queryConfigs` (an `ElasticsearchQueryConfig` map), not `namedQuerySources` or
only `maxSizePerSource`.

Cover:

- Empty when the named query is absent from `queryConfigs`.
- Empty when required retailer / signal data is missing.
- One `QuerySearchProducerResult` when the signal is present; `resultsRatio` matches the enum
  default.
- Captured `NamedQuery` includes TOKEN (or KNN) constraints, FBF enrollment, and category
  exclusions.

Capture the query with MockK `firstArg()` on `querySearcher.search`. Do not use `io.mockk.slot`.

### Integration tests

Model on:
`search/src/integrationTest/kotlin/com/faire/search/elasticsearch/querysearcher/producers/faire_source/FbfGnnLongTermPreferenceProducerTest.kt`

Enable the query with `settingsMutator.writeSingleValue` on the surface query-size setting (for
checkout interstitial, `FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_QUERIES_SIZE_CONFIGURATION`). Do not
depend on a follow-up query-size PR.

Cover:

- Eligible surface config returns FBF products from this named query.
- Category exclusions drop matching products.
- Non-enrolled products are excluded.
