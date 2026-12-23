# Faire backend caches — invalidation

**Kotlin** examples for **`invalidate`**, prefix invalidation in tests, and **`Optional`**-valued caches. Loader and
cache-type patterns: [reference-cache-types.md](reference-cache-types.md), including
**[Optional as cache value](reference-cache-types.md#optional-as-cache-value-no-row-without-endless-misses)**.

## Operational guidelines

- **`invalidate` / `invalidateAll`** at write boundaries for **routine** invalidation; use dedicated HTTP purge
  endpoints only as **exceptional** tooling.
- **Distributed:** Redis → Caffeine → **nexus**; large invalidations can swamp nexus and cause **miss storms**.
- **Redis-only:** cross-region limits (e.g. EU-only manual; workers for some multi-region paths)—see Notion.
- **Tests:** `cacheInvalidator.invalidateCacheWithUniquePrefix` vs `redisOnlyCacheInvalidator...` (e.g.
  `AdsTargetingDataFetcherTest`).
- **Admin purge** tooling: limited (Redis-only / wire parity / regions)—**supplements** routine
  **`invalidate` / `invalidateAll`** for exceptional cross-region / parity cases.

## Optional-valued caches and invalidate

When a cache stores **`Optional<T>`** (or similar) so “no row” is a **hit**, you must still **invalidate** when backing
data is created, updated, or deleted—otherwise callers keep a stale **`Optional.of`** or **`Optional.empty()`** until
TTL. Loader shape: [reference-cache-types.md — Optional as cache value](reference-cache-types.md#optional-as-cache-value-no-row-without-endless-misses).

`core/core-settings/src/main/kotlin/com/faire/settings/CoreSettingsProviderCache.kt`

```kotlin
override fun invalidateSetting(setting: SettingName) {
    bucketData.invalidate(setting)
    metricsClient.incrementCounter("SettingsCache.settingInvalidation")
}
```

## Config-based invalidation: `CACHE_NAME_SUFFIX_OVERRIDES` (cache renaming)

Renaming a cache's key namespace via config is a **safer alternative to a bulk `invalidateAll()`** when the
invalidation call itself is the expensive part (a large Redis scan/delete under load, or an admin action rate-limited
for that reason). Instead of actively purging entries, it starts the service reading/writing under a new key; old
entries are simply abandoned and expire via their normal TTL.

- **Mechanism:** `CacheNameSuffixOverrides.apply(cacheName)`
  (`core/core-cache/src/main/kotlin/com/faire/core/cache/CacheNameSuffixOverrides.kt`) looks up `cacheName` in the
  `CoreConfigKey.CACHE_NAME_SUFFIX_OVERRIDES` config var (a JSON `Map<String, String>`, default `"{}"`,
  `core/core-env/src/main/kotlin/com/faire/core/env/CoreConfigKey.kt`) and appends `_<suffix>` when present.
- **Applies to:** `RedisOnlyCacheProvider` (`RealRedisOnlyCacheProvider`, `DataSciencePersistedRedisOnlyCacheProvider`)
  and `CaffeineProvider.getWithRedisCaching` (`AbstractCaffeineProvider`) — i.e. anything with a Redis-backed layer.
  **Does not apply to `InMemoryCacheProvider`**—pure in-memory caches have no cross-instance keyspace to rename; use
  `invalidate`/`invalidateAll` for those.
- **Key must match exactly** the `cacheName` string passed at the cache's declaration site (the same string used in
  `getRedisLoadingCache`/`getWithRedisCaching`), e.g. `"ActiveCriteriaWithLinkedNodesProvider.activeLinkedCriteriaCache"`.
- **Where to set it:** the config var is set via k8s rollout from the `Faire/platform-configs` repo (see the comment
  in `CoreConfigKey.kt`), not this repo—there is no code change or deploy of this repo required, only a
  `platform-configs` change and the affected service's next rollout picking up the new env var.

  ```yaml
  CACHE_NAME_SUFFIX_OVERRIDES:
    ActiveCriteriaWithLinkedNodesProvider.activeLinkedCriteriaCache: "20260911"
    ActiveCriteriaWithLinkedNodesProvider.activeNavigationCriteriaToAllNodesCache: "20260911"
  ```

- **Tradeoff—this is not free of thundering-herd risk:** every read after the rename still misses under the new
  suffixed key at roughly the same time and refetches from origin together. It only removes the cost of the _active
  invalidation_ (the scan/delete), not the cost of the _next wave of cache misses_. For a cache with heavy concurrent
  read traffic, consider renaming one cache at a time rather than all affected caches in the same rollout, so the
  miss waves don't stack.

## Call-site examples

### Replicated user events → retailer cache

`retailers/src/main/kotlin/com/faire/retailers/events/UserEventConsumer.kt`

```kotlin
override fun updateEntities(events: Map<Token<USER>, UserEvent>) {
    // ...
    leanRetailerCache.invalidate(
        events.values.mapNotNull { it.retailerToken }.toSet(),
    )
}
```

### Integration test: `invalidateCacheWithUniquePrefix`

`search/src/integrationTest/kotlin/com/faire/search/ads/AdsTargetingDataFetcherTest.kt`

```kotlin
private fun invalidateTargetingCaches(retailerToken: Token<RETAILER>) {
    redisOnlyCacheInvalidator.invalidateCacheWithUniquePrefix("BrandsNotReorderedRecentlyByRetailerCache.cacheV2", retailerToken)
    redisOnlyCacheInvalidator.invalidateCacheWithUniquePrefix("AdsAcquiredRetailersCache.cache", retailerToken)
    redisOnlyCacheInvalidator.invalidateCacheWithUniquePrefix("AdsReorderTargetingBrandsFetcher.brandTokensCacheV2", retailerToken)
}
```
