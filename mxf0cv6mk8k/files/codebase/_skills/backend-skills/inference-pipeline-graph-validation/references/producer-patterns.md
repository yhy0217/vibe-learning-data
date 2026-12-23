# Producer Patterns

This reference covers all producer patterns you'll encounter when creating
producers for a scoring model's inference pipeline graph.

## Table of Contents

1. [Common conventions](#common-conventions)
2. [Simple item producers](#simple-item-producers)
3. [Item producers with injected dependencies](#item-producers-with-injected-dependencies)
4. [Simple request producers](#simple-request-producers)
5. [Qualifier-based request producers](#qualifier-based-request-producers)
6. [Request producers with injected dependencies](#request-producers-with-injected-dependencies)
7. [Embedding producers](#embedding-producers)
8. [Surface/mapping producers](#surfacemapping-producers)
9. [Creating qualifier annotations](#creating-qualifier-annotations)

---

## Common conventions

All producers follow these conventions:

- Package: `com.faire.inference.producers.item` or `com.faire.inference.producers.request`
- Annotated with `@Singleton` (always) and `@RunOnRequestThread` (usually)
- Implement `com.faire.producers.api.Producer`
- Have a single `@Produces` method named `produces`
- Are `internal` visibility
- Return the generated wrapper type from
  `com.faire.inference.generated.callers.types.*`

```kotlin
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import jakarta.inject.Inject
import jakarta.inject.Singleton
```

---

## Simple item producers

Extract a field directly from `RankingProduct`. Return a `List` with
one entry per candidate.

```kotlin
@RunOnRequestThread
@Singleton
internal class ProductTokenProducer @Inject internal constructor() : Producer {
    @Produces
    fun produces(rankingProducts: List<RankingProduct>): List<ProductToken> {
        return rankingProducts.map { ProductToken(it.token.id) }
    }
}
```

Item producers that access properties directly on `RankingProduct` don't
need any injected dependencies.

---

## Item producers with injected dependencies

When the feature comes from an external cache or service, inject the
dependency and batch-fetch for all candidates.

**Brand-based features** (using `ActiveSearchBrandsCache`):

```kotlin
@RunOnRequestThread
@Singleton
internal class BrandContinentProducer @Inject internal constructor(
    private val brandsCache: ActiveSearchBrandsCache,
) : Producer {
    @Produces
    fun produces(rankingProducts: List<RankingProduct>): List<BrandContinent> {
        val searchBrands = brandsCache.getSearchBrands(
            rankingProducts.mapToSet { it.brandToken },
        )
        return rankingProducts.map { product ->
            val brand = searchBrands[product.brandToken]
            BrandContinent(brand?.basedInCountry?.let(Continent::getContinentFromCountry))
        }
    }
}
```

Key pattern: call the cache once with all brand tokens, then map each
product to its brand's property. Handle missing brands by returning null.

**Time-dependent features** (also inject `Clock`):

```kotlin
@RunOnRequestThread
@Singleton
internal class IsNewBrandProducer @Inject internal constructor(
    private val brandsCache: ActiveSearchBrandsCache,
    private val clock: Clock,
) : Producer {
    @Produces
    fun produces(rankingProducts: List<RankingProduct>): List<IsNewBrand> {
        val searchBrands = brandsCache.getSearchBrands(
            rankingProducts.mapToSet { it.brandToken },
        )
        val now = clock.currentDateTime()
        return rankingProducts.map { product ->
            val brand = searchBrands[product.brandToken]
            IsNewBrand(brand?.isNew(now))
        }
    }
}
```

---

## Simple request producers

Extract a value from a request-scoped object like `RankingSessionData`
or `QueryProcessResults`. Return a single wrapper value.

**From RankingSessionData:**

```kotlin
@RunOnRequestThread
@Singleton
internal class EntryPointQueryProducer @Inject internal constructor() : Producer {
    @Produces
    fun produces(rankingSessionData: RankingSessionData): EntryPointQuery {
        return EntryPointQuery(rankingSessionData.entryPointQuery)
    }
}
```

**From RankingSessionData with StringList wrapping:**

```kotlin
@RunOnRequestThread
@Singleton
internal class FdBrandTokensProducer @Inject internal constructor() : Producer {
    @Produces
    fun produces(rankingSessionData: RankingSessionData): FdBrandTokens {
        return FdBrandTokens(
            StringList(rankingSessionData.retailerTop10FdBrands.map { it.id }),
        )
    }
}
```

---

## Qualifier-based request producers

When a producer needs a specific named input (like "the current product"
vs "any ranking product"), use a `@Qualifier` annotation.

```kotlin
@RunOnRequestThread
@Singleton
internal class CurrentProductTokenProducer @Inject internal constructor() : Producer {
    @Produces
    fun produces(@CurrentProduct currentProduct: RankingProduct?): CurrentProductToken {
        return CurrentProductToken(currentProduct?.token?.id)
    }
}
```

Note: the parameter is nullable because the current product may not
always be available. Always handle the null case.

The `@CurrentProduct` annotation is defined in
`com.faire.inference.producers.keys.CurrentProduct`.

The same pattern applies to `@LastNux` for last-NUX-product features.

---

## Request producers with injected dependencies

Some request-level features need external service calls.

```kotlin
@RunOnRequestThread
@Singleton
internal class GoogleStoreTypeProducer @Inject internal constructor(
    private val googleStoreTypeFetcher: RetailerGoogleStoreTypeFetcher,
) : Producer {
    @Produces
    fun produces(rankingSessionData: RankingSessionData): GoogleStoreType {
        val googleStoreType = rankingSessionData.retailerToken?.let {
            googleStoreTypeFetcher.getGoogleStoreType(it)
        }
        return GoogleStoreType(googleStoreType)
    }
}
```

---

## Embedding producers

Embedding features come from `QueryProcessResults` future maps. They
resolve a `Future` and return the embedding value.

```kotlin
@Singleton
internal class QueryRealTimeMLRV3EmbeddingProducer @Inject internal constructor() : Producer {
    @Produces
    fun produces(queryProcessResults: QueryProcessResults?): QueryRealTime_MLRV3Embedding {
        return QueryRealTime_MLRV3Embedding(
            queryProcessResults
                ?.queryEmbeddingFeatureFutures
                ?.get(OfflineFloatArrayFeatureName.QUERY_TEXT_DEEP_TEXT_MLR_V3_EMBEDDING.featureName())
                ?.get(),
        )
    }
}
```

Note: embedding producers typically omit `@RunOnRequestThread` because
they call `.get()` on a Future which may block.

The `OfflineFloatArrayFeatureName` enum has a variant for each embedding
type. The feature name in the generated code tells you which enum variant
to use (e.g., `query_real_time_mlr_v3_embedding` maps to
`QUERY_TEXT_DEEP_TEXT_MLR_V3_EMBEDDING`).

---

## Surface/mapping producers

Some features require translating between naming conventions.

```kotlin
@RunOnRequestThread
@Singleton
internal class SurfaceProducer @Inject internal constructor() : Producer {
    @Produces
    fun produces(surfaceName: SurfaceName): Surface {
        val surface = when (surfaceName.feature) {
            "product_first" -> "CATNAV"
            "frequently_bought_together" -> "MINI_BRAND_SHOP"
            "similar_products_from_same_brand" -> "MINI_BRAND_SHOP"
            "more_from_brand" -> "MINI_BRAND_SHOP"
            else -> surfaceName.feature?.uppercase()
        }
        return Surface(surface)
    }
}
```

The mapping logic should be derived from the scoring model's existing
request-building code. Look for how the model translates the surface name
to the value passed to `Caller.createRequest()`.

---

## Creating qualifier annotations

If a producer parameter needs a qualifier that doesn't exist yet, create
it in `search/src/main/kotlin/com/faire/inference/producers/keys/`:

```kotlin
package com.faire.inference.producers.keys

import jakarta.inject.Qualifier

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
internal annotation class CurrentProduct
```

Qualifiers are simple marker annotations. They're used when multiple
values of the same type exist in the producer graph and you need to
distinguish between them (e.g., "the current product" vs "the last NUX
product" — both are `RankingProduct?`).
