# Input schema, mode A: the fetcher and producer pair

Used by `taktile-xp-input-schema` Step 3 for a new XP. `<XP>`, `<Flow>` and `<flow>` come from the
shared contract (`.agents/skills/taktile-xp/references/xp-doc-contract.md`).

This layer decides the fetcher's shape. Layer 4 (the evaluator) and layer 5 (the handler) build to
the shape handed back here, so decide it from the approved doc alone, not from code that a later
layer has yet to write.

## 3a. Choose the shape

The two existing pairs differ only in where `internalModelData` (the sign-up PD score,
`xgb_na_bm_signup_pd_202501`) comes from. Answer two questions from the doc:

- **Does the Taktile rule read the sign-up PD score?** Yes if the **What Taktile receives** table
  lists `internal_model_data.xgb_na_bm_signup_pd_202501`, or any other `internal_model_data` key (a
  tier 3 field: the PD score's route carries it too). If the table is silent, ask Ops in plain
  words: "Does the Taktile rule read the sign-up probability-of-default score?"
- **Does an eligibility rule score a sign-up model?** Yes if a filled **Who's included** rule reads
  a sign-up model score (NBM's first-order-30d score is one). The evaluator scores those through
  `SignUpModelScoreFetcher`, and one pipeline run can return the PD score as well.

| Taktile reads the PD score | An eligibility rule scores a model | Shape               | Copy                                                                |
| -------------------------- | ---------------------------------- | ------------------- | ------------------------------------------------------------------- |
| No                         | either                             | **not sent**        | `bm/BmLimitIncreaseTaktileDataFetcher.kt`, minus the model producer |
| Yes                        | yes                                | **passed in**       | `nbm/NbmLimitIncreaseTaktileDataFetcher.kt`                         |
| Yes                        | no                                 | **scored in graph** | `bm/BmLimitIncreaseTaktileDataFetcher.kt` unchanged                 |

The `produce` signature each shape hands back:

```kotlin
// not sent, scored in graph (as BmLimitIncreaseTaktileDataFetcher)
fun produce(
    retailerToken: Token<RETAILER>,
    @<Flow>XpBucketing xpBucketing: String,
    @NetworkDataOverride
    networkInformationDataOverride: VerificationsVendorNetworkInformationData? = null,
): LimitIncreaseTaktileFlowRequest

// passed in (as NbmLimitIncreaseTaktileDataFetcher)
fun produce(
    retailerToken: Token<RETAILER>,
    @<Flow>XpBucketing xpBucketing: String,
    @<Flow>SignUpPdScore signUpProbabilityOfDefault: Double?,
    @NetworkDataOverride
    networkInformationDataOverride: VerificationsVendorNetworkInformationData? = null,
): LimitIncreaseTaktileFlowRequest
```

**Not sent:** drop `@Dependency(LimitIncreaseInternalModelDataProducer::class)` and the
`internalModelData` parameter, and build
`LimitIncreaseTaktileFlowRequest.InternalModelData(signUpProbabilityOfDefault = null)`. That avoids
running the sign-up pipeline for nothing, and the key still ships as `null`.

**Passed in** means layer 4 must return the score on its result type, the way
`NbmEligibilityResult.signUpProbabilityOfDefault` does. Say so in the hand-back.

If the PD score is wanted and the XP's population is **not** retailers at sign-up (for example,
existing retailers), ask the DS partner whether the sign-up model is valid for that population. A
model still emits a confident number for a population it was not trained on. Without a yes from DS,
STOP and report the line for **Open questions & risks**, naming the DS partner as who can answer it.

## 3b. The edits (make exactly these)

1. **New file**
   `backend/backend-net-terms/src/main/kotlin/com/faire/net_terms/limit_increase/<flow>/<Flow>LimitIncreaseTaktileDataFetcher.kt`,
   copied from the file chosen in 3a, holding these declarations renamed for the flow:

   - `<Flow>LimitIncreaseTaktileDataFetcherExecutor`: the `@Qualifier @ProducerGraphExecutorQualifier`
     annotation
   - `<Flow>XpBucketing`: the `@Qualifier` for the bucketing string. Always prefix it; the NBM
     `XpBucketing` name predates the convention
   - **passed in only:** `<Flow>SignUpPdScore`, the `@Qualifier` for the score, prefixed the same way
     (NBM's `SignUpPdScore` is unprefixed)
   - `<Flow>LimitIncreaseTaktileDataFetcher`: the `@ProducerGraph` interface, annotated with the
     executor qualifier and its `@Dependency` list
   - `<Flow>LimitIncreaseTaktileFlowRequestProducer`: the `@Singleton` request producer

   Keep `@TagProductArea(ProductArea.NET_TERMS)` on both classes. Keep the `@Dependency` annotations
   in lexicographic order; detekt's `ProducerDependenciesMustBeLexicographicallyOrdered` fails the
   build otherwise. Keep `@NetworkDataOverride networkInformationDataOverride` on `produce`. The
   bucketing format is `"<XP>_LIMIT_INCREASE|ARM|MODE"`: the first segment is
   `TaktileWorkflowType.<XP>_LIMIT_INCREASE.name`, as in `NBM_LIMIT_INCREASE|…` and
   `BM_LIMIT_INCREASE|…`, because DS joins `xp_bucketing` to the decision's workflow type.

2. **`backend/backend-net-terms/src/main/kotlin/com/faire/net_terms/NetTermsModule.kt`**, beside the
   NBM and B&M entries (keep the imports in lexicographic order; detekt's `ImportOrdering` fails
   otherwise):
   - `bind<<Flow>LimitIncreaseTaktileDataFetcher>().to<<Flow>LimitIncreaseTaktileDataFetcherImplementation>()`.
     The `…Implementation` class is generated by the producers processor
     (`backend_net_terms_producer_graphs`), so it does not exist until the build runs.
   - a `provide<Flow>LimitIncreaseTaktileDataFetcherExecutor` function annotated
     `@Provides @<Flow>LimitIncreaseTaktileDataFetcherExecutor @Singleton`, copied from
     `provideBmLimitIncreaseTaktileDataFetcherExecutor`, with the executor name
     `"<flow-kebab>-limit-increase-taktile-data-fetcher-executor"`. Keep the `env.isTest` direct
     executor and the same pool sizes.

No `BUILD.bazel` change is needed for main code: `backend_net_terms` globs `**/*.kt`, and the
producer-graph target picks up the new graph automatically.

## Tests

Copy the test files without their KDoc and inline comments (repo rule: no comments).

1. **Producer component test.** New
   `backend/backend-net-terms/src/componentTest/kotlin/com/faire/net_terms/limit_increase/<flow>/<Flow>LimitIncreaseTaktileFlowRequestProducerComponentTest.kt`,
   copied from `bm/BmLimitIncreaseTaktileFlowRequestProducerComponentTest.kt`. Keep both cases (every
   non-owner slot threaded through unchanged, and the owner projection drops payment instrument and
   `canCheckout`). For **not sent**, assert `internalModelData.signUpProbabilityOfDefault` is null.
   Add a `BUILD.bazel` beside it, copied from `componentTest/.../limit_increase/bm/BUILD.bazel`. Keep
   only the `kt_jvm_backend_h2_component_test_faire` target (named
   `backend_net_terms_limit_increase_<flow>_component_test`, `package` set to the new package, no
   `exclude`) and `backend_detekt_test`.
2. **Fetcher integration test.** New
   `backend/backend-net-terms/src/integrationTest/kotlin/com/faire/net_terms/limit_increase/<flow>/<Flow>LimitIncreaseTaktileDataFetcherIntegrationTest.kt`,
   with both cases (full assembly, and `networkInformationDataOverride` threaded through). This is
   what catches a missing binding or a graph that doesn't resolve, so it must match the graph 3b
   wrote. Copy it by shape:

   - **Scored in graph:** the `bm/` test as it stands, `FakeSignUpModelScoreFetcher` and its override
     module included.
   - **Passed in:** the `nbm/` test. It binds no fake: the score is a `produce` argument.
   - **Not sent:** the `bm/` test, minus everything that exists for the model producer the new graph
     dropped. Delete the top-level `signUpModelScoreFetcher` value, the `FakeSignUpModelScoreFetcher`
     class and its `NAM_BM_SIGNUP_PD_MODEL_NAME` constant, and the `.addOverrideModules(...)` block,
     leaving the rule built as in the `nbm/` test (`.extraModules(TestVerificationsVendorModule())`
     only). Delete the imports that leaves unused (`KAbstractModule`, `SignUpModelScoreFetcher`,
     `Token`, `RETAILER`). Change the score assertion to
     `assertThat(request.internalModelData.signUpProbabilityOfDefault).isNull()`. No fake is needed:
     `NetTermsModule` still binds `RealSignUpModelScoreFetcher`, and the new graph never calls it.

   Add a `BUILD.bazel` copied from `integrationTest/.../limit_increase/bm/BUILD.bazel`, named
   `backend_net_terms_limit_increase_<flow>_integration_test`.

Use the bucketing string the trigger will send, e.g. `"SALES_BOOK_PLI_LIMIT_INCREASE|TREATMENT|SHADOW"`.
