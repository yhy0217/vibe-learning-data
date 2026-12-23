# Code Templates for Real-Time Feature Entity Types

These are the exact templates to use when scaffolding a new real-time feature entity type.
Replace placeholders as follows:

- `{Entity}` — PascalCase entity name (e.g., `Retailer`, `TaxonomyType`)
- `{entityEvent}` — camelCase entity type string from JSON (e.g., `retailerEvent`)
- `{entity}` — lowercase identifier type (e.g., `retailer`, `taxonomy`)
- `{ENTITY}` — UPPER_SNAKE_CASE (e.g., `RETAILER`, `TAXONOMY_TYPE`)
- `{entity_snake}` — snake_case (e.g., `retailer`, `taxonomy_type`)
- `{entity_kebab}` — kebab-case (e.g., `retailer`, `taxonomy-type`)
- `{EventClass}` — Simple class name of the event (e.g., `RetailerEvent`)
- `{event.package}` — Package of the event class (e.g., `com.faire.retailers`)
- `{TokenType.ENUM}` — TokenType enum value (e.g., `TokenType.RETAILER`)

---

## Template 1: Event Consumer

**File**: `inference/src/main/kotlin/com/faire/inference/real_time_features/consumer/{Entity}EventConsumer.kt`

```kotlin
package com.faire.inference.real_time_features.consumer

import {event.package}.{EventClass}
import com.faire.core.event.BatchEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.inference.real_time_features.store.{Entity}EntityFeatureRegistry
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.INFERENCE_SERVICE)
@Singleton
internal class {Entity}EventConsumer @Inject constructor(
    private val {entity}EntityFeatureRegistry: {Entity}EntityFeatureRegistry,
) : BatchEventConsumer<{EventClass}> {

    override fun consumeBatch(events: List<{EventClass}>) {
        {entity}EntityFeatureRegistry.save(events)
    }
}
```

**Key points:**

- The property name is the camelCase form of the registry class (e.g., `brandEntityFeatureRegistry`)
- Uses `@TagProductArea(ProductArea.INFERENCE_SERVICE)` — always use INFERENCE_SERVICE for all new real-time feature classes
- Uses `@Singleton` and `@Inject` from `jakarta.inject`
- Class is `internal`

---

## Template 2: Redis Event Consumer

**File**: `inference/src/main/kotlin/com/faire/inference/real_time_features/consumer/Redis{Entity}EventConsumer.kt`

```kotlin
package com.faire.inference.real_time_features.consumer

import {event.package}.{EventClass}
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.inference.real_time_features.store.{Entity}EntityFeatureRegistry
import com.faire.inference.real_time_features.store.RealTimeFeatureStoreSettings
import com.faire.inference.real_time_features.store.redis.RedisRealTimeFeatureWriter
import com.faire.settings.Settings
import com.faire.settings.definitions.ServiceSetting
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.INFERENCE_SERVICE)
@Singleton
internal class Redis{Entity}EventConsumer @Inject constructor(
    {entity}EntityFeatureRegistry: {Entity}EntityFeatureRegistry,
    writer: RedisRealTimeFeatureWriter,
    settings: Settings,
) : AbstractRedisEntityFeatureConsumer<{EventClass}>({entity}EntityFeatureRegistry, writer, settings) {
    override val writeEnabledSetting: ServiceSetting<Boolean> = RealTimeFeatureStoreSettings.ENABLE_REDIS_{ENTITY}_FEATURE_WRITE
}
```

**Key points:**

- `AbstractRedisEntityFeatureConsumer` collapses each batch to the latest event per entity, skips the
  write when `ENABLE_REDIS_{ENTITY}_FEATURE_WRITE` is off, and lets Redis failures throw so the event
  framework retries this consumer on its own
- The base class carries `@DefaultMultiRegionStrategy(CONSUME_IN_PRIMARY_REGION)`, so the consumer only
  writes from the primary region; do not override it
- `@TagProductArea` is not inherited: put it on the concrete class, matching the Scylla consumer
- The derived consumer ID `redis-{entity_kebab}` must fit the 30-character consumer ID limit

---

## Template 3: Entity Feature Registry

**File**: `inference/src/main/kotlin/com/faire/inference/real_time_features/store/{Entity}EntityFeatureRegistry.kt`

```kotlin
package com.faire.inference.real_time_features.store

import {event.package}.{EventClass}
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.inference.generated.realtime.RealtimeFeatureEvaluator
import com.faire.inference.real_time_features.RealTimeEnumFeatures
import com.faire.ratelimit.RateLimitConfiguration
import com.faire.ratelimit.RateLimiterFactory
import com.faire.settings.Settings
import com.faire.settings.definitions.ServiceSetting
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class {Entity}EntityFeatureRegistry @Inject constructor(
    factory: RealTimeFeatureDataProvider.Factory,
    registry: RealtimeFeatureRegistry,
    evaluator: RealtimeFeatureEvaluator,
    settings: Settings,
    rateLimiterFactory: RateLimiterFactory,
    rateLimiterHelper: ScyllaFeatureStoreRateLimiterHelper,
) : AbstractEntityFeatureRegistry<{EventClass}>(factory, registry, evaluator, settings, rateLimiterFactory, rateLimiterHelper) {

    override val entityType = "{entityEvent}"
    override val identifierType = "{entity}"
    override val primaryIdentifier = "scylla_{entity_snake}_features_write"
    override val rateLimitConfiguration = RateLimitConfiguration.SCYLLA_{ENTITY}_FEATURE_STORE_WRITES
    override val writeEnabledSetting: ServiceSetting<Boolean> = RealTimeFeatureStoreSettings.ENABLE_SCYLLA_{ENTITY}_FEATURE_WRITE
    override val readEnabledSetting: ServiceSetting<Boolean> = RealTimeFeatureStoreSettings.ENABLE_SCYLLA_{ENTITY}_FEATURE_READ

    override fun extractTokenId(event: {EventClass}): String = event.token.id
    override fun extractVersion(event: {EventClass}): Long = event.version

    fun find({entity}Tokens: Collection<Token<{TokenType.ENUM}>>): RealTimeEnumFeatures = findByIds({entity}Tokens.map { it.id })
}
```

**Key points:**

- Constructor params are always the same 6 params in the same order
- The `find()` method parameter name is `{entity}Tokens` (e.g., `brandTokens`, `productTokens`)
- `extractTokenId` and `extractVersion` usually access `event.token.id` and `event.version` —
  verify these fields exist on the event class before using

---

## Template 4: Event Feature Transformer

**File**: `inference/src/main/kotlin/com/faire/inference/transformers/real_time/{Entity}EventFeatureTransformer.kt`

```kotlin
package com.faire.inference.transformers.real_time

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.isValidTokenOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.inference.dataframes.Column
import com.faire.inference.dataframes.NamedColumn
import com.faire.inference.real_time_features.RealTimeEnumFeatures
import com.faire.inference.real_time_features.store.{Entity}EntityFeatureRegistry
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.INFERENCE_SERVICE)
internal class {Entity}EventFeatureTransformer(
    tokenColumn: NamedColumn<*>,
    outputColumns: Set<Column<*>>,
    private val {entity}EntityFeatureRegistry: {Entity}EntityFeatureRegistry,
) : AbstractRealTimeEntityFeatureTransformer(tokenColumn, outputColumns) {

    override fun isValidToken(value: String): Boolean = value.isValidTokenOf({TokenType.ENUM})

    override fun findFeatures(tokenIds: Collection<String>): RealTimeEnumFeatures {
        return {entity}EntityFeatureRegistry.find(tokenIds.map { Token.of(it, {TokenType.ENUM}) })
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val {entity}EntityFeatureRegistry: {Entity}EntityFeatureRegistry,
    ) {
        fun create(outputColumns: Set<Column<*>>, tokenColumn: NamedColumn<*>): {Entity}EventFeatureTransformer {
            return {Entity}EventFeatureTransformer(tokenColumn, outputColumns, {entity}EntityFeatureRegistry)
        }
    }
}
```

**Key points:**

- Uses `@TagProductArea(ProductArea.INFERENCE_SERVICE)` — always use INFERENCE_SERVICE for all new real-time feature classes
- Has nested `internal Factory` class that is `@Singleton` with `@Inject constructor`
- Factory.create returns the transformer type directly

---

## Template 5: Bazel dependency for event module

**File**: `inference/src/main/kotlin/BUILD.bazel`

The event class lives in its own module. The `inference` target must depend on it so
the new consumer and registry can import the event class.

1. Find the Bazel target from the event class file path. For example:

   - `events/events-retailers/src/.../RetailerEvent.kt` → `//events/events-retailers/src/main/kotlin:events_retailers`
   - `events/events-brands/src/.../BrandEvent.kt` → `//events/events-brands/src/main/kotlin:events_brands`
   - `catalogs/src/.../ProductEvent.kt` → `//catalogs/src/main/kotlin/com/faire/catalogs/client/events:catalogs_client_events`

2. Check if the dependency is already listed in `_INFERENCE_COMPILE_DEPS` in
   `inference/src/main/kotlin/BUILD.bazel`.

3. If missing, add it to `_INFERENCE_COMPILE_DEPS` in alphabetical order:

```python
"//{event_module_path}/src/main/kotlin:{event_target}",
```

For example:

```python
"//events/events-retailers/src/main/kotlin:events_retailers",
```

---

## Template 6: SupportedRealtimeEntityTypes entry

**File**: `inference/inference-generator-cli/src/main/kotlin/com/faire/inference/generator/SupportedRealtimeEntityTypes.kt`

Add to the `entityTypes` map:

```kotlin
"{entityEvent}" to ClassName("{event.package}", "{EventClass}"),
```

---

## Template 7: InferenceEventConsumerModule registration

**File**: `inference/src/main/kotlin/com/faire/inference/InferenceEventConsumerModule.kt`

Add imports:

```kotlin
import com.faire.inference.real_time_features.consumer.{Entity}EventConsumer
import com.faire.inference.real_time_features.consumer.Redis{Entity}EventConsumer
```

Add in `configure()` alongside the existing real-time consumer registrations. Install the Redis
consumer after the Scylla consumers: consumers on a stream run sequentially in install order, so this
keeps a Valkey slowdown from delaying the Scylla write.

```kotlin
install(BatchEventConsumerModule.create<{Entity}EventConsumer>())
install(BatchEventConsumerModule.create<Redis{Entity}EventConsumer>())
```

---

## Template 8: RealTimeFeatureStoreSettings

**File**: `inference/inference-settings/src/main/kotlin/com/faire/inference/real_time_features/store/RealTimeFeatureStoreSettings.kt`

Add three settings (place the Scylla settings after the existing Scylla entity type settings and the
Redis write setting after the existing `ENABLE_REDIS_*_FEATURE_WRITE` settings, before any non-entity
settings):

```kotlin
val ENABLE_SCYLLA_{ENTITY}_FEATURE_READ: ServiceSetting<Boolean> by serviceConfiguration(
    docs = "Flag to enable or disable the Scylla read for {entity_snake} feature.",
    defaultValue = true,
    defaultTestValue = true,
)

val ENABLE_SCYLLA_{ENTITY}_FEATURE_WRITE: ServiceSetting<Boolean> by serviceConfiguration(
    docs = "Flag to enable or disable the Scylla write for {entity_snake} feature.",
    defaultValue = true,
    defaultTestValue = true,
)

val ENABLE_REDIS_{ENTITY}_FEATURE_WRITE: ServiceSetting<Boolean> by serviceConfiguration(
    docs = "Flag to enable or disable the Redis write for {entity_snake} feature.",
    defaultValue = false,
    defaultTestValue = true,
)
```

---

## Template 9: RealTimeFeatureStoreSettingsConfigurationModule

**File**: `inference/inference-settings/src/settingsValues/kotlin/com/faire/inference/real_time_features/store/RealTimeFeatureStoreSettingsConfigurationModule.kt`

Add in `configureValues()`:

```kotlin
setting(RealTimeFeatureStoreSettings.ENABLE_SCYLLA_{ENTITY}_FEATURE_READ) {
    productionAndStaging {
        singleValue { true }
    }
}

setting(RealTimeFeatureStoreSettings.ENABLE_SCYLLA_{ENTITY}_FEATURE_WRITE) {
    productionAndStaging {
        singleValue { true }
    }
}

setting(RealTimeFeatureStoreSettings.ENABLE_REDIS_{ENTITY}_FEATURE_WRITE) {
    productionAndStaging {
        singleValue { false }
    }
}
```

Leave the Redis write off until the Redis rollout for the new entity is planned.

---

## Template 10: RateLimitConfiguration

**File**: `core/core-ratelimiter/core-ratelimiter-api/src/main/kotlin/com/faire/ratelimit/RateLimitConfiguration.kt`

Add a new enum entry near the existing Scylla feature store entries:

```kotlin
/** Scylla {Entity} Feature Store write rate limiting - 20 writes per second */
SCYLLA_{ENTITY}_FEATURE_STORE_WRITES(
    allowedCount = 20,
    allowedSecondaryIdentifierCount = null,
    time = 1,
    timeUnit = TimeUnit.SECONDS,
    stagingOrPrereleasePolicy = NO_EXTRA_CREDITS,
    type = GLOBAL_REDIS,
),
```
