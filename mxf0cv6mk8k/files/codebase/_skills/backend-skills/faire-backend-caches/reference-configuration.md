# Faire backend caches — configuration

Illustrative **Kotlin** for TTL, loaders, encoders, and serializers is grouped by cache API in
[reference-cache-types.md](reference-cache-types.md) (Redis-only, distributed, in-memory, WireCache).

## Loading vs non-loading

- **Loading (preferred):** loader on miss; e.g. `RetailerPurchasedProductDetailsCache`-style patterns.
- **Non-loading (`getRedisCache`):** explicit set/get; often async. Prefer converting to loading
  (`getRedisLoadingCache`) when the caller always needs a value on read and the loader is deterministic. In PR
  review, flag an existing non-loading cache as a suggestion, not a blocker — but ask why loading isn't suitable if
  the PR adds a **new** non-loading cache. Acceptable reasons: the value is written on one path (e.g. an async job)
  and read on an unrelated path, so there's no single call site to attach a loader to; or the caller can't always
  supply the inputs a loader would need at read time. If neither applies, suggest **`getRedisLoadingCache`** (see
  **Default pattern** in [SKILL.md](SKILL.md)).

## Warmup

Warmup reduces cold start; **still** keep a loading path for eviction/TTL/manual invalidation. Example: **Warmup
(`MustFinishCacheWarmer`)** under **Distributed** in [reference-cache-types.md](reference-cache-types.md).

## TTL

Set expiry from staleness tolerance (minutes–hours typical; longer for slow-changing hot data). Examples: **TTL:
minutes vs hours** under **RedisOnlyCache** in [reference-cache-types.md](reference-cache-types.md).

## `refreshAfter` (Caffeine)

For new caches, **prefer** **TTL** plus an explicit **loading** path; **`refreshAfter`** is hard to operate at scale.
Examples: **Distributed** section (**GoogleStoreTypeSuggestions**, **FaireCategoryTreeProvider**) in
[reference-cache-types.md](reference-cache-types.md).

## Eviction (Redis)

**Use** **TTL** as the correctness lever for staleness; **treat** Redis LRU as a cost and capacity signal, not the
source of truth.

## Key size

Redis key **≤ 1024 bytes** including cache name (see
[Redis keyspace](https://redis.io/docs/latest/develop/using-commands/keyspace/)).

## Serialization

- **V2 / faster paths:** **Critical rules** in **SKILL.md** default **V2** for new Redis-only caches; **not** backwards
  compatible with existing serialized blobs—use a **new cache name** when changing. **Distributed:**
  `fasterGsonSerializationFactory` where appropriate (same spirit as V2).
- Prefer **protos**, **shallow** object graphs, and **simple** data classes; add an **encoder** (e.g. LZ4) for large
  payloads (CPU vs size).

Examples: **encoder** and **serializer factory** under **RedisOnlyCache** in [reference-cache-types.md](reference-cache-types.md).

## `CaffeineProvider` batch loading

New code should use **real batch** loaders. `CaffeineProvider.toBatchFunction` exists but is **deprecated** for
new implementations—prefer native `(Set<K>) -> Map<K, V>` batching.
