---
name: realtime-feature-scaffolder
description: >
  Scaffold all boilerplate code needed when adding a new real-time feature to the inference
  feature store. Use this skill whenever someone specifies an event and field for a real-time
  feature (e.g., "RetailerEvent event.country.iso3166alpha3.name.lowercase()"), mentions
  "real-time feature", "realtime feature", "real time feature scaffolding", "new entity type
  for feature store", "add scylla real-time features", or needs to set up event consumers,
  feature transformers, and entity feature registries for a new real-time feature entity. Also
  trigger when the user asks about how real-time features work or what code is needed for a
  new real-time entity type.
paths:
  - inference/src/main/kotlin/com/faire/inference/real_time_features/**
  - inference/src/main/kotlin/com/faire/inference/transformers/real_time/**
  - inference/src/main/resources/online_feature_registry_items.json
  - inference/inference-client/src/main/resources/online_*.json
  - inference/inference-generator-cli/**/SupportedRealtimeEntityTypes.kt
metadata:
  product_area: INFERENCE_SERVICE
  id: 7679e985-e5a7-4929-97ff-34b57c035e7c
  version: 6
---

# Real-Time Feature Scaffolder

This skill handles adding a new real-time feature to the inference feature store. The user
provides an **event class name** and a **field expression**, and this skill determines what
needs to happen:

- If the feature already exists in `online_feature_registry_items.json` and the entity type
  infrastructure is already set up → tell the user nothing is needed.
- If the feature doesn't exist in the JSON → generate a sample JSON entry the user can add to
  `inference/src/main/resources/online_feature_registry_items.json`.
- If the entity type is new (not in `SupportedRealtimeEntityTypes`) → scaffold all the
  infrastructure code (consumer, registry, transformer, settings, etc.).

## Input format

The user provides input in the format:

```text
<EventClassName> <field_expression_1> [field_expression_2] [field_expression_3] ...
```

The first token is always the event class name. Everything after it is one or more field
expressions, each starting with `event.`.

Examples:

- `RetailerEvent event.name event.country.iso3166alpha3.name.lowercase()` — two fields, one simple, one with transformation
- `RetailerEvent event.country.iso3166alpha3.name.lowercase()` — single field with custom transformation
- `RetailerEvent event.name` — single simple field
- `BrandEvent event.primaryCategory.name.lowercase() event.name event.basedInCountry.iso3166alpha3.name.lowercase()` — three fields on existing entity

Each field expression describes how to extract a feature value from the event object. Process
**every** field expression — generate a sample JSON entry for each one that doesn't already
exist in the registry.

## How the real-time feature system works

The real-time feature store has a three-layer architecture per entity type:

1. **Write path (Consumers)**: A `BatchEventConsumer` receives events from Kafka and delegates
   to the registry to persist features in ScyllaDB. A second consumer on the same stream,
   `Redis{Entity}EventConsumer` (extends `AbstractRedisEntityFeatureConsumer`), writes the same
   features to the Valkey real-time feature store through `RedisRealTimeFeatureWriter`. It is
   installed after the Scylla consumer so a Valkey slowdown can't delay the Scylla write, consumes
   only in the primary region, collapses each batch to the latest event per entity, and throws on
   Redis failures so the event framework retries it independently of the Scylla consumer.
2. **Storage (EntityFeatureRegistry)**: Extends `AbstractEntityFeatureRegistry<E>`. Handles
   feature extraction, evaluation, Scylla read/write, and rate limiting.
3. **Read path (Transformer)**: An `AbstractRealTimeEntityFeatureTransformer` reads features
   from ScyllaDB at inference time and injects them into DataFrames.

The JSON registry (`online_feature_registry_items.json`) defines which features exist and how
to extract them. The `entity_source_field` names the raw event field, and `custom_type`
(optional) references a transformation defined in `online_client_custom_types.json`.

## Step-by-step workflow

### Step 1: Parse the input

From the user's input `<EventClassName> <field_1> [field_2] ...`:

1. **Event class name**: The first token (e.g., `RetailerEvent`)
2. **Field expressions**: All remaining tokens that start with `event.`

From the event class name, derive the **entity type string** by lowercasing the first letter:
`RetailerEvent` → `retailerEvent`, `BrandEvent` → `brandEvent`.

For **each** field expression, parse it to identify:

- **The source field**: The first property after `event.` (e.g., `country` from
  `event.country.iso3166alpha3.name.lowercase()`)
- **The transformation** (if any): Everything after the source field
  (e.g., `.iso3166alpha3.name.lowercase()`)

Example: `RetailerEvent event.name event.country.iso3166alpha3.name.lowercase()` produces:

| Field expression                               | Source field | Transformation                    |
| ---------------------------------------------- | ------------ | --------------------------------- |
| `event.name`                                   | `name`       | (none)                            |
| `event.country.iso3166alpha3.name.lowercase()` | `country`    | `.iso3166alpha3.name.lowercase()` |

### Step 2: Check the JSON registry for each field

Read `online_feature_registry_items.json` at:

```text
inference/src/main/resources/online_feature_registry_items.json
```

Also read the custom types file to understand available transformations:

```text
inference/inference-client/src/main/resources/online_client_custom_types.json
```

For **each** field expression from Step 1, check whether any REAL_TIME entry already exists
with the same `entity_type` and `entity_source_field`.

**Important**: `entity_type` + `entity_source_field` is **not** a unique key — multiple
features can share the same source field with different `custom_type` values (e.g., multiple
`brandEvent` features sourced from `basedInCountry`). Therefore:

- **If a matching REAL_TIME entry exists**: Do **not** silently skip. Instead, ask the user
  what name to use for the new feature, since a different transformation/custom_type may be
  intended.
- **If two or more field expressions in the same request** share the same `entity_source_field`:
  Ask the user what name to use for each, since they will need distinct feature names.
- **If no matching entry exists**: Generate a sample JSON entry for this field.

The sample JSON entry follows this structure:

```json
{
  "array_length": 0,
  "data_type": "STRING",
  "description": "",
  "entity_description": "",
  "entity_identifier": [],
  "entity_identifier_type": "",
  "name": "{entity_type_prefix}_{source_field_snake_case}",
  "realtime_feature_spec": {
    "custom_type": "{CUSTOM_TYPE_OR_EMPTY}",
    "entity_source_field": "{source_field}",
    "entity_type": "{entityEvent}",
    "is_feature_identifier": false,
    "required_imports": []
  },
  "source": "REAL_TIME"
}
```

To determine the `custom_type` for each field:

- If the field expression has **no transformation** (e.g., `event.name`), leave `custom_type`
  as empty string `""` — the field will be used directly.
- If the field expression has a **transformation** (e.g., `.iso3166alpha3.name.lowercase()`),
  check `online_client_custom_types.json` for a matching `kotlin_conversion_expression`.
  Compare both exact matches and null-safe variants (with `?.` instead of `.`).

  - **If a match is found**: Use that `custom_type_name` in the registry entry.
  - **If no match is found**: The transformation needs a new custom type. Generate a sample
    JSON entry for `online_client_custom_types.json` following this structure:

    ```json
    {
      "custom_type_name": "{UPPER_SNAKE_CASE_NAME}",
      "entity_source_conversion": "",
      "kotlin_conversion_expression": "{nullable_transformation}",
      "qualified_kotlin_class_name": "{fully.qualified.ClassName}",
      "required_imports": []
    }
    ```

    Where `{nullable_transformation}` is the transformation with `?.` null-safe calls
    (e.g., `.iso3166alpha3.name.lowercase()` → `?.iso3166alpha3?.name?.lowercase()`).
    Present this to the user and instruct them to add it to
    `online_client_custom_types.json` **in addition to** the registry entry.

The feature `name` follows the pattern `{entityPrefix}_{fieldName}` in snake_case. For
example, `retailerEvent` + `country` → `retailer_country`, `retailerEvent` + `name` → `retailer_name`.

**Name collision check**: Before finalizing each feature name, search the entire
`online_feature_registry_items.json` for any existing entry with the same `name` — regardless
of its `source` (e.g., `ONLINE_CLIENT`, `OFFLINE`, etc.). If a collision is found:

- **Do not reuse or overwrite the existing name.** Changing the source of an existing feature
  (e.g., from `ONLINE_CLIENT` to `REAL_TIME`) would remove it from client input and break
  models that depend on the client-provided value.
- Instead, use a suffixed name: `{entityPrefix}_{fieldName}_rt`. For example, if
  `retailer_country` already exists as `ONLINE_CLIENT`, name the real-time feature
  `retailer_country_rt`.
- Inform the user about the collision and the renamed feature so they can plan model migration.

Present **all** sample JSON entries together to the user and tell them to add them to
`inference/src/main/resources/online_feature_registry_items.json`.

### Step 3: Check if infrastructure code is needed

Read `SupportedRealtimeEntityTypes.kt` at:

```text
inference/inference-generator-cli/src/main/kotlin/com/faire/inference/generator/SupportedRealtimeEntityTypes.kt
```

**If the entity type already exists** (e.g., `brandEvent`, `productEvent`, `taxonomyTypeEvent`):
Tell the user no infrastructure code changes are needed in this repo — just the JSON entry.
If you generated a sample JSON in Step 2, remind them to add it. Then stop.

**If the entity type is new**: Continue to Step 4 to scaffold the infrastructure.

### Step 4: Gather information for scaffolding

Search the codebase to find:

1. **Event class**: Grep for `class {EventClassName}` to find the fully qualified class.

   - If exactly one match → use it
   - If multiple matches → ask the user which one
   - If none → ask the user for the fully qualified class name

2. **TokenType**: Read the event class and look at its `token` field to find the `TokenType`
   (e.g., `override val token: Token<RETAILER>` → `TokenType.RETAILER`). If you can't
   determine it, ask the user.

3. **Identifier type**: Derive from the entity type string by removing "Event" suffix and
   lowercasing (e.g., `retailerEvent` → `retailer`).

4. **Token and version extraction**: Verify the event class has `token.id` and `version`
   fields. If not, ask the user how to extract them.

### Step 5: Add Bazel dependencies

The event class lives in its own module (e.g., `events/events-retailers` for
`RetailerEvent`, `events/events-brands` for `BrandEvent`). The `inference` target must
depend on it.

1. **Find the event target**: From the event class file path found in Step 4, find the
   nearest `BUILD.bazel` and its library target. For example, if the class is at
   `events/events-retailers/src/main/kotlin/com/faire/retailers/RetailerEvent.kt`, the
   target is `//events/events-retailers/src/main/kotlin:events_retailers`.

2. **Check if the dependency already exists**: Read `inference/src/main/kotlin/BUILD.bazel` and
   check whether the event target is already listed in `_INFERENCE_COMPILE_DEPS`.

3. **Add if missing**: If the event target is not already a dependency, add it to
   `_INFERENCE_COMPILE_DEPS` in `inference/src/main/kotlin/BUILD.bazel` in alphabetical order.
   For example:

   ```python
   "//events/events-retailers/src/main/kotlin:events_retailers",
   ```

### Step 6: Create the infrastructure files

Read `references/code-templates.md` for the exact templates. Create/modify these files:

#### New files to create

| #   | File                                 | Location                                                                     |
| --- | ------------------------------------ | ---------------------------------------------------------------------------- |
| 1   | `{Entity}EventConsumer.kt`           | `inference/src/main/kotlin/com/faire/inference/real_time_features/consumer/` |
| 2   | `Redis{Entity}EventConsumer.kt`      | `inference/src/main/kotlin/com/faire/inference/real_time_features/consumer/` |
| 3   | `{Entity}EntityFeatureRegistry.kt`   | `inference/src/main/kotlin/com/faire/inference/real_time_features/store/`    |
| 4   | `{Entity}EventFeatureTransformer.kt` | `inference/src/main/kotlin/com/faire/inference/transformers/real_time/`      |

#### Existing files to modify

| #   | File                                                 | Change                                                      |
| --- | ---------------------------------------------------- | ----------------------------------------------------------- |
| 5   | `inference/src/main/kotlin/BUILD.bazel`              | Add event module dependency (if missing)                    |
| 6   | `SupportedRealtimeEntityTypes.kt`                    | Add entity type mapping                                     |
| 7   | `InferenceEventConsumerModule.kt`                    | Register both consumers, the Redis one after the Scylla one |
| 8   | `RealTimeFeatureStoreSettings.kt`                    | Add Scylla read/write and Redis write enable settings       |
| 9   | `RealTimeFeatureStoreSettingsConfigurationModule.kt` | Add setting values                                          |
| 10  | `RateLimitConfiguration.kt`                          | Add rate limit entry                                        |

### Step 7: Naming conventions

Follow these naming patterns exactly (using "Retailer" as an example for `retailerEvent`):

| Aspect               | Pattern                               | Example                                |
| -------------------- | ------------------------------------- | -------------------------------------- |
| Entity type string   | `camelCaseEvent`                      | `retailerEvent`                        |
| Consumer class       | `{Entity}EventConsumer`               | `RetailerEventConsumer`                |
| Redis consumer class | `Redis{Entity}EventConsumer`          | `RedisRetailerEventConsumer`           |
| Registry class       | `{Entity}EntityFeatureRegistry`       | `RetailerEntityFeatureRegistry`        |
| Transformer class    | `{Entity}EventFeatureTransformer`     | `RetailerEventFeatureTransformer`      |
| Identifier type      | lowercase entity name                 | `retailer`                             |
| Scylla primary ID    | `scylla_{snake_case}_features_write`  | `scylla_retailer_features_write`       |
| Rate limit config    | `SCYLLA_{UPPER}_FEATURE_STORE_WRITES` | `SCYLLA_RETAILER_FEATURE_STORE_WRITES` |
| Read setting         | `ENABLE_SCYLLA_{UPPER}_FEATURE_READ`  | `ENABLE_SCYLLA_RETAILER_FEATURE_READ`  |
| Write setting        | `ENABLE_SCYLLA_{UPPER}_FEATURE_WRITE` | `ENABLE_SCYLLA_RETAILER_FEATURE_WRITE` |
| Redis write setting  | `ENABLE_REDIS_{UPPER}_FEATURE_WRITE`  | `ENABLE_REDIS_RETAILER_FEATURE_WRITE`  |
| Token type           | `TokenType.{UPPER}`                   | `TokenType.RETAILER`                   |

The Redis consumer's derived event consumer ID (`redis-{kebab-case}`, e.g. `redis-retailer`) must
fit the 30-character consumer ID limit; a longer derived ID is dropped, so the consumer gets no
per-consumer retry queue.

For multi-word entity names like `taxonomyType`, the snake_case form is `taxonomy_type` and
the UPPER form is `TAXONOMY_TYPE`.

### Step 8: Validate

After creating all files:

1. Run compilation: `bazel build //inference/...` (see run-bazel)
2. Run detekt: `bazel build //inference/...` (see run-bazel; detekt lint targets run via bazel
   build)
3. Fix any issues that arise

### Step 9: Summary

Present a summary of all changes:

- The sample JSON entry to add (if the feature wasn't in the registry)
- List of files created and modified (if infrastructure was scaffolded)
- Remind the user about backfill needs for historical data
- Note any manual steps still needed
