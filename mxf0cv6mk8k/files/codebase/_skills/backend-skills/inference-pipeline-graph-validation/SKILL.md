---
name: inference-pipeline-graph-validation
description: >
  Add producer-graph-based validation to an inference candidate scoring model.
  Creates the graph stub, any missing producers (with tests), and wires up
  InferencePipelineRequestValidator so the producer graph output is compared
  against the existing hand-built request in shadow mode.
  Use this skill whenever someone asks to "add inference pipeline graph validation",
  "create a graph stub for [model]", "add producer validation for [model]",
  "wire up InferencePipelineRequestValidator", "create producers for [model]",
  or mentions adding validation to a scoring model's inference request.
  Also use when someone mentions migrating a scoring model to the producer graph
  pattern, even if they don't use the exact term "validation".
metadata:
  id: 1e5b0dcb-2c32-42ad-8343-26249f831447
  version: 1
  product_area: RANKING
---

# Inference Pipeline Graph Validation

This skill adds producer-graph-based validation to an existing inference
candidate scoring model. The producer graph builds the same
`InferencePipelineRequest` that the scoring model builds by hand, and
`InferencePipelineRequestValidator` compares them in shadow mode — logging
discrepancies as metrics without changing the request actually sent to
the inference service.

This is a stepping-stone: once the validator confirms the graph produces
identical results, a follow-up PR can switch to using the graph as the
source of truth.

## Input

The user provides the name of a **candidate scoring model** — for example,
`ConsolidatedRankerDLV0` or `BrandPageProductGridDeepLearningV1`.

## Workflow

### Step 1: Locate the scoring model and pipeline config

1. Find the class that calls the model's `Caller.createRequest(...)`. Start
   by looking in `search/src/main/kotlin/com/faire/inference/models/` for an
   `Inference*ScoringModel.kt` class. **Not all models live here** — some
   scoring models are in other modules (e.g., `backend-recommendations` for
   recommendation rankers). If you don't find it in `search/models/`, grep
   the codebase for usages of the generated Caller class:

   ```bash
   grep -r "ModelNameCaller.createRequest" --include="*.kt" search/ backend/
   ```

   This will find every place the request is built, whether it's in
   `search/models/`, `backend-recommendations/`, or elsewhere.

2. Find the corresponding pipeline YAML in
   `inference/inference-client/src/main/resources/pipelines/`.
   The YAML's `name` field corresponds to the model (e.g.,
   `name: "ConsolidatedRankerDLV0"` for the consolidated ranker).
3. Read the scoring model's `scoreCandidates()` (or equivalent scoring
   method) to understand how it currently builds the
   `InferencePipelineRequest`. Pay close attention to the
   `Caller.createRequest(...)` call and the `RequestItem` construction
   — these define every feature that needs a producer.

### Step 2: Enable graph stub generation

Add `generateGraphStub: true` to the pipeline YAML if not already present:

```yaml
name: "ModelName"
manifest: "model_manifest"
generateService: true
generateGraphStub: true # <-- add this
```

### Step 3: Run the code generator

Run the Bazel target that triggers `ProducersGeneratorCLI`:

```bash
bazel build //inference:generated_producers_srcs --config=remote_cache
```

This generates two things:

- **`*InferencePipelineRequestProducer.kt`** — assembles all feature values
  into an `InferencePipelineRequest`
- **`*InferencePipelineRequestGraphStub.kt`** — interface declaring all
  `@Dependency` annotations

Note: the `@JvmInline value class` wrapper types (e.g., `BrandToken`,
`IsNewBrand`) in `com.faire.inference.generated.callers.types` are generated
by the separate `inference_callers_generator` rule, not by
`ProducersGeneratorCLI`. They are rebuilt automatically when compiling
`//search/src/main/kotlin:search`.

Read the generated graph stub to get the full list of producer dependencies.

### Step 4: Identify missing producers

Compare each `@Dependency` in the generated graph stub against existing
producer classes in:

- `search/src/main/kotlin/com/faire/inference/producers/item/`
- `search/src/main/kotlin/com/faire/inference/producers/request/`

Any producer class referenced by `@Dependency` that doesn't exist yet
needs to be created.

### Step 5: Create missing producers

For each missing producer, determine whether it's an **item producer**
(per-product, returns `List<WrappedType>`) or a **request producer**
(per-request, returns a single `WrappedType`). The generated
`*InferencePipelineRequestProducer.kt` tells you: item-level features
appear as `List<Type>` parameters; request-level features appear as
scalar `Type` parameters.

Read `references/producer-patterns.md` for detailed patterns and examples
covering:

- Simple item producers (extract from `RankingProduct`)
- Item producers that need injected dependencies (e.g., `ActiveSearchBrandsCache`)
- Request producers extracting from `RankingSessionData`
- Request producers extracting from `QueryProcessResults`
- Request producers using `@CurrentProduct` / `@LastNux` qualifier annotations
- Request producers with complex logic (e.g., surface mapping, embedding futures)

**Determining the logic**: Look at the scoring model's existing
`Caller.createRequest(...)` call. Each parameter in that call corresponds
to a feature. Trace how the scoring model computes that value — the
producer must replicate the same logic.

For example, if the scoring model does:

```kotlin
val googleStoreType = rankingSessionData.retailerToken?.let {
    googleStoreTypeFetcher.getGoogleStoreType(it)
}
```

then `GoogleStoreTypeProducer` needs to inject `RetailerGoogleStoreTypeFetcher`
and replicate that same logic.

**Key annotations needed for any qualifier keys** (like `@CurrentProduct`):
If a producer parameter uses a `@Qualifier` annotation that doesn't exist yet,
create it in `search/src/main/kotlin/com/faire/inference/producers/keys/`:

```kotlin
package com.faire.inference.producers.keys

import jakarta.inject.Qualifier

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
internal annotation class CurrentProduct
```

### Step 6: Create tests for all new producers

Every new producer needs a corresponding test class. Read
`references/test-patterns.md` for the full test patterns covering:

- Item producer tests (with `RankingProduct.createForTests()` and mocked caches)
- Request producer tests (with mocked `RankingSessionData` / `QueryProcessResults`)
- Qualifier-based producer tests (nullable `@CurrentProduct` inputs)
- Edge cases: null handling, empty lists, missing cache entries

Tests go in:

- `search/src/test/kotlin/com/faire/inference/producers/item/`
- `search/src/test/kotlin/com/faire/inference/producers/request/`

### Step 7: Wire up validation in the scoring model

This step modifies the scoring model to inject the validator and graph,
then call the validator after the existing request is built.

**Note**: The class to modify is whichever class you found in Step 1
that calls `Caller.createRequest(...)`. This may be an
`InferenceCandidateScoringModel` subclass in `search/models/`, or it
could be a ranker in another module (e.g., `AbstractRanker` in
`backend-recommendations/`). The wiring pattern is the same either way.

#### 7a: Add constructor parameters

Add two new constructor parameters to the scoring model class:

```kotlin
private val inferencePipelineRequestValidator: InferencePipelineRequestValidator,
private val modelNameInferencePipelineRequestGraph: ModelNameInferencePipelineRequestGraph,
```

#### 7b: Update the Factory (if present)

Many scoring models use an inner `Factory` class for construction. If one
exists, add the same two parameters to the Factory's constructor and pass
them through to the model constructor.

#### 7c: Add the validation call

In `scoreCandidates()`, immediately after the existing
`Caller.createRequest(...)` call (which produces `request`), add:

```kotlin
inferencePipelineRequestValidator.validate(
    pipelineName = getName(),
    candidateScoringModelRequest = request,
) {
    modelNameInferencePipelineRequestGraph.produces(
        // Map local variables to the graph's produces() parameters.
        // Features in the `featuresWithoutProducers` set are passed
        // directly as wrapper types (e.g., RequestId(requestId)).
        // All other features are computed by producers from the
        // graph's input parameters (rankingProducts, rankingSessionData,
        // queryProcessResults, etc.).
    )
}
```

The key mapping is: the graph's `produces()` method accepts the **root
inputs** (the things producers need as raw data) plus the
`featuresWithoutProducers` values wrapped in their generated types.

Read `references/validation-wiring.md` for a concrete mapping example
from the ConsolidatedRankerDLV0 implementation.

### Step 8: Build and test

Use the Bazel targets corresponding to the module that owns the scoring
model. Most models live in `search/`, but some live in other modules
(e.g., `backend-recommendations/`). Replace `<module>` paths below with
the actual module.

```bash
# Compile the module containing the scoring model and new producers
# (for search-based models):
bazel build //search/src/main/kotlin:search --config=remote_cache

# Run inference unit tests (includes producer tests):
bazel test //search/src/test/kotlin/com/faire/inference:inference_test --config=remote_cache

# Lint changed files
./tools/hooks/pre-commit-or-push-hook.sh commit
```

If the scoring model lives outside `search/`, adjust the Bazel targets
to the corresponding module's `BUILD.bazel` paths.

## Important notes

- **Do not change the source of truth.** The existing `Caller.createRequest()`
  call remains the request sent to the inference service. The graph output
  is only used for validation comparison.
- **The validator runs asynchronously** on a separate executor. It does not
  block the scoring request.
- **The validator is gated by a setting.** The pipeline name must be added to
  `SearchSettings.INFERENCE_REQUEST_PRODUCER_VALIDATION_PIPELINES` for
  validation to actually run. This is done separately, not by this skill.
- **Reuse existing producers.** Many features are shared across models.
  Only create a new producer if one doesn't already exist for that feature.
- **Producer naming convention**: Feature name `brand_token` maps to
  `BrandTokenProducer`. The generated graph stub uses this convention.
