---
name: ads-model-deploy-be
description: >
  Set up the backend inference pipeline and shadow logging for a newly hosted Ads model (pCTR,
  pCTO, or pOV) as a stack of one-service-per-PR changes in Faire/backend. Use when an Ads model
  has an OnlineModelConfig and SageMaker endpoint in Faire/datascience and someone asks to "add
  the inference pipeline", "set up shadow logging", "deploy <model> to backend", or "host <model>
  on inference". Backend only; datascience changes belong to ml-online-model-hosting.
metadata:
  id: 17e6030e-d033-4009-97e6-7f0410b2c007
  version: 1
  product_area: ADS
---

# Ads model → backend inference pipeline + shadow logging

Hosts a new Ads model (pCTR, pCTO, or pOV) on the inference service and shadow-scores it on Ads surfaces through the async shadow-scoring (Kafka) pipeline, without changing live ranking or the auction.

**Scope: Faire/backend only.** This skill never creates, edits, commits to, or opens PRs in Faire/datascience. It reads the datascience model config as input only. Datascience-side changes (`OnlineModelConfig`, model JSON, SageMaker endpoint/artifact YAMLs, `faire_ml_core` bumps) belong to the `ml-online-model-hosting` skill in that repo. If anything on the datascience side is missing or wrong, stop and tell the user; suggest `ml-online-model-hosting` rather than fixing it here.

## Reference PRs

Read the one matching the model's family before starting; diffs are the best template.

| Family | Backend PR(s) | Datascience | Notes |
|---|---|---|---|
| pCTO | #317765 (`ads_predicted_click_to_order_vpc_v1_3`) | datascience#74552 | DL, all five surfaces, one PR |
| pCTR | #317764 (`ads_predicted_clickthrough_vpc`) | datascience#74557, bid landscape fix datascience#83490 | DL, includes search shadow-logging itests; its bid landscape SQL update was missed (see "pCTR only" below) |
| pCTR | #288830 pipeline, #287977 wiring (`ads_pctr_iter_ema_1w`) | — | #288830 explains why `prodOnly: true` is mandatory |
| pCTR | #289741 pipeline, #289996 scorer + dispatcher, #289789 wiring (`ads_response_v2_1_all_surface`) | datascience#61602 | split search work; new builder inputs; XP treatment arms |
| pOV | #312749 pipeline + scorer, #312788 setting + wiring (`ads_predicted_order_value_v1_2_0`) | datascience#72030, #72318, #72319 | XGBoost with calibration |

Ramps (#319751, #313107, #313227) are separate settings-only PRs and are out of scope.

## Prerequisites

1. **Model config in Faire/datascience.** It must already exist (merged, or at least in an open PR):
   - `OnlineModelConfig` at `packages/faire_ml_core/faire_ml_core/dsl_v2/model_configs/<model_name>.py` (plus its model JSON under `faire_ml_core/resources/models/`);
   - SageMaker endpoint and model-artifact YAMLs under `sagemaker-models/endpoints/ads/` and `sagemaker-models/model_artifacts/ads/`.

   These are created with the `ml-online-model-hosting` skill in the datascience repo. If they don't exist yet, stop and tell the user to run `ml-online-model-hosting` first; don't start the backend stack without them.
2. **Model JSON synced into backend.** The generated `<Pascal>Caller`, `FinalModelFeatures`, and `RequestConverter` are built from `inference/inference-client/src/main/resources/models/<model_name>.json`. After the datascience PR merges, a `faire-github-actions` PR titled "Automerge feature registry from datascience to backend" delivers it (it needs a human rubber stamp). Check whether the file is on `main`:
   - present → nothing to do;
   - sync PR open → base the inference layer on it, or tell the user it must merge first;
   - not synced yet → copy the JSON byte-for-byte from the datascience PR into the inference layer (as #317764 did) and say so in that PR.

## pCTR only: bid landscape SQL follow-up (Faire/datascience)

Every pCTR model deployment also needs the bid landscape DAG's `pipelines/dags/ads/charging/pacing/bid_landscape/sql/fill_base.sql` updated, so it picks up the new model's scores. The query reads pCTR from `ads.prediction_candidates.prediction_scores` by model key, so a model it doesn't list shows up as null pCTR once that model serves. That happened with `ads_predicted_clickthrough_vpc`: about half of winning rows had null pCTR, modeled spend fell 57%, and the spend calibration multiplier more than doubled (fixed in datascience#83490).

The update, using datascience#83490 as the template:
- read `adsPredictedClickThroughRate::<model_name>.calibrated` into its own column in `pctr_base` and put it first in the `pctr_raw` `coalesce` if it's the newest live model, keeping the older fallbacks;
- give it its own `pctr_model_rank` value so the day-level multiplier fallback keeps its multiplier separate from older models;
- extend `pipelines/tests/ads/charging/pacing/bid_landscape/test_fill_base_sql.py` for the new key, fallback order, and rank.

That file is in Faire/datascience, so this skill doesn't change it. For a pCTR model, tell the user up front that this datascience PR is required, put it in the final report, and mention it in the search PR's description. It must merge before the model serves live traffic.

## 0. Inputs — gather before writing code

1. **Model name** (snake_case) and **family** (pCTR / pCTO / pOV).
2. **Datascience model-config PR** (read-only). Find it:
   - Check `Faire/datascience` master for `.../dsl_v2/model_configs/<model_name>.py`.
   - Otherwise search PRs: `gh api "search/issues?q=repo:Faire/datascience+is:pr+<model_name>"` and confirm its files include `model_configs/<model_name>.py` and `sagemaker-models/endpoints/ads/<kebab-name>-*.yaml`.
   - **If you cannot find it, stop and ask the user for the datascience PR link.** Do not guess names or features.
3. From the datascience PR, record:
   - `OnlineModelConfig` name and pipeline name (kebab).
   - `endpoint_name` and regions from `sagemaker-models/endpoints/ads/*.yaml` (usually us-east-1 + eu-central-1).
   - `model_folder_path` → backend `directoryName` = `model_store/<model_name>`.
   - Model type: pytorch / LMI DL → `deepLearning:` pipeline; XGBoost → `xgBoost:` pipeline.
   - The sibling model it was derived from (usually named in the PR description).
   - Merge state. If not merged, the inference layer must not merge before it. Don't touch the datascience PR.
4. **Sibling backend model** of the same family; everything below is "mirror the sibling, renamed". Find its `XGBoostModel.kt` enum, pipeline YAML, `Inference…ScoringModel`, dispatcher entry, and `*_SHADOW_LOGGING_PROBABILITY` setting.
5. **Surfaces.** Default to every surface where the sibling's setting is read (`grep -rn <SIBLING_SETTING> search/src/main`). The shadow-wiring call sites on main are the classes that call `wrapForShadowLogging` or build the shadow `listOfNotNull(...)`: `grep -rln "wrapForShadowLogging\|ShadowModelOrNull" search/src/main`. Watch for XP treatment arms that return early from a shared factory (e.g. the home-feed pCTR-auction factory, #289789); wire the treatment factory too or the model never shadow-logs on that arm.

### Family differences

Copy the sibling's choices for these; don't mix families.

| | pCTR | pCTO | pOV |
|---|---|---|---|
| Example siblings | `ads_response_v2_2_all_surface`, `ads_predicted_clickthrough_vpc`, `ads_pctr_iter_ema_1w` | `ads_predicted_click_to_order_dl_v1_0`, `…_vpc_v1_3` | `ads_predicted_order_value_v1_2_0` |
| Pipeline block | `deepLearning:` + `deepLearningTransformer.outputs` | `deepLearning:` + `deepLearningTransformer.outputs` | `xgBoost:` (endpoint, prefix, directory, proto flag inline) + `xgBoostModelTransformer.outputs`; returns `calibrated_score` |
| Scorer class | `InferenceAds<Name>CandidateScoringModel`, extends `InferenceCandidateScoringModel<RankingProduct>` + `InferenceAdsCandidateScoringModel`, `getType() = ModelType.CTR` | `InferenceAds<Name>ScoringModel`, extends `InferenceAdsPredictedClickToOrderScoringModel` | `InferenceAds<Name>ScoringModel`, extends `InferenceAdsPredictedClickToOrderScoringModel` |
| Scorer name / dispatcher key | `"$ADS_PCTR_PREFIX:${…modelFilenamePrefix}"` (**with** colon) | `"$ADS_PCTO_PREFIX${…modelFilenamePrefix}"` | `"$ADS_POV_PREFIX${…modelFilenamePrefix}"` |
| Builder inputs | opt-in sets (`withSharedFloatArrayFeatures()`, `withAllSparseFeatures()`, `withBrandData()`, …, or `withPctrIterationFloatArrayFeatures()`) | `withAll()` | same mapping as the training-data caller (e.g. `AdsLogOnlyBatchCaller`) |
| `@RankingSources` | usually all ads sources | `PRODUCT_SEARCH_ADS` | `PRODUCT_SEARCH_ADS` |
| Search itest name snippet | `PCTR_<…>_MODEL_NAME_SNIPPET` | `PCTO_<…>_MODEL_NAME_SNIPPET` | `POV_<…>_MODEL_NAME_SNIPPET` |

### Naming (derive from the model name)

| Thing | Pattern | Example |
|---|---|---|
| snake | `<model_name>` | `ads_predicted_click_to_order_vpc_v1_3` |
| kebab / endpoint / golden CSV | datascience `endpoint_name` | `ads-predicted-click-to-order-vpc-v1-3` |
| Pipeline / generated class | PascalCase, version digits joined | `AdsPredictedClickToOrderVpcV13` |
| Model config enum | `SAGEMAKER_ADS_<…>` following the family's existing names | `SAGEMAKER_ADS_PCTO_VPC_V1_3`, `SAGEMAKER_ADS_PREDICTED_CLICKTHROUGH_VPC`, `SAGEMAKER_ADS_POV_1_2_0` |
| Shadow setting | `ADS_<…>_SHADOW_LOGGING_PROBABILITY` | `ADS_POV_V1_2_0_SHADOW_LOGGING_PROBABILITY` |
| Integration test target | `models_<model_name>_integration_tests` | |

## 1. Stack layout — one service per PR (all in Faire/backend)

Each PR touches exactly one backend service/module and must compile and pass tests on its own on top of the layers below. Create the stack with the `gh-stack` skill (load it first); if `gh stack` can't run in your environment, chain branches manually (each based on the previous one) and open each PR with the previous branch as its base.

| # | Service | Contents | Depends on |
|---|---|---|---|
| 1 | `core/core-machine-learning` | `XGBoostModel.kt` — new `ProductRankingModelConfig` entry | — |
| 2 | `core/core-ads-server` (settings) | `AdsScoringSetting.kt` + `AdsScoringSettingConfigurationModule.kt` — shadow probability setting | — |
| 3 | `inference` | pipeline YAML, model JSON if not synced, fake client override, pipeline itest + BUILD + golden CSV, `ServiceBindingTest` | 1, model JSON on main |
| 4 | `search` | scorer + dispatcher entry + surface wiring + unit and integration tests | 1, 2, 3 |

Notes:
- The fake client (`inference/inference-client/src/testFixtures`) overrides a method generated from the YAML, so it **must** ship with the YAML.
- When layer 4 is large, or the model needs new builder inputs, split it into several search PRs (all one service): (a) new `AdsInferenceRequestInputBuilder` / session or item input fields with builder tests, (b) scorer + dispatcher entry with no call sites, (c) surface wiring + shadow-logging itests. This is the #289996 / #289789 split.
- Shadow probability ships at `0.0` everywhere, so landing the stack changes no traffic. Ramping is a separate settings-only PR after SageMaker validation and the inference deploy.

## 2. Layer details

### Layer 1 — model config enum (`XGBoostModel.kt`)
Add next to the sibling entry, copying its flags:
```kotlin
SAGEMAKER_ADS_<…>(
    XGBoostModelConfig(
        directoryName = "model_store/<model_name>",
        sagemakerEndpoint = "<kebab endpoint_name>",
        modelFilenamePrefix = "<model_name>",
        sagemakerInputDataFormatIsProto = true,
        featureValueMetricLogging = true,   // only if the sibling sets it
    ),
),
```

### Layer 2 — shadow logging setting
- `AdsScoringSetting.kt`: `val <SETTING>: ServiceSetting<Double> by serviceConfiguration(docs = …, defaultValue = 0.0, defaultTestValue = 0.0, recordAccessInActionMetadata = true, productArea = ADS)`. Docs: per-request sampling rate in [0.0, 1.0] for shadow logging `<model_name>` via the ads shadow scoring (Kafka) pipeline; keyed by pod region so NAM and EU ramp independently; 0.0 until a reviewed ramp after SageMaker validation.
- `AdsScoringSettingConfigurationModule.kt`: `staging { singleValue { 0.0 } }`; production `segments` with `serviceAudience("NAM", regions(US_EAST_1)) { directValue { 0.0 } }`, `serviceAudience("EU", regions(EU_CENTRAL_1)) { directValue { 0.0 } }` (both with `allServices()` / `allContainerTypes()`), and `default { directValue { 0.0 } }`. Only add regions the datascience PR deploys endpoints to.

### Layer 3 — inference pipeline
- `inference/inference-client/src/main/resources/pipelines/<model_name>.yaml`: copy the sibling's YAML and rename. **`prodOnly: true` is mandatory.** Ads artifacts exist only in production model buckets; without it, staging `inference-web` crash-loops on boot and blocks every deploy (#288830). DL shape:
  ```yaml
  name: "<Pascal>"
  manifest: "<model_name>"
  prodOnly: true
  generateService: true
  priority: NORMAL                  # copy the sibling (pOV uses CRITICAL)
  deepLearning:
    identifierColumn: product_token
    productRankingModelConfig: SAGEMAKER_ADS_<…>
  recorder:
    identifierColumn: product_token
    pipelineName: <model_name>
    extraOutputs:
      - deepLearningTransformer.outputs
  monitoring:
    require_labels: false
  ```
  XGBoost (pOV) shape: replace the `deepLearning:` block with `xgBoost:` holding `identifierColumn`, `sagemakerEndpoint`, `modelFilenamePrefix`, `directoryName`, `sagemakerInputDataFormatIsProto`, and use `xgBoostModelTransformer.outputs` (see #312749).
- Model JSON: see Prerequisite 2.
- `FakeInferencePipelineServiceClient.kt`: add the `<Pascal>()` override with the same output map as the sibling. Don't refactor neighbouring overrides.
- `inference/src/integrationTest/kotlin/com/faire/inference/models/<model_name>/`:
  - `<Pascal>PipelineTest.kt`: copy the sibling's test and rename the generated imports (`…generated.callers.<Pascal>Caller`, `…generated.pipelines.<Pascal>.{<Pascal>PipelineFactory, FinalModelFeatures, RequestConverter}`). The request must set every field the generated caller requires. Keep the `generateGolden` branch writing `<kebab>.csv`.
  - `BUILD.bazel`: copy the sibling's; rename `name` to `models_<model_name>_integration_tests` and `--select-package=com.faire.inference.models.<model_name>`.
  - Golden data: run the test with system property `generateGolden=true` and copy `<kebab>.csv` from the test's undeclared outputs (`bazel-testlogs/<target>/test.outputs/`) into `inference/src/integrationTest/resources/golden_data_sets/`. Rerun without the flag. Never ship a placeholder golden file.
- `ServiceBindingTest.kt`: add `"com.faire.inference.generated.pipelines.<Pascal>.<Pascal>Service"` to `PROD_ONLY_WEB_ACTION_QUALIFIED_NAMES`, keeping the list's ordering.

### Layer 4 — search scoring + shadow logging
- **Scorer** `search/src/main/kotlin/com/faire/inference/models/<Scorer>.kt`: clone the sibling of the same family (see Family differences).
  - `@ModelName("<model_name>")`; `@RankingSources` and base class as the sibling.
  - `getName()` must produce the family's dispatcher key format exactly. `ENDPOINT_NAME = SAGEMAKER_ADS_<…>.modelConfig.sagemakerEndpoint!!`.
  - `buildInferenceRequest`: every input comes from `AdsInferenceRequestInputBuilder` (follow the `ads-inference-builder-inputs` skill); never read off the ranking context directly. Populate every field of the generated `<Pascal>Caller`; the compiler flags missing or extra fields, and the datascience config's request/client tags decide them. If the model needs inputs the builder lacks, add them to the builder first (separate search PR, with builder tests).
  - Where the sibling maps surfaces to request literals (e.g. `surfaceForRankingSource`), map to the DSL literals the model was trained on, not Kotlin enum names.
  - Response handling (prediction, calibrated, specially-calibrated scores) and the nested `@Singleton Factory` (with `AdsModelNullInputCounterMetric` calls on the new `ENDPOINT_NAME`) as in the sibling.
- **Dispatcher** `ShadowScoringInferenceDispatcher.kt`: add `<key> to Entry(client::<Pascal>)`, where `<key>` equals the scorer's `getName()`. This entry is not optional: it routes the Kafka shadow request to the endpoint, and without it the model is silently dropped. Ship it with the scorer.
- **Surface wiring**, in each chosen factory/assembler (on main: `RealProductSearchAdCandidateMultiTaskScorerFactory`, `RealProductCatNavAdsCandidateMultiTaskScorerFactory`, `AdsSpobRecommendedProductsCandidateScorerFactory`, `AdsHomeFeedPctrAuctionRecommendedProductsCandidateScorerFactory`, `AdsVisualSimilarCandidateScorerAssembler`; re-check with the grep in Inputs §5):
  - inject `<Scorer>.Factory`;
  - add `identify<Model>ShadowModelOrNull(context[, probability])`, which returns `null` when `probability <= 0.0` and otherwise `factory.create(requestId, context, PromotedType.ADS, surface) to probability`; use `context.adsSurface` where the sibling does;
  - add it to the shadow `listOfNotNull(…)` next to the sibling.
  - Don't touch live-ranking or auction paths. Shadow scores are written under a `shadowLogging:` prefix, so live prefix lookups can't pick them up.
- **Unit tests**: in each factory test, add the new constructor arg (`mockk(relaxed = true)`) and stub `settings.get(<SETTING>) returns 0.0` wherever the sibling's setting is stubbed. In `ShadowScoringInferenceDispatcherTest`, add an `Arguments.of(<key>, { c: FakeInferencePipelineServiceClient -> c::<Pascal> } as EndpointRef)` case.
- **Shadow-logging integration tests** (`search/src/integrationTest/kotlin/com/faire/search/ads/`): add `<FAMILY>_<…>_MODEL_NAME_SNIPPET = "<model_name>"` to `AdsModelShadowloggingTestBase`. In `AdsModelSearchShadowloggingTest`, `AdsModelCatnavShadowloggingTest`, and `AdsModelRecommendedProductsShadowloggingTest`, add two tests per wired surface, one asserting the model is shadow logged at probability 1.0 and one asserting it's absent at 0.0 (copy #317764).

## 3. Verify each layer before pushing

Run tests on each branch, not just the top of the stack:
- L1/L2: unit tests for the touched module (e.g. AdsScoringSetting tests).
- L3: `bazel test --config=faire_remote_executor //inference/src/integrationTest/kotlin/com/faire/inference/models/<model_name>:models_<model_name>_integration_tests` and `service_binding_integration_tests`.
- L4: `bazel test --config=remote_cache //search/src/test/kotlin/com/faire/search/ads:ads_test` (dispatcher), the touched scorer-factory tests, and the three `AdsModel*ShadowloggingTest` integration targets.

Also check that the new model appears only in shadow lists, the dispatcher, and tests; no live-ranking path should reference it.

## 4. PRs

- Write titles and bodies by the `pr-description-backend` skill. Titles are plain imperative and name the model and service, with no `[n/N]` tags, e.g. `Add <model_name> pipeline to inference`.
- Each PR body is a brief description that reads standalone (no stack-position references):
  - one or two sentences on why the change is needed (e.g. "Registers the SageMaker model config for `<model_name>` so the inference pipeline and Search scorer can reference it.");
  - a reference to the datascience PR: `Model config / SageMaker hosting: Faire/datascience#<n>`;
  - for the inference and search PRs, a rollout line noting that shadow sampling ships at 0.0, plus "do not merge before Faire/datascience#<n>" (and the model-JSON sync PR) if still open.
- Open as drafts unless the user says otherwise.
- For pCTR models, the search PR's description also notes that the bid landscape `fill_base.sql` must be updated in Faire/datascience before the model serves live (see "pCTR only" above).
- Report back with the stack order and PR links, the datascience PR used, whether it and the model-JSON sync are merged, that shadow sampling ships at 0.0 and needs a separate ramp PR, and, for pCTR models, that the bid landscape SQL update in Faire/datascience is still required.
