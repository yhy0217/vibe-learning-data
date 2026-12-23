---
name: faire-backend-caches
description: >
  Guides backend cache design and implementation: RedisOnlyCache, getRedisLoadingCache, RedisOnlyCacheProvider,
  DistributedRedisBackedCache, CaffeineProvider.getWithRedisCaching, WireCache, InMemoryCacheProvider, cache TTL,
  nexus invalidation, large payloads, Datadog, RegionalCaffeineBackedDataProvider. Triggers:
  "Redis cache", "redisOnlyCache", "caffeine cache", "wire cache", "cache miss", "cache invalidation",
  "MGET", "nexus invalidation", "CACHE_NAME_SUFFIX_OVERRIDES", "rename the cache", "cache renaming", or reviewing
  serialization/V2 for an application cache. Not for build/CI caches (Gradle remote cache, Bazel remote_cache,
  pipeline artifact caching)—see Boundaries.
paths:
  - "**"
metadata:
  id: d45e2227-39dc-4a04-af16-8e589a21a1c2
  version: 2
  product_area: CACHING
---

# Faire backend caches

**See also (for humans):** [Caches (Notion)](https://www.notion.so/faire/Caches-2cf2efb5c25a80f494b0cee0b3f1d8ee)
has broader background and diagrams. This skill is the one to follow for implementation and review; if it and
Notion disagree, keep this skill accurate to the code and flag the Notion page for a human to update separately.

## When to use

- **Implementing** a new cache or **changing** an existing one (type, TTL, keys, serialization,
  invalidation).
- **Choosing** among cache types—[reference-cache-types.md](reference-cache-types.md).
- **Reviewing** a PR that adds or modifies caches, or **debugging** Redis/cache incidents (miss storms,
  nexus, sizing).

## Critical rules (always apply)

- **Default** new caches: **loading** **`RedisOnlyCache`** via **`redisOnlyCacheProvider.getRedisLoadingCache`**, with
  **`CacheSerializationPerformance.V2`** for new Redis-only entries unless compatibility is documented (see
  [reference-configuration.md](reference-configuration.md#serialization)).
- **Batch loaders** must return a value for **every** requested key (no silent drops). When the backing read can be
  **absent** for a key, **wrapping** that absence (e.g. `Optional`, or a value type with a nullable inner field) is
  the **expected** pattern so the map still has one entry per key.
- **New** regional / S3-backed data providers: **subclass** **`DynamoBackedDataProvider`** instead of
  **`RegionalCaffeineBackedDataProvider`** (deprecated; full rationale in [reference-cache-types.md](reference-cache-types.md)).
- **Application caches:** implement with **`redisOnlyCacheProvider`**, **`CaffeineProvider`**, **`InMemoryCacheProvider`**, and
  related supported APIs. **If** the task seems to call for **direct Redis** or an ad-hoc **`HashMap`** “cache” (anything
  beyond trivial **static** reference data like postal codes), **stop and ask the caller** for feedback on how to
  proceed, and **suggest** they **check with `#backend-caching`** for the right pattern before you build it.
- **Prefer** **query/index** work and a **bounded** read path first; add a cache only when the uncached path is already
  acceptable and caching still wins on measurement (documented uncached p99 latency or DB load, e.g. from Datadog
  APM, plus a hit-rate projection that justifies the added complexity—ask the caller for these before proceeding if
  neither is available).
- Use short **`cacheName`**.
- If you change the **cached value** in a way that is **not** readable by older code (or old Redis blobs are **not**
  valid for the new type/serializer—e.g. new fields, different proto, **V2** vs legacy serialization), **pick a new
  `cacheName`**. Reusing the same name would mix incompatible bytes under one keyspace and break mixed-version deploys;
  a new name starts fresh entries for the new shape.

## Boundaries (not in scope)

- **Build / CI caches** (Gradle remote cache, Bazel `remote_cache`, pipeline artifacts)—not application caches.
- **Arbitrary S3** blobs as a product “cache” unless the PR is explicitly **S3-backed caching**—then **prefer**
  **`DynamoBackedDataProvider`** over **`RegionalCaffeineBackedDataProvider`** (see [reference-cache-types.md](reference-cache-types.md)).
- **DynamoDB WireCache** implementation details—use this skill for **when to use WireCache** and compatibility; deep
  Dynamo tuning lives with caching platform owners.
- **Pure database tuning** with no cache API change—use **`kotlin-queries`** and schema work first.

## Related skills

- **`/kotlin-testing`** — invalidating caches in tests (`TestCacheInvalidator`, prefixes).
- **`/kotlin-queries`** — batching and DB access inside loaders.
- **`/backwards-compat-review`** — persisted protos, Wire payloads, long-lived cached entries.

---

## Default pattern (example)

Typical **`getRedisLoadingCache`** shape (matches **Critical rules**; add imports for `TypeLiteral`, `Duration`, etc.):

```kotlin
private val exampleCache = redisOnlyCacheProvider.getRedisLoadingCache(
    cacheName = "ClassName.exampleCache",
    expireAfter = Duration.ofMinutes(30L),
    valueTypeLiteral = object : TypeLiteral<Set<ExampleCacheValue>>() {},
    loader = ::loadExampleCache,
    cacheSerializationPerformance = CacheSerializationPerformance.V2,
)

private fun loadExampleCache(
    cacheKeys: Set<ExampleCacheKey>,
): Map<ExampleCacheKey, Set<ExampleCacheValue>> {
    // one entry per key; wrap absent logical results (Critical rules)
}
```

- Redis: **cache name + key** → Redis key; values **serialized**; **action-scoped** layer—reads typically **once per
  request/action** on the hot path.

---

## Before adding any cache

Expands **Critical rules**: **start** from direct reads and **measure**; **add** a cache only when post–query/index
numbers show a clear win.

Caches **hurt** performance when:

- Key space is too large (too many distinct values).
- Data changes faster than a reasonable TTL.
- Data is rarely hit before invalidation/expiry.
- The underlying read is as fast as cache + deserialize.

---

## Cache types (when to use what)

Redis-only vs distributed (Caffeine+Redis) vs in-memory vs WireCache vs action-scoped, **deprecated**
**`RegionalCaffeineBackedDataProvider`**, and **code snippets**: [reference-cache-types.md](reference-cache-types.md).

---

## Configuration

Loading vs non-loading, warmup, TTL, **`refreshAfter`**, Redis eviction vs LRU, key size, serialization (V2, encoders,
distributed serializers), and **Caffeine** batch loading: [reference-configuration.md](reference-configuration.md)
(cross-links **snippets** in [reference-cache-types.md](reference-cache-types.md)).

---

## Invalidation

Guidelines, **`Optional`**-valued caches + **`invalidate`**, config-based renaming via
**`CACHE_NAME_SUFFIX_OVERRIDES`** (a safer alternative when the bulk invalidation call itself is the expensive part),
and call-site examples: [reference-invalidation.md](reference-invalidation.md).

---

## Monitoring

[reference-monitoring.md](reference-monitoring.md)

---

## Code entry points

- `core/core-cache/core-cache-api/.../RedisOnlyCacheProvider.kt`
- `core/core-cache/core-cache-api/.../CaffeineProvider.kt`
- `core/core-cache/core-cache-api/.../InMemoryCacheProvider.kt`
- `core/core-cache/.../RealRedisOnlyCacheProvider.kt`
- `core/core-cache/core-cache-api/.../CacheSerializationPerformance.kt`
- `core/core-dataprovider/.../RegionalCaffeineBackedDataProvider.kt` (deprecated)
- `core/core-cache/.../CacheNameSuffixOverrides.kt`, `core/core-env/.../CoreConfigKey.kt` (`CACHE_NAME_SUFFIX_OVERRIDES`)
