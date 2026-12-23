# Backend tracking contract

The CI source of truth is
`.github/scripts/ml_observability/ml_productization/check_linear_issue_id.py`.
Inspect it when this reference and the implementation appear to disagree.

## Identifier

Accept any valid `TEAM-123` in the PR title or description. Do not count the
branch name. Do not require `[Linear: TEAM-123]`.

Digit-bearing team keys such as `PER2-72` are valid. Version, hash, and region
tokens such as `V1-6`, `SHA-256`, and `us-east-1` are not.

## Model-specific FSL settings

A model-specific setting belongs to one model launch.

On the model-specific FSL setup PR, add one attribution comment immediately
above its FSL block:

```kotlin
// ml-productization: brand_page_product_grid_dl_v2 PER2-72
setting(ModelSettings.BRAND_PAGE_RANKER_DEEP_LEARNING_V2_260817) {
    // FSL configuration
}
```

The model name is the canonical serving or registry name, normalized to
lowercase snake case when necessary.

On later ramp PRs, do not require the comment line to be in the diff. Read the
file at PR HEAD, resolve each changed `traffic` or `rolloutStrategy` line to
its enclosing `setting(...)` block, and reuse the associated issue.

The CI warns for:

- a new model-specific experiment setting without its attribution comment;
- a new model-specific experiment setting whose PR title and description have
  no Linear issue ID;
- a stamped model-specific FSL setup or ramp whose issue ID is absent from the
  PR title and description;
- an unstamped model-specific ramp whose PR title and description have no
  Linear issue ID.

The route-specific setting collections cover CatNav, Brand Search, Ads scoring
and slotting, and Brand Order rules. Risk queue and Shipping auto-retrain
paths are out of scope until a later iteration. A changed `traffic`,
`rolloutStrategy`, `treatmentRatio`, experiment ending, or model-specific
`directValue` is a ramp signal.

## Shared model maps

Shared settings such as `INFERENCE_SERVICE_SHADOW_MODELS`,
`LAYOUT_INFERENCE_SERVICE_SHADOW_MODELS`, and historical
`CONFIGURED_MODELS` blocks may contain several launches. Identify the changed
model entry and prompt for its issue, but MUST NOT place one attribution
comment above the shared block.

Shared-map edits are not a CI warning by themselves. Identify the changed
model entry in the skill when the user is productizing that model, but do not
stamp the shared block.

## Model queues and inference wiring

Adding a Search inference model with `@ModelName` is a launch signal and
requires an issue ID in the PR title or description. It does not require a
code stamp unless the same change also creates a model-specific experiment
setting.

Automated retrain queue endpoint refreshes, SageMaker endpoint-only Risk
updates, CatNav comment-only edits, and setting-collection extracts that only
relocate existing model setting IDs are out of scope for CI.

Conclude-to-control and ramp-down to 0% on a model-specific setting remain
in scope.

## Infrastructure-only exclusions

Stop when the setting is the only launch signal and it changes generic
infrastructure, including:

- `*_BATCH_SIZE`
- endpoint or region overrides
- generic manifests, timeouts, or parallelism

Continue if a separate model-specific launch signal is present in the same
change.

## Broader skill scope

The skill may assist with shadow model entries, scorer/pipeline integration,
and other model-specific serving wiring even when CI does not warn. Resolve the
changed model entry first. Related GitHub PRs are one-hop candidates only; CI
does not copy IDs from related PRs.
