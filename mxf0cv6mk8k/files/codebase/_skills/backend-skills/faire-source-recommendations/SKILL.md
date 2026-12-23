---
name: faire-source-recommendations
description: >
  Set up a new FaireSource surface-specific search/recommendations path end-to-end.
  Use when adding a new FaireSource surface (e.g., FAIRE_SOURCE_MY_NEW_SURFACE) that needs
  its own retrieval queries, ranking config, and optional new Fbf* producer.
  New Fbf* retrieval producers extend SearchResultsProducerV2 with a composite; do not use
  RecommendedProductsSearcherProducerInput or namedQuerySources.
  Covers all three stacked PRs: surface config/mappings, producers + integration test, settings/config.
paths:
  - search/src/**/faire_source/**
  - search/src/**/fairesource/**
  - search/src/**/*FaireSource*
  - protos/src/main/proto/faire/fbf/**
  - core/core-fbf/**
metadata:
  id: 2008b6ef-0a13-41c0-be8d-527d89709729
  version: 6
  product_area: FAIRE_SOURCE
---

# FaireSource Surface-Specific Recommendations Setup

Use this skill to configure a new end-to-end surface-specific recommendations path
for FaireSource (Fulfilled-by-Faire) products. The surface-specific path wires together
retrieval queries, ranking config, blending strategy, page size, optional validation, and
optional settings.

## When to use

Trigger this skill for requests like:

- "set up surface-specific FaireSource recommendations for [surface name]"
- "create a FaireSource recommendations path for [surface name]"
- "set up `FAIRE_SOURCE_[NAME]` end-to-end"
- "wire a new FBF surface in search"

## Pre-flight: inputs to confirm

Before writing code, confirm:

1. **Surface name** - `SCREAMING_SNAKE_CASE` suffix after `FAIRE_SOURCE_`, e.g. `MY_NEW_SURFACE`
   gives full enum name `FAIRE_SOURCE_MY_NEW_SURFACE`.
2. **Query sources** - which FBF retrieval queries the surface uses. Existing options include:
   `FBF_GNN_LONG_TERM_PREFERENCE_QUERY`, `FBF_GNN_COMPLEMENTARY_TAXONOMY_QUERY`,
   `FBF_SIMILAR_RETAILERS_BOUGHT_QUERY`, `FBF_CATEGORY_BESTSELLER_QUERY`, and
   `FBF_MTE_RETAILER_KNN_QUERY`.
3. **Candidate set sizes** - candidates per query, typically 35-55, default 50.
4. **Blending algorithm** - `ROUND_ROBIN` or `MAX_SCORES`.
5. **Default page size** - returned result count, typically 32-36.
6. **Brand filter support** - whether this surface filters by a specific brand. If yes,
   update validation in `SearchFaireSourceProductsRpc`.
7. **Settings or feature flag** - whether the surface needs a per-retailer setting,
   feature toggle, or experiment.
8. **New Fbf\* producer** - whether the surface needs a new ML signal or data source.

## Overview: 3 stacked PRs

Split implementation across three stacked PRs so each can be reviewed independently.
PR 1 must land entirely in one commit because the proto, Kotlin enum, and factory mappings
reference each other; partial state breaks CI.

```text
main
  -> PR 1: Surface config and mappings
       -> PR 2: Producers and integration test
            -> PR 3: Settings/config
```

At the end, create the stacked PRs by:

1. Committing each PR's changes to its own branch (`main -> pr1 -> pr2 -> pr3`).
2. Pushing each branch.
3. Creating PRs with the base set to the previous branch in the stack.

## Reference files

Read these files only when their step applies:

| Need                                                                                                                                 | Read                                                                                 |
| ------------------------------------------------------------------------------------------------------------------------------------ | ------------------------------------------------------------------------------------ |
| Add proto values, Kotlin enums, factory mappings, query-size settings, exhaustive `when` fixes, and optional brand-filter validation | `references/surface-config.md`                                                       |
| Add a new `Fbf*` retrieval producer or producer tests                                                                                | `references/new-fbf-producer.md` and the `producers` skill                           |
| Add a feature toggle, experiment, or tunable config                                                                                  | `references/settings-config.md` and [faire-settings-backend](../faire-settings-backend/SKILL.md) |
| Run validation, verify the file map/checklist, or find an example stack                                                              | `references/validation-and-checklist.md`                                             |

## PR 1: Surface config and mappings

Branch off `main`. Add the new surface to the proto enums, internal Kotlin enums, ranking source,
factory mappings, request mapping, exhaustive `when` branches, and the query-size setting that
`FaireSourceRetrievalQuerySizeResolver` reads. Query sizes are not a factory Kotlin map.

Follow `references/surface-config.md` for the exact file list and code patterns.

If the surface supports brand filters, also update `SearchFaireSourceProductsRpc` validation in
PR 1.

Before moving to PR 2, run the PR 1 validation commands in
`references/validation-and-checklist.md`.

## PR 2: Producers and integration test

Branch off PR 1. Add a smoke integration test for the new surface in
`SearchFaireSourceProductsRpcTest`.

If the surface needs a new data source, add a `SearchResultsProducerV2` `Fbf*` leaf and composite,
register the composite on the producer graph, add `@Fbf*Results` to
`RecommendedProductsSearchResultsCombiner` and concat it in the non-ads `responses` branch,
regenerate KSP, and add producer coverage. Use `references/new-fbf-producer.md` for FBF-specific
requirements and the `producers` skill for DAG mechanics. Do not copy `Fbf*` producers that still
take `RecommendedProductsSearcherProducerInput`.

Before moving to PR 3, run the PR 2 validation commands in
`references/validation-and-checklist.md`.

## PR 3: Config / settings

Branch off PR 2. Create this PR only when the surface needs a feature flag, experiment, or tunable
setting.

Use `references/settings-config.md` for FBF-specific setting placement, naming, identifier-type,
and factory-wiring guidance, and [faire-settings-backend](../faire-settings-backend/SKILL.md) for backend
definition, FSL, and deploy-ordering rules.

Before finishing, run the PR 3 validation commands in
`references/validation-and-checklist.md`.

## Callers: how surfaces are invoked

All call sites go through `SearchRecommendedProductsClient` in
`search/search-client/src/main/kotlin/com/faire/search/SearchRecommendedProductsClient.kt`.

Use the existing `getFaireSourceRecommendations()` method unless the surface has different request
fields, such as a brand filter.

```kotlin
searchRecommendedProductsClient.getFaireSourceRecommendations(
    retailerToken = retailerToken,
    surface = FaireSourceSurface.FAIRE_SOURCE_MY_NEW_SURFACE,
    anchorProductTokens = anchorTokens,
    maxNumResults = 32,
)
```
