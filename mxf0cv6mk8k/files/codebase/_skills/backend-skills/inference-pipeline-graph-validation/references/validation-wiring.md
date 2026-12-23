# Validation Wiring Reference

This reference shows exactly how to wire up
`InferencePipelineRequestValidator` in a scoring model, using the
ConsolidatedRankerDLV0 implementation as a concrete example.

**Note**: Not all scoring models extend `InferenceCandidateScoringModel`
or live in `search/models/`. Some models (e.g., ConsolidatedRankerV1)
live in other modules like `backend-recommendations/` and extend
different base classes (e.g., `AbstractRanker`). The wiring pattern is
the same regardless — add the validator and graph to the constructor,
then call `validate()` after the request is built.

## Table of Contents

1. [Constructor changes](#constructor-changes)
2. [Factory changes](#factory-changes)
3. [The validation call](#the-validation-call)
4. [Mapping parameters to graph.produces()](#mapping-parameters-to-graphproduces)
5. [Features without producers](#features-without-producers)

---

## Constructor changes

Add two parameters to the scoring model's primary constructor:

```kotlin
internal class InferenceConsolidatedRankerDeepLearningV0ScoringModel<...>(
    // ... existing parameters ...
    private val googleStoreTypeFetcher: RetailerGoogleStoreTypeFetcher,
    // Add these two:
    private val inferencePipelineRequestValidator: InferencePipelineRequestValidator,
    private val consolidatedRankerDLV0InferencePipelineRequestGraph: ConsolidatedRankerDLV0InferencePipelineRequestGraph,
) : InferenceCandidateScoringModel<RankingProduct>()
```

Required imports:

```kotlin
import com.faire.inference.InferencePipelineRequestValidator
import com.faire.inference.producers.graphs.ConsolidatedRankerDLV0InferencePipelineRequestGraph
```

Also import all wrapper types needed for the `produces()` call:

```kotlin
import com.faire.inference.generated.callers.types.DisableFeatureLogging
import com.faire.inference.generated.callers.types.FeatureNamesToNotLog
import com.faire.inference.generated.callers.types.FinalModelFeaturesToNotCompute
import com.faire.inference.generated.callers.types.IdentifierType
import com.faire.inference.generated.callers.types.InferenceMode
import com.faire.inference.generated.callers.types.IsLoggedInMetricLabel
import com.faire.inference.generated.callers.types.RequestId
import com.faire.inference.generated.callers.types.Source
import com.faire.inference.generated.callers.types.SurfaceMetricLabel
import com.faire.inference.generated.callers.types.SurfaceName
```

---

## Factory changes

If the scoring model has a `Factory` class (most do), add the same two
parameters to the Factory's `@Inject` constructor, and pass them through:

```kotlin
@Singleton
class Factory @Inject internal constructor(
    // ... existing parameters ...
    private val clock: Clock,
    private val taxonomyTypeCategoryNameFetcher: TaxonomyTypeCategoryNameFetcher,
    private val googleStoreTypeFetcher: RetailerGoogleStoreTypeFetcher,
    // Add these two:
    private val inferencePipelineRequestValidator: InferencePipelineRequestValidator,
    private val consolidatedRankerDLV0InferencePipelineRequestGraph: ConsolidatedRankerDLV0InferencePipelineRequestGraph,
) {
    fun <...> create(...): InferenceCandidateScoringModel<RankingProduct> {
        return InferenceConsolidatedRankerDeepLearningV0ScoringModel(
            // ... existing parameters ...
            googleStoreTypeFetcher = googleStoreTypeFetcher,
            // Pass them through:
            inferencePipelineRequestValidator = inferencePipelineRequestValidator,
            consolidatedRankerDLV0InferencePipelineRequestGraph = consolidatedRankerDLV0InferencePipelineRequestGraph,
        )
    }
}
```

---

## The validation call

Place the validation call immediately **after** the existing
`Caller.createRequest(...)` call and **before** the
`inferencePipelineServiceClient` call:

```kotlin
override fun scoreCandidates(candidates: List<RankingProduct>): List<ModelCandidateScore> {
    // ... existing setup code ...

    // Existing request building (unchanged)
    val request = ConsolidatedRankerDLV0Caller.createRequest(
        // ... all existing parameters ...
    )

    // NEW: Validation — compare hand-built request against graph output
    inferencePipelineRequestValidator.validate(
        pipelineName = getName(),
        candidateScoringModelRequest = request,
    ) {
        consolidatedRankerDLV0InferencePipelineRequestGraph.produces(
            // ... parameters mapped from local variables ...
        )
    }

    // Existing inference call (unchanged)
    val response = inferencePipelineServiceClient.ConsolidatedRankerDLV0()
        .safeExecute(request) { _, e -> throw e }

    return createdModelCandidateScoresFromInferenceResponse(candidates, response, modelType)
}
```

---

## Mapping parameters to graph.produces()

The graph's `produces()` method signature is generated from all producer
inputs. You need to map each parameter from the scoring model's local
variables.

### ConsolidatedRankerDLV0 concrete example

```kotlin
consolidatedRankerDLV0InferencePipelineRequestGraph.produces(
    // Root data inputs — producers read from these
    currentProduct = (context.getFeaturesContext() as? CurrentProductContext)?.currentProduct,
    rankingSessionData = rankingSessionData,
    rankingCategory = context.getFeaturesContext().category,
    queryProcessResults = context.getFeaturesContext().queryProcessResults,
    lastNuxProduct = lastNuxProduct,
    lastNuxQueryProcessResults = context.getNUXFeaturesContext()?.queryProcessResults,
    rankingProducts = candidates,

    // Features without producers — wrapped in generated types
    disableFeatureLogging = DisableFeatureLogging(null),
    featureNamesToNotLog = FeatureNamesToNotLog(null),
    finalModelFeaturesToNotCompute = FinalModelFeaturesToNotCompute(null),
    identifierType = IdentifierType("product"),
    inferenceMode = InferenceMode(INFERENCE.name),
    isLoggedInMetricLabel = IsLoggedInMetricLabel(isLoggedInMetricLabel),
    promotedType = com.faire.inference.generated.callers.types.PromotedType(promotedType.name),
    requestId = RequestId(requestId),
    source = Source(surface),
    surfaceMetricLabel = SurfaceMetricLabel(surfaceMetricLabel),
    surfaceName = SurfaceName(surfaceName),
)
```

### How to determine the mapping

1. **Root data inputs**: Look at what data the scoring model has access to
   and what the producers need. Common inputs:

   - `rankingProducts` / `candidates` — the products being scored
   - `rankingSessionData` — session context (retailer, entry point, etc.)
   - `queryProcessResults` — query processing context
   - `currentProduct` — the current product context (may need casting)
   - `lastNuxProduct` — last NUX product
   - `rankingCategory` — the category context

2. **Features without producers**: These are config/metadata values that
   come from the scoring model itself, not from external data sources.
   They're wrapped in their generated type and passed directly.
   See the list in the next section.

---

## Features without producers

These features are passed directly as inputs to the graph (not computed
by producers). They're defined in the `ProducersGenerator` code:

```text
disable_feature_logging
feature_names_to_not_log
final_model_features_to_not_compute
identifier_type
inference_mode
is_logged_in_metric_label
promoted_type
request_id
source
surface_name
surface_metric_label
```

For each, wrap the value from the scoring model's local scope in the
corresponding generated type:

| Feature                          | Typical value                                            |
| -------------------------------- | -------------------------------------------------------- |
| `disableFeatureLogging`          | `DisableFeatureLogging(null)`                            |
| `featureNamesToNotLog`           | `FeatureNamesToNotLog(null)`                             |
| `finalModelFeaturesToNotCompute` | `FinalModelFeaturesToNotCompute(null)` or with overrides |
| `identifierType`                 | `IdentifierType("product")`                              |
| `inferenceMode`                  | `InferenceMode(INFERENCE.name)`                          |
| `isLoggedInMetricLabel`          | `IsLoggedInMetricLabel(isLoggedInMetricLabel)`           |
| `promotedType`                   | `PromotedType(promotedType.name)`                        |
| `requestId`                      | `RequestId(requestId)`                                   |
| `source`                         | `Source(surface)`                                        |
| `surfaceName`                    | `SurfaceName(surfaceName)`                               |
| `surfaceMetricLabel`             | `SurfaceMetricLabel(surfaceMetricLabel)`                 |

Not all models use all of these. Only include the ones that appear
in the generated graph's `produces()` signature.
