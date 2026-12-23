# Validation and checklist

Use this reference to validate each PR in a FaireSource surface-specific recommendations stack.

## PR 1 validation

Run a broad compile across all affected projects. Exhaustive `when` errors can appear in any of
them.

- Run `bazel build //search/... //core/core-ranking/core-ranking-api/... //core/core-search/... //layout/layout-migrating/...`
  to confirm compilation and detekt, and `bazel test //search/...` for affected unit test targets.

## PR 2 validation

- Run `bazel build //search/...` to regenerate KSP output (only if new producer was added) and confirm detekt.

## PR 3 validation

- Run `bazel build //search/... //core/core-fbf/core-fbf-settings/...` and `bazel test //search/...` to confirm
  compilation, detekt, and tests.

## File map

| File                                                                                                                          | Change                |
| ----------------------------------------------------------------------------------------------------------------------------- | --------------------- |
| `protos/src/main/proto/indigofair/search_service.proto`                                                                       | PR 1                  |
| `protos/src/main/proto/faire/core_search/retrieval_intent.proto`                                                              | PR 1                  |
| `protos/src/main/kotlin/com/faire/proto/search/RetrievalPurposeExtensions.kt`                                                 | PR 1                  |
| `core/core-funnel-metrics/src/main/kotlin/com/faire/search/funnel/metrics/AdsRetrievalPathwayExtensions.kt`                   | PR 1                  |
| `core/core-adlib/src/main/kotlin/com/faire/core/adlib/surface/AdsSurface.kt`                                                  | PR 1                  |
| `core/core-ranking/core-ranking-api/src/main/kotlin/com/faire/search/ranking/systems/RankingSource.kt`                        | PR 1                  |
| `search/src/main/kotlin/com/faire/search/searcher/fairesource/FaireSourceSurface.kt`                                          | PR 1                  |
| `search/src/main/kotlin/com/faire/search/searcher/fairesource/FaireSourceProductsRequestData.kt`                              | PR 1                  |
| `search/src/main/kotlin/com/faire/search/searcher/fairesource/FaireSourceProductsSearchTemplateFactory.kt`                    | PR 1                  |
| `search/src/main/kotlin/com/faire/search/searcher/fairesource/FaireSourceRetrievalQuerySizeResolver.kt`                       | PR 1                  |
| `search/search-settings/src/main/kotlin/com/faire/search/settings/FaireSourceSearchSetting.kt`                                | PR 1, query sizes     |
| `search/search-settings/src/settingsValues/kotlin/com/faire/search/FaireSourceSearchSettingConfigurationModule.kt`            | PR 1, query sizes     |
| `search/src/main/kotlin/com/faire/search/searcher/recommendedproducts/RecommendedProductsSearchTemplateFactory.kt`            | PR 1                  |
| `search/src/main/kotlin/com/faire/search/searcher/recommendedproducts/ranking/RecommendedProductsCandidatesRanker.kt`         | PR 1                  |
| `layout/layout-migrating/src/main/kotlin/com/faire/layout/recommendations/FaireSourceProductsService.kt`                      | PR 1                  |
| `search/src/main/kotlin/com/faire/search/endpoints/SearchFaireSourceProductsRpc.kt`                                           | PR 1, if brand filter |
| `core/core-search/core-search-retrieval/core-search-retrieval-api/src/main/kotlin/com/faire/search/ElasticsearchQueryName.kt` | PR 2, if new producer |
| `search/src/main/kotlin/com/faire/search/elasticsearch/querysearcher/producers/faire_source/Fbf*SearchResultsProducer.kt`     | PR 2, if new producer |
| `search/src/main/kotlin/com/faire/search/elasticsearch/querysearcher/RecommendedProductsSearchProducerGraph.kt`               | PR 2, if new producer |
| `search/src/main/kotlin/com/faire/search/elasticsearch/querysearcher/RecommendedProductsSearchResultsCombiner.kt`             | PR 2, if new producer |
| `search/src/integrationTest/kotlin/com/faire/search/SearchFaireSourceProductsRpcTest.kt`                                      | PR 2                  |
| `core/core-fbf/core-fbf-settings/src/main/kotlin/com/faire/settings/FulfilledByFaireSetting.kt`                               | PR 3, if needed       |
| `core/core-fbf/core-fbf-settings/src/settingsValues/kotlin/com/faire/settings/FulfilledByFaireSettingConfigurationModule.kt`  | PR 3, if needed       |

## PR 1 checklist

- [ ] `FaireSourceSurface` proto enum updated in `search_service.proto`.
- [ ] `ProductRecommendationSurface` proto enum updated in `search_service.proto`.
- [ ] `RetrievalPurpose` proto enum updated in `retrieval_intent.proto`.
- [ ] `RetrievalPurposeExtensions.kt` false branches updated in both `isAnyCatnav()` and `isAnyProductSearch()`.
- [ ] `AdsRetrievalPathwayExtensions.kt` unknown branch updated.
- [ ] `AdsSurface.kt` `fromProductRecommendationSurface()` updated.
- [ ] `FaireSourceSurface.kt` Kotlin enum and `toProductRecommendationSurface()` mapping updated.
- [ ] `FaireSourceProductsRequestData.kt` proto-to-internal surface mapping updated.
- [ ] `RankingSource.kt` new surface value and `isAdsStrategy()` false branch updated.
- [ ] `FaireSourceProductsSearchTemplateFactory.kt` retrieval purpose, ranking source, blending algorithm, and default page size `when` branches updated.
- [ ] `FAIRE_SOURCE_*_QUERIES_SIZE_CONFIGURATION` added in `FaireSourceSearchSetting.kt` and production values in `FaireSourceSearchSettingConfigurationModule.kt`.
- [ ] `FaireSourceRetrievalQuerySizeResolver.kt` `resolveQuerySizes` updated.
- [ ] `RecommendedProductsSearchTemplateFactory.kt` all seven `when` branches updated.
- [ ] `RecommendedProductsCandidatesRanker.kt` non-ads branch updated.
- [ ] `FaireSourceProductsService.kt` null branch updated.
- [ ] Brand-filter validation updated if applicable.
- [ ] Broad compile, unit tests, and detekt pass.

## PR 2 checklist

- [ ] New `Fbf*` leaf extends `SearchResultsProducerV2` if needed, gated on `queryConfigs`, using `executeQuery` and `FbfElasticsearchFilters`.
- [ ] Composite declared next to the leaf; graph `@Dependency` points at the composite plus `Fbf*Results`.
- [ ] `RecommendedProductsSearchResultsCombiner` takes `@Fbf*Results` and concatenates it in the non-ads `responses` branch.
- [ ] Named query is in the surface `FAIRE_SOURCE_*_QUERIES_SIZE_CONFIGURATION` with a positive size.
- [ ] Leaf `@Produces` takes specific DAG args, not `RecommendedProductsSearcherProducerInput`.
- [ ] `Fbf*Results` qualifier stays in the producer file.
- [ ] `ElasticsearchQueryName` updated if new producer.
- [ ] KSP regenerated if new producer.
- [ ] Unit tests inject V2 base fields and assert `queryConfigs` gating plus query shape.
- [ ] Integration test added to `SearchFaireSourceProductsRpcTest`.
- [ ] Producer integration coverage added if new producer.
- [ ] Detekt passes.

## PR 3 checklist

- [ ] Setting defined in `FulfilledByFaireSetting.kt`.
- [ ] `ExperimentSetting` uses different `defaultValue` and `defaultTestValue`, if applicable.
- [ ] Setting configured in `FulfilledByFaireSettingConfigurationModule.kt`.
- [ ] Setting wired into `FaireSourceProductsSearchTemplateFactory.getDefaultPageSize()`.
- [ ] Compile, tests, and detekt pass for both `:search` and `:core:core-fbf:core-fbf-settings`.

## Example stack

These three PRs implement `FAIRE_SOURCE_EMAIL_CTA` and serve as a concrete reference:

- PR 1, surface config and mappings: Faire/backend#242645
- PR 2, integration test: Faire/backend#242650
- PR 3, `ExperimentSetting` `FAIRE_SOURCE_EMAIL_CTA_MAX_RECS_300326`: Faire/backend#242651
