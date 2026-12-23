# Faire backend caches — cache types (when to use what)

## RedisOnlyCache

Default “I need a cache”—see **[SKILL.md](SKILL.md)** (**Critical rules**, **Default pattern**). Slower than in-memory; invalidation is
costlier.

### Loading (`getRedisLoadingCache`)

`search/src/main/kotlin/com/faire/reorder/RetailerPurchasedProductDetailsCache.kt`

> **Note:** the real file predates the **V2** default in **Critical rules** and still uses `STANDARD` in production.
> The snippet below shows what a **new** cache in this shape must write instead.

```kotlin
val cache = redisOnlyCacheProvider.getRedisLoadingCache(
    cacheName = "RetailerPurchasedProductDetailsCache",
    valueTypeLiteral = typeLiteral(),
    loader = ::loadPreviouslyOrderedProducts,
    encoder = LZ4,
    expireAfter = Duration.ofDays(1),
    cacheSerializationPerformance = CacheSerializationPerformance.V2, // a new cache should default to V2
)
```

### Non-loading (`getRedisCache`) — candidate to convert to loading

`carts/src/main/kotlin/com/faire/carts/filter_sections/cache/CartFilterSectionsCache.kt`

```kotlin
private val cache = redisOnlyCacheProvider.getRedisCache<String, List<FilterSection>>(
    cacheName = "FilterSectionsCache",
    expireMillis = Duration.ofMinutes(10).toMillis(),
    valueTypeLiteral = object : TypeLiteral<List<FilterSection>>() {},
)
```

### TTL: minutes vs hours (`getRedisCache`)

**Minutes** — `backend/backend-webserver/backend-webserver-api/src/main/kotlin/com/faire/webserver/EntityTagCache.kt`

```kotlin
private val entityTagCache = redisOnlyCacheProvider.getRedisCache<String, CacheValue?>(
    cacheName = ENTITY_CACHE,
    expireMillis = Duration.ofSeconds(300).toMillis(),
    valueTypeLiteral = object : TypeLiteral<CacheValue?>() {},
    encoder = LZ4,
)
```

**Hours** — `core/core-taxes/src/main/kotlin/com/faire/carts/producers/ShippingCostEstimateResponseProducer.kt`

```kotlin
private val shippingCostEstimateResponseCache = redisOnlyCacheProvider
    .getRedisCache<CacheKey, ShippingCostEstimateResponse>(
        cacheName = "CheckoutShippingCalculator.shippingCostEstimateResponseCache",
        expireMillis = Duration.ofHours(3L).toMillis(),
        valueTypeLiteral = object : TypeLiteral<ShippingCostEstimateResponse>() {},
        encoder = LZ4,
    )
```

### Loading cache with **encoder** (LZ4)

`search/src/main/kotlin/com/faire/search/ads/AdsAcquiredRetailersCache.kt`

```kotlin
private val cache = redisOnlyCacheProvider.getRedisLoadingCache(
    cacheName = "AdsAcquiredRetailersCache.cacheV2",
    expireAfter = Duration.ofDays(7),
    valueTypeLiteral = object : TypeLiteral<Set<Token<BRAND>>>() {},
    encoder = LZ4,
    loader = ::loadBrandTokens,
    cacheSerializationPerformance = CacheSerializationPerformance.STANDARD,
)
```

### `getRedisCache` + **serializer factory** (Gson)

`search/src/main/kotlin/com/faire/search/products/cache/BrandPageSearchPostRankingCacheV3.kt`

```kotlin
private val postRankingCache = redisOnlyCacheProvider
    .getRedisCache<String, BrandPageSearchCacheValueV3>(
        cacheName = "BrandPageSearchPostRankingCacheV3",
        expireMillis = EXPIRE_MILLIS,
        valueTypeLiteral = object : TypeLiteral<BrandPageSearchCacheValueV3>() {},
        encoder = LZ4,
        serializerFactory = fasterGsonSerializationFactory,
    )
```

## `DistributedRedisBackedCache` (via `CaffeineProvider.getWithRedisCaching`)

Historically common; use **selectively** now: **small** working set, **slow deserialization**, **high** hit rate,
**infrequent** invalidation. **Keep** invalidation **narrow** and **batched** so nexus fan-out stays bounded—wide
invalidations trigger storms and miss spikes.

**Type name:** `CaffeineProvider.getWithRedisCaching(...)` **returns** `DistributedRedisBackedCache<K, V>`
(`AbstractCaffeineProvider`)—Caffeine + Redis + nexus—not `RedisOnlyCacheProvider`.

### Read-through without Redis write-back

`getWithoutRedisWriteBack` / `getAllWithoutRedisWriteBack` read Caffeine, then Redis, then the cache's
`batchLoadFunction`, and store hits in memory only. Use them for values that are cheap to load, or that
shouldn't be shared across pods through Redis.

### Batch load + **`refreshAfter`** (Gzip)

`backend/backend-retailers/backend-retailers-api/src/main/kotlin/com/faire/retailers/style_quiz/GoogleStoreTypeSuggestions.kt`

```kotlin
private val googleStoreTypeTrieCache = caffeineProvider.getWithRedisCaching(
    expireAfter = Duration.ofDays(1),
    cacheName = "googleStoreTypeTrie",
    valueTypeLiteral = object : TypeLiteral<ShingledWordTrie<GoogleStoreTypeSuggestionCandidate>>() {},
    batchLoadFunction = ::fetchGoogleStoreTypeTrieByKeys,
    maximumSize = 50L,
    configOverride = CaffeineConfigOverride(
        refreshAfter = Duration.ofDays(7L),
        cacheEncoder = Gzip,
    ),
    serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
)
```

### Warmup (`MustFinishCacheWarmer`)

`search/search-suggestions/src/main/kotlin/com/faire/search/suggestions/SearchSuggesterSuggestedBrands.kt` — on startup, **read** each
distinct cache key you need in production so the batch loader populates Redis/Caffeine before traffic (here: verified vs
non-verified user tri).

```kotlin
private val brandsNormalizedTrieWithBrandQualityScoreV2Cache = caffeineProvider.getWithRedisCaching(
    expireAfter = Duration.ofDays(1),
    cacheName = "brandQualityScoreTrie",
    valueTypeLiteral = object : TypeLiteral<ShingledWordTrie<BrandSuggestionCandidate>>() {},
    batchLoadFunction = ::fetchBrandsSuggestionTrieByNormalizedQuery,
    maximumSize = 2L,
    configOverride = CaffeineConfigOverride(
        refreshAfter = Duration.ofHours(23L),
        cacheEncoder = Gzip,
    ),
    serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
)

override fun warmCache() {
    brandsNormalizedTrieWithBrandQualityScoreV2Cache[true]
    brandsNormalizedTrieWithBrandQualityScoreV2Cache[false]
}
```

## Action-scoped

Same data fetched many times in **one** request/job; per-action hash map; not shared across requests.

## InMemoryCacheProvider

Use when there are too many invalidations for distributed cache, but too latency-sensitive for Redis-only (e.g.
`RealAudienceProfileLookupCache`).

`core/core-settings/src/main/kotlin/com/faire/settings/audience/RealAudienceProfileLookupCache.kt`

```kotlin
private val brandAudienceProfileCache = inMemoryCacheProvider.getCache<CacheKey, MaterializedAudienceProfile>(
    cacheLoader = { key -> batchLoadBrandAudienceProfiles(setOf(key))[key] },
    cacheName = "AudienceProfileLookup.brandV3",
    recordMetrics = true,
    expireAfterWrite = Duration.ofMinutes(15),
    maxCacheSize = 60_000L,
)
```

### Optional as cache value (“no row” without endless misses)

Use **`Optional<T>`** (or another explicit “absent” wrapper) as the **cached value type** when a key can **legitimately**
have no data (no row, nothing in Dynamo, etc.). The loader must still return **one map entry per requested key**:
**`Optional.of(value)`** when data exists, **`Optional.empty()`** when it does not. If you **omit** a key from the loader
result, the cache keeps treating it as a **miss** and will re-run the loader on every access.

When **reading**, unwrap for callers (e.g. `optional.orElse(null)`).

`core/core-settings/src/main/kotlin/com/faire/settings/CoreSettingsProviderCache.kt`

```kotlin
private val bucketData by lazy {
    inMemoryCacheProvider.getCache(
        name = "bucketData",
        expireAfterWrite = ofMinutes(5),
        loader = ::loadBucketDataByName,
    )
}

private fun loadBucketDataByName(
    keys: Iterable<SettingName>,
): Map<SettingName, Optional<List<SettingSegmentData>>> {
    val found = settingsDataAccessor.getConfigurations(keys.toSet())
        .mapValues { (_, v) -> SettingSegmentData.fromSettingConfiguration(v) }
        .mapValues { (_, v) -> Optional.of(v) }

    val missing = (keys - found.keys).associateWith { Optional.empty<List<SettingSegmentData>>() }

    return found + missing
}
```

## WireCache

**Wire / proto**, often entity-backed: **in-memory → Redis → DynamoDB** (then DB), per `WireCache` /
`RealWireCache`. **Use** that stack for WireCache tiers; **S3** belongs to blobs / CI and similar, out of scope here
unless the PR is explicitly **S3-backed caching**.

### WireCache + Dynamo TTL (days)

`catalogs/catalogs-products/catalogs-products-persistence/src/main/kotlin/com/faire/catalogs/persistence/entities/DbCatalogProduct.kt`

```kotlin
val WIRE_CACHE_CONFIG = WireCacheConfig(
    name = WIRE_CACHE_NAME,
    size = 500_000L,
    dynamoTable = "catalogs_wire_cache_products",
    dynamoAverageTTL = Duration.ofDays(150),
    levels = WIRE_CACHE_LEVELS,
)
```

## Deprecated data provider: `RegionalCaffeineBackedDataProvider`

**Deprecated** (`ReplaceWith = DynamoBackedDataProvider`): S3 file–backed + **Caffeine**, **not resilient to
evictions**. **Add** new providers by **extending** **`DynamoBackedDataProvider`**. See
`core/core-dataprovider/.../RegionalCaffeineBackedDataProvider.kt`.

### Reading a JSON-list value from a `DynamoBackedDataProvider`

When the value is a JSON list stored as a String column (e.g. an ETL emits
`ARRAY_AGG(OBJECT_CONSTRUCT(...))`):

- `convertToDynamoDBAttributes` → `gson.toJson(...)`; `convertFromDynamoDBItem` → `item.get<String>(col)`
  then `gson.fromJson(..., TypeToken<List<Map<String, Any>>>)`. Hoist the `TypeToken` to a file-level `val`.
- gson decodes JSON numbers as **`Double`** — read numeric fields via `(v as? Number)?.toLong()`, never a
  direct `Long` cast.

**Testing:** `convertFromDynamoDBItem` is **`protected`**, so tests can't call it directly. Round-trip via
`DataProviderTester.insertIntoDynamo(provider, map)`, or seed raw ETL-shaped JSON with a raw
`FaireDynamoDBClient.putItem(...)` (create the table first via `insertIntoDynamo`).
