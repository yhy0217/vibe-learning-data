---
name: ml-productization-linear-issue
description: >-
  Reuses one Linear issue across Faire/backend ML productization PRs. Use when
  adding or ramping a model-specific FSL setting, changing a shared shadow or
  configured-model entry, wiring a model into backend inference, responding to
  the ML productization Linear warning, or linking an [ML Productization]
  issue. Accepts TEAM-123 in the PR title or description, searches related PRs
  one hop, confirms the issue is the same model launch, stamps model-specific
  FSL setups, and never stamps shared model maps.
paths:
  - "**/ModelSettings.kt"
  - "**/ModelSettingsConfigurationModule.kt"
  - "**/CatNavSearchSetting.kt"
  - "**/CatNavSearchSettingConfigurationModule.kt"
  - "**/BrandSearchSetting.kt"
  - "**/BrandSearchSettingConfigurationModule.kt"
  - "**/AdsScoringSetting.kt"
  - "**/AdsScoringSettingConfigurationModule.kt"
  - "**/AdsSlottingSetting.kt"
  - "**/AdsSlottingSettingConfigurationModule.kt"
  - "**/BrandOrderRulesSetting.kt"
  - "**/BrandOrderRulesSettingConfigurationModule.kt"
  - "**/SearchSettingsConfigurationModule.kt"
  - "**/LayoutSettingConfigurationModule.kt"
  - "search/src/main/kotlin/com/faire/inference/models/**"
  - "layout/layout-migrating/src/main/kotlin/com/faire/layout/ranking/**/*ScoringModel.kt"
user-invocable: true
metadata:
  product_area: AI_TOOLS
  id: 416a8a64-925b-43c0-857a-a26c6e407255
  version: 3
---

# ML productization Linear issue

Track one model productization with one Linear issue across its related
datascience and backend PRs. Reuse the issue after it reaches Done.

## Workflow

1. Inspect the current PR: title, description, patches, and files at PR HEAD.
2. Read [references/contract.md](references/contract.md), then classify:
   - model-specific FSL setup: a new `setting(ModelSettings.*)` block for one
     model;
   - model-specific FSL ramp: changed `traffic` or `rolloutStrategy` inside an
     existing model-specific block;
   - shared model-map: a change inside `INFERENCE_SERVICE_SHADOW_MODELS`,
     `LAYOUT_INFERENCE_SERVICE_SHADOW_MODELS`, or `CONFIGURED_MODELS`;
   - other serving integration: scorer or pipeline wiring not covered above
     (continue from step 4; do not add an FSL stamp);
   - infrastructure-only: only `*_BATCH_SIZE`, endpoint, timeout, or
     parallelism changes;
   - out of scope: unrelated to ML serving.
     For infrastructure-only or out-of-scope changes, stop immediately and
     tell the user this PR is out of scope for this skill.
3. Resolve `model_name`, the canonical serving or registry name, and
   `model_type`, the short category used in the Linear title. Derive them from
   the changed configuration; ask rather than guess when ambiguous.
4. Read [references/resolve-issue.md](references/resolve-issue.md). Collect
   candidate IDs from this PR, linked PRs, and any FSL stamp at PR HEAD. Verify
   the same launch and ask the user to confirm. Search Linear only when the
   validation flow leaves zero confirmed same-launch candidates.
5. For a model-specific FSL setup, the ID on the PR is insufficient: after
   confirmation, add `// ml-productization: {model_name} TEAM-123` immediately
   above its `setting(...)` block. For a ramp, reuse the confirmed stamp ID; do
   not invent a second issue. Do not stamp shared maps or other serving
   integrations.
6. If the user chooses creation, read
   [references/create-issue.md](references/create-issue.md). Show the complete
   preview and wait for confirmation.
7. After the user confirms the issue, read
   [references/link-pr.md](references/link-pr.md). Put the ID on this PR, add
   the FSL stamp when required, offer to add the same ID to related
   datascience PRs that lack it, and verify.

Treat Linear MCP as unavailable when a Linear tool call errors, or when
`save_issue` / `get_issue` / `list_issues` are not in the available tools.
Then read [references/linear-fallback.md](references/linear-fallback.md). Do
not load that reference during the normal MCP path.

## Boundaries

- Never invent an issue ID or accept one from a different launch.
- Never create an issue, stamp code, or edit a PR before user confirmation.
- Never treat an unrelated engineering ticket as the productization issue.
- Never create a duplicate because the matching issue is completed.
- Never reopen an issue or change its status.
- Never mutate related PRs unless the user confirms each one.
- Do not record lifecycle dates in Linear; GitHub and production systems are
  the clock.
- The CI warning is non-blocking; do not poll it.

Canonical policy: [DS Guide: Tracking ML Productization in Linear](https://app.notion.com/p/faire/DS-Guide-Tracking-ML-Productization-in-Linear-3b92efb5c25a8172a6bae165f73d8737)
