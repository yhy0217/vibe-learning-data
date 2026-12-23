# Settings framework internals (backend)

Reference for how `Faire/backend` implements the settings framework.
Drives the rules in [settings-review-backend](../../settings-review-backend/SKILL.md); load when
maintaining those rules or when debugging a settings PR / CI failure.

## Where each layer fires

A settings PR can fail in three independent places. The
`settings-review-backend` skill is a reviewer; it does not replace any layer
below, but it can flag diff-visible mistakes earlier.

1. **`settings-boss` reviewers** — fire when the **Build FSL**
   Buildkite step POSTs the snapshot to `/api/v2/settings/review`
   (`RealFslSnapshotActions.kt:62`). Each reviewer returning
   `reviewFailed=true` becomes a red GitHub Check Run _"Invalid
   settings changes detected in `<env>`"_. **Bypass:** PR label
   **`break-glass`** (`BREAK_GLASS_LABEL`) skips all reviewers and
   short-circuits with an empty response
   (`RealFslSnapshotActions.kt:90–92`).
2. **Apply-time validators** — vary by apply path (throwing
   `ApiException.badRequest` / returning `REJECTED`):
   - `InternalApplyChangesAction.applyChanges` (GitHub Apply button via
     `GithubWebhookAction` / `PrSettingsApplyService` and Eppo applies via
     `EppoFeatureFlagChangeApplicator`, both through `RealChangeApplicator`):
     runs `SettingValidator`, `GradualRolloutValidator`, and
     `SettingRepoValidator`; **skips** `RealMultiServiceConfigurationValidator`.
   - `ApplyPrChangesAction` (`POST /api/setting/apply-pr-changes`): runs
     `SettingRepoValidator`, `GradualRolloutValidator`, and
     `RealMultiServiceConfigurationValidator` (for
     `UPDATE`/`EXISTING_MANUAL_OVERRIDE`); no `SettingValidator`.
   - `ApplyMergedChangesAction` (`POST /api/setting/apply-merged-changes`,
     post-merge FSL pushes): runs **only** `SettingRepoValidator` (calls
     `UpdateConfigurationAction.createSetting` directly, bypassing
     `updateSetting` and `RealMultiServiceConfigurationValidator`).
   - `UpdateConfigurationAction.updateSetting` (`POST /api/setting`, Admin2
     manual updates): runs `SettingValidator`,
     `Admin2SettingUpdatesValidator`, and
     `RealMultiServiceConfigurationValidator` (which fans out to each
     service's `ValidateSettingConfigurationService` at
     `/api/setting/validate/configuration`).
     Catching apply-time issues at review time prevents a broken Apply or
     unvalidated rollout.
3. **FSL CLI / Bazel** — `SettingsFslValidator` runs as
   `validateSettings` inside the Bazel `:hammer_and_wrench: Build
FSL` action (`.buildkite/pipeline-build-fsl.yml:6`).

`break-glass` aside, every reviewer hard-fails. Non-failing signals:
yellow **"Snapshot distance: N commit(s)"** advisory and a green
**"Setting deletes detected. Please review."** check.

## Reviewers — what each one blocks

There are **two wiring sites** for `FslSnapshotReview`:

- `SettingsBossModule.bindSet<FslSnapshotReview>` (`SettingsBossModule.kt:145–153`)
  binds the seven Guice-injected reviewers below.
- `RealFslSnapshotActions.reviewSnapshotChanges` (`RealFslSnapshotActions.kt:108–116`)
  appends two more on every request that depend on per-request data
  (snapshot distance, PR number, GitHub repo).

| Reviewer                                        | Wired in                          | Trigger                                                                                                                                                                     | What to look for in the diff                                                                                     |
| ----------------------------------------------- | --------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------- |
| **BlurryDefinitionsReview**                     | `bindSet`                         | Unknown proto field on a `Definition` in the updated FSL snapshot                                                                                                           | New proto enum value used before generated code is regenerated; stale Wire bindings.                             |
| **BlurryValuesReview**                          | `bindSet`                         | Unknown proto field inside an `FslSnapshot.Value`                                                                                                                           | Hand-edited FSL with fields settings-boss can't parse.                                                           |
| **BlurrySnapshotReview**                        | `bindSet`                         | Any unknown proto field anywhere in the snapshot (catch-all, fast-exit)                                                                                                     | Stale generated code anywhere in the change.                                                                     |
| **DuplicateAudienceCriteriaReview**             | `bindSet`                         | Two `active=true` segments in the **same env** of one setting share the same `audienceCriteria`                                                                             | Copy-pasted segment with identical audience; merge or differentiate.                                             |
| **ForbiddenConfigurationSettingAudienceReview** | `bindSet`                         | A non-FE `ConfigurationSetting` newly gates by `audienceCriteria.geoConstraints` / `currencies` / `currency`                                                                | "Use the International Configuration System." Existing offenders are grandfathered.                              |
| **ForbiddenDefinitionChangeReview**             | `bindSet`                         | (a) `valueTypeLiteralString` differs base ↔ update; (b) `identifierType` differs and is **not** in `SAFE_TRANSITIONS`                                                      | Value type change → create a new setting. Identifier type → see safe-transitions matrix below.                   |
| **NonCompliantTypeReview**                      | `bindSet`                         | **New** non-`FE_` setting whose value type is `NON_COMPLIANT` (anything beyond primitives, Wire proto messages, compliant collections of those, or exactly `DurationValue`) | Reject `data class`, enum, `HashMap<Proto, _>`, `TreeMap`, `List<DurationValue>`, etc. Use a Wire proto message. |
| **DiffDetectionReview**                         | `RealFslSnapshotActions` (always) | Flags conflicts with pending changes from other open PRs (validated via `PendingSettingConflictPrStateValidator`)                                                           | "Another open PR is already changing this setting — rebase or land that one first."                              |
| **BaseSnapshotDistanceReview**                  | `RealFslSnapshotActions` (always) | Always added; advisory only                                                                                                                                                 | Yellow warning if `baseDistance > 0`. Suggest rebase if the diff looks wrong.                                    |

## `SettingIdentifierType` safe-change matrix (`SAFE_TRANSITIONS`)

`ForbiddenDefinitionChangeReview.kt:14–35` matches on the FQN of the
identifier-type class. Anything not listed is blocked. `null` on
either side is always forbidden.

| Allowed change                                                     |
| ------------------------------------------------------------------ |
| `RetailerToken` ↔ `RetailerTokenInSession`                        |
| `RetailerToken` → `RetailerTokenOrLoggedOutSessionToken` (one-way) |
| `BrandToken` ↔ `BrandTokenInSession`                              |
| `BrandToken` → `BrandTokenOrLoggedOutSessionToken` (one-way)       |
| `UserToken` ↔ `UserTokenInSession`                                |

Even when a transition is in the table,
`SettingValidatorImpl.verifyValidAudienceCriteriaForIdentifierType`
and `verifyNoIdentifierRequirements` run at apply time — e.g.
switching to `NoIdentifier` blocks **experiments** outright.

## Setting identity: name, not collection

A setting is identified by its globally unique `name`. FSL `Value`s,
diff and delete detection, pending changes, and every reviewer above
key on `name`. The collection's simple class name reaches two fields,
and neither is an identity:

- `FslSnapshot.Definition.collectionName`, which the proto documents as
  diagnostic only (`settings_metadata.proto`). No reviewer or validator
  reads it. A change only makes the settings CLI rewrite that setting's
  active-name row (`ActiveSettingNameRefresh`).
- `SettingEntry.sourceClass`, which the dev portal uses only to build a
  code-search link to the defining file (`SettingsResourceDetails.tsx`
  in `Faire/frontend`).

Moving a setting to another collection unchanged is safe, and the
`collectionName` change in the snapshot diff is expected. It breaks
only when the move changes something else:

- **Renaming in the same move** is a delete plus an add ("Setting
  deletes detected").
- **Defining the name in both collections** throws at registration
  (`toSetAndThrowOnDuplicateSettings`).
- **A value type nested in the old collection** (enum, data class)
  changes its FQN, so `valueTypeLiteralString` changes and
  `ForbiddenDefinitionChangeReview` fails with `VALUE_TYPE`.
- **The default `productArea`** (and so pod and pillar) comes from the
  collection. Set `productArea` explicitly on moved settings when the
  two collections differ.

## Apply-time and FSL-CLI rules

These don't run as `settings-boss` reviewers but still block the PR
or the Apply action:

- **FSL pairing
  (`SettingsFslValidator.validateNewSettingsIncludeFsl`).** New
  Definitions must have a matching FSL `Value` in **STAGING and
  PRODUCTION**. An FSL value with no Definition hard-fails earlier
  (`requireNotNull("definition for … cannot be found")`). Post-merge apply stops renewing the
  active-registry TTL for deleted settings but never deletes the DynamoDB value row —
  definition+FSL must be present-or-absent in any snapshot, but need not be deleted in the same PR.
- **Default value & nullability
  (`ValidateSettingConfigurationService`).** Proto-typed settings:
  Wire `ProtoAdapter` rejects unknown fields. Non-proto JSON: Gson
  - Kotlin `KType` nullability — `metadata.isValueNullable` and
    `KType.isMarkedNullable` enforced strictly.
- **`exposeToPages` / `serializeToClients`
  (`SettingsFrameworkMetadata.init`).**
  - `valueVisibility != PUBLIC` ⇒ `serializeToClients` must be
    empty (or only `EDGE`).
  - Cannot be `TESTABLE` **and** serialized to two different page
    contexts (retailer/visitor, brand, admin, help-center,
    Shopify-sales-channel, Shopify-integration,
    Shopify-product-sourcing, edge), except entries on the
    `VALID_CONFLICTING_CONTEXTS` allowlist
    (`SettingsFrameworkMetadata.kt:37–47`).
  - `SHOPIFY_SALES_CHANNEL` clients must use `BrandToken`.
- **Repo split (`SettingRepoValidator`).** FE settings must start
  with `FE_` (case-insensitive); the FE repo can only modify
  `FE_*`; the BE repo can only modify non-`FE_*`.
- **Multi-service registry (`RealMultiServiceConfigurationValidator` —
  Admin2 & `ApplyPrChangesAction` only).** POSTs the setting config to
  every registered service's `/api/setting/validate/configuration`
  (`ValidateSettingConfigurationService`) and OR-merges results (any
  `REJECTED` blocks). Runs **only** on Admin2 manual updates
  (`UpdateConfigurationAction.updateSetting`, `POST /api/setting`) and
  `ApplyPrChangesAction` (`POST /api/setting/apply-pr-changes`, for
  `UPDATE`/`EXISTING_MANUAL_OVERRIDE`). **Skipped** by the GitHub Apply
  button (`InternalApplyChangesAction`), post-merge FSL pushes
  (`ApplyMergedChangesAction`), and Eppo applies
  (`EppoFeatureFlagChangeApplicator`). Also note that
  `ValidateSettingConfigurationService` checks top-level nullability (and
  encoded proto unknown fields), so nested/collection unknown enum values
  that Gson maps to `null` under default `GSON_THROW_ON_INVALID_ENUM_VALUE=false`
  can still pass validation.

### Adjacent rules outside `settings-boss`

- **Detekt: `SettingsNotAllowedInCoreSettingsAndLargeCollections`**
  (`detekt-rules/src/main/kotlin/com/faire/detekt/internal/rules/SettingsNotAllowedInCoreSettingsAndLargeCollections.kt`).
  Backend CI **fails** if a new setting is added to
  `core-settings-settings` or other large-collection objects
  (subclasses of `ObjectSettingsCollectionDefinition`).
- **Segment / bucket name regex.** `^[a-zA-Z0-9_ .\-:≤≥]+$`. Backend
  CI **fails** if a new segment/bucket uses `<` / `>` / `=` instead
  of `≤` / `≥`. Existing offenders are baselined and not re-checked.

## `notifyAfter` rules

- Required on `FeatureToggleSetting` and `ExperimentSetting` (must
  be non-null).
- Must be null on `ConfigurationSetting` and `ServiceSetting`.
- Format `yyyy-MM-dd`, parsed in EST.
- No max-future-window enforced; past dates are accepted (used to
  tag the setting for downstream cleanup notifications).

## Gradual rollout (`GradualRolloutValidator`)

Stages must match a fixed pattern — `stages` cannot be customized.
As of `main`, `RolloutPattern`
(`core-settings-api/src/main/kotlin/com/faire/settings/dsl/RolloutPattern.kt`)
defines two values:

```kotlin
RolloutPattern.STANDARD = listOf(100, 1000, 10000)                 // 1% → 10% → 100%
RolloutPattern.GRANULAR = listOf(100, 500, 1000, 2500, 5000, 10000) // 1% → 5% → 10% → 25% → 50% → 100%
```

`GradualRolloutValidator.validateStandardStages` rejects any
`stages` value not in `RolloutPattern.entries` — both patterns are
accepted, anything else fails.

| Rule                                                                         | Failure                                                                                          | Notes                                                                                                                                                                       |
| ---------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Only **one** segment per setting may carry `rolloutStrategy`                 | `ApiException.badRequest` (`GradualRolloutValidator.validateOnlyOneSegmentHasRollout`)           | —                                                                                                                                                                           |
| **No** `rolloutStrategy` on a setting **CREATE** in non-`skipTrials` envs    | `ApiException.badRequest` (`GradualRolloutValidator.validateNoRolloutOnCreate`)                  | `skipTrials` envs: `STAGING`, `STAGING2`, `TEST`, `TOOLS2`, `ENVIRONMENT_UNKNOWN` (`SettingsBossUtils.kt:146–157`).                                                         |
| `stages` must equal a defined `RolloutPattern.stagesBps` exactly             | `ApiException.badRequest` (`GradualRolloutValidator.validateStandardStages`)                     | Either `STANDARD` (3 stages) or `GRANULAR` (6 stages) — listed via `RolloutPattern.entries`. Custom stages, partial patterns, wrong order all fail.                         |
| Only **one** setting per PR may have rollout                                 | `ApiException.badRequest` (`GradualRolloutValidator.validateOnlyOneSettingPerPrHasRollout`)      | Skipped in `skipTrials` envs.                                                                                                                                               |
| Production cannot have non-zero `trafficAllocationBps` while staging is `0%` | `validateSettings` (`SettingsFslValidator.validateProductionFollowsStaging`) — Bazel build fails | **Single-segment experiments only** (`size != 1` short-circuit). Configurations / feature toggles, settings without `experiment {}`, and multi-segment XPs are not covered. |
| `(app, platform)` pair must be unique inside a segment                       | `SettingValidatorImpl` apply-time                                                                | Catches duplicate min-version entries.                                                                                                                                      |
| Audience / mobile-min-version / default-flip vs ramp coupling                | **not validated**                                                                                | —                                                                                                                                                                           |

Trial duration is `GradualRolloutMetadata.TRIAL_DURATION_MINUTES`.
Manual abort on a PR aborts **all** trials for that PR.

**No `GradualRolloutReview` exists.** All gradual-rollout rules
above run **only at apply time**, not as part of the diff-time
`/api/v2/settings/review` reviewer fold.

## Manual override storage

Two distinct concepts share the word "override":

- **Per-identifier bucket overrides** — rows in the
  `setting_overrides` table, modeled by
  `backend/backend-settings/src/main/kotlin/com/faire/settings/DbSettingOverride.kt:17–39`
  (proto: `protos/src/main/proto/indigofair/settings.proto:1264–1269`,
  `SettingOverride`). Aggregated as `SettingOverrideMetadata`
  (`core/core-settings/src/main/kotlin/com/faire/settings/SettingOverrideMetadata.kt`);
  query helpers in
  `backend/backend-settings/src/main/kotlin/com/faire/settings/SettingOverrideQueries.kt:16–58`.
  HTTP surface: `GET /api/admin/setting/override-metadata?setting=<NAME>`
  → `GetSettingOverrideMetadataResponse{ settingName, totalCount,
countsByBucket }` (`SettingApi.kt:62–84`). Today only
  `ListActiveExperimentsAction.kt:34–78` surfaces them — line 72
  sets `isOverride = !settings.getOverrideBucketName(setting,
xpId).isNullOrBlank()`. The same surface for feature toggles and
  configuration settings has not shipped yet.
- **`SettingConfiguration.isManualOverride`** — a per-env boolean
  meaning "this env's value was applied by hand and main-build FSL
  should not stomp it." Set in `InternalApplyChangesAction.kt:146`
  (introduces `ChangeType.EXISTING_MANUAL_OVERRIDE`),
  `ApplyPrChangesAction.kt:192`, `UpdateConfigurationAction.kt:82`,
  `RevertToPreviousValueAction.kt:63`. Cleared by
  `DeleteManualOverrideAction.kt`. Distinct from per-identifier
  bucket overrides.

`settings-boss` has **no** dedicated reviewer or PR-comment path
for overrides today. The legacy `ReviewPrChangesAction` (which
previously emitted PR-comment warnings for `isManualOverride` on
experiment modification / deletion) has been removed; the entire
PR-review HTTP path is now `RealFslSnapshotActions.reviewSnapshotChanges`
plus the `FslSnapshotReview` set, neither of which inspect overrides.
Override visibility is the reviewer's job — the skill's "live manual
overrides" rule covers it for all setting types.

## Settings MCP surface

The MCP server source is **not in `Faire/backend`**
(`mcp-bot.faire.team`). The only tool names referenced by agent
profiles in this monorepo
(`.agent-profiles/agents/setting_review.yaml`,
`setting_cleanup.yaml`) are `fetch_setting_configuration`,
`find_setting_usages`, and `query_setting_metadata`. Whether any of
them currently expose override status (per-identifier rows or
`isManualOverride`) is **best-effort** until a dedicated tool ships.
Reviewers should fall back to the override-metadata HTTP path or
ask the author directly.

## Backend Buildkite (`backend/.buildkite`)

| Step                                                                         | Command / source                                                   | Purpose                                                                                                                                                                                                                                                                               | Mode                                                         |
| ---------------------------------------------------------------------------- | ------------------------------------------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------ |
| `:hammer_and_wrench: Build FSL`                                              | `.buildkite/pipeline-build-fsl.yml:6` → `pipelines/fsl/build.sh`   | `bazel build //:settings_fsl_snapshot` (incl. `validateSettings`); upload PR snapshot; **fires reviewers** via `POST /api/v2/settings/review`                                                                                                                                         | hard-fail                                                    |
| `:gear: Process FSL Updates`                                                 | `pipeline-build-fsl.yml:61` → `ci_bazel_utils process_fsl_updates` | Diff vs merge base; `compare-fsl`; upload `fsl_snapshot.binpb.gz`                                                                                                                                                                                                                     | hard-fail                                                    |
| `:rocket: Push FSL to staging / staging2 / prerelease / production / tools2` | `pipeline-build-fsl.yml` inline `command:` (no shared script)      | Checkout skipped (`kubernetes.checkout.skip`); downloads the `settings_updater_cli.jar` + `dd-java-agent.jar` deploy jars built and uploaded by `ci_bazel_utils process_fsl_updates`'s `upload_settings_updater_cli()`, and runs them directly via `java -jar` instead of `bazel run` | hard-fail; gated `branch == main` or label `fsl-test-update` |

There are **no soft-fail** settings steps in backend.

## Cleanup-agent classifications

The `setting_cleanup` agent profile classifies each reference to the
setting being cleaned up:

| Classification | Trigger                                               | Agent action                                             |
| -------------- | ----------------------------------------------------- | -------------------------------------------------------- |
| `SIMPLE`       | Plain `settings.get(NAME)` read                       | Replaces inline with the production value.               |
| `CONDITIONAL`  | `if` / `when` branch gated by a boolean read          | Collapses to the surviving branch.                       |
| `COMPLEX`      | Multi-value, split segments, or unknown prod value    | Bails out — leaves the reference untouched.              |
| `TEST`         | Test-side reads / fixtures                            | Replaces with the prod value.                            |
| `CONFIG`       | Configuration plumbing (DI, builders, factory wiring) | Rewrites the wiring; the unsafe slice is left to humans. |

The agent does not handle cross-repo reads, `exposeToPages` /
`serializeToClients` flips, or renames disguised as removals.

The four-stage lifecycle vocabulary (`CONFIGURATION_ACTIVE`,
`STILL_REFERENCED_LAUNCHED`, `STILL_REFERENCED_UNLAUNCHED`,
`READY_FOR_REMOVAL`) is the agent's internal taxonomy and is not
encoded in `settings-boss`.

---

_Reference verified against `Faire/backend@main` on 2026-04-29; setting identity section verified on 2026-11-18; multi-service apply-validation paths verified on 2026-12-14; deletion semantics verified on 2026-12-17._
If any code referenced above changes shape (renames, additions,
removals), open a follow-up PR updating both this reference and
[settings-review-backend](../../settings-review-backend/SKILL.md). Bump
`metadata.version` (keeping `metadata.id` constant) in
[faire-settings-backend](../SKILL.md) when editing this reference and in
[settings-review-backend](../../settings-review-backend/SKILL.md) when
editing review rules.
