---
name: settings-review-backend
description: >
  Review settings PRs in `Faire/backend`. Use when a PR adds, modifies,
  or deletes a setting (`*Setting.kt`, `*ConfigurationModule.kt`,
  `settings.get*` calls, FSL changes), when a settings PR has failed
  CI and needs a faster human-readable diagnosis, or when reviewing a
  setting cleanup / removal. Trigger phrases: "review this settings
  PR", "is this setting deletion safe", "what's wrong with my FSL
  change", "settings cleanup review".
disable-model-invocation: true
metadata:
  id: 6e2cef6b-1c1b-4671-be16-919af0804c86
  version: 11
  product_area: AI_TOOLS
file_review_triggers:
  - "**/*Setting.kt"
  - "**/*Settings.kt"
  - "**/*ConfigurationModule.kt"
  - "**/SettingApi.kt"
content_review_triggers:
  - "settings\\.get.*"
  - "settingsValues\\."
  - "MultiServiceSettingRegistry"
  - "rolloutStrategy\\("
  - "testSegment\\("
---

# Settings review (backend)

Backend-only review rules for settings PRs in `Faire/backend`. Each rule is
**what to check + the action**.

- **Shared review protocol:** follow the shared `faire-settings` skill
  (`references/review.md`, mounted alongside this skill by Faire Review) for
  base review protocol (scope, PR intent, grounding), generic rollback checks,
  and output formatting. When running standalone without `faire-settings`
  mounted: scope strictly to the named diff/PR, read the PR title/body/commits
  and do not file intended changes as bugs, ground findings on quoted changed
  lines, follow any caller output schema verbatim (no extra prose), or format
  standalone findings with `high`/`medium`/`low` severity, `path:line`,
  quoted change, scenario, and optional **Fix.**, ending with
  `**Summary.** <H> high, <M> medium, <L> low. Areas: <...>.` (**No findings**
  is valid).
- **Framework internals:** load
  [framework-internals.md](../faire-settings-backend/references/framework-internals.md)
  only when authoring or maintaining a rule here.

## Out of scope — do NOT comment

This skill reviews **setting definitions, FSL config, rollout/identifier
metadata, and removal/rollback discipline** — nothing else. A setting name
appearing in the diff does **not** put the surrounding code in scope. The
following were posted repeatedly and rejected; leave them to
`review-logic-correctness` / `kotlin-review` / CI:

- **General business logic that merely reads a setting** — a denylist that
  isn't exhaustive, an image-crop prefix, a transaction split, a banner-color
  override, an event consumer missing a source marker, a feature gate that
  `getOrThrow()`s before short-circuiting, or **application-data** backfill the
  _feature_ needs after a rename. The fact that the code is near
  `settings.get(...)` is not enough; the finding must be about the setting's
  **definition or rollout**, not what the feature does on a setting that still
  exists. (Setting-state continuity on a rename — stranded FSL rollout, live
  manual overrides, or an identifier/value-type change — **is** in scope; see
  _Cleanup PR review → Renames disguised as removals_.) On a **removal/cleanup**
  PR, read-site correctness — a wrong inlined literal or the wrong surviving
  branch after the setting is deleted — **is** in scope per _Cleanup PR review_;
  the exclusion covers logic critiques on settings that still exist, not
  verifying that a removal preserved behavior.
- **`settings-boss`'s own application logic** — its webhook handlers, check-run
  refresh, button-state, DI flag defaults (`settings_boss/...Action.kt`,
  `GithubCheckRunService.kt`, etc.). Reviewing the settings _tool's_ behavior is
  not reviewing a settings _PR_.
- **PR-description wording** — "the PR description doesn't document X",
  "consider updating the PR description", "the PR body is ambiguous", or "the
  cross-client verification isn't documented". Missing or imprecise
  documentation is never a finding; the skill never requires PR-body prose as a
  gate. Review the **code/config**, not the prose.

## No speculative or "go verify" comments

- Do not hedge between "the code is wrong" and "maybe the PR description is
  wrong" (e.g. "Verify whether traffic should ramp up _or if the description
  needs adjustment_"). If there is a concrete, diff-visible defect, **assert its
  effect** ("at `ZERO_PERCENT` the feature never becomes visible in prod"); if
  there isn't, say nothing.
- Do not post "Verify ...", "Consider ...", or "Confirm ..." comments whose
  substance is asking the author to go check something you have not checked.
- **One comment per setting/contract per PR** — never repeat the same finding
  across lines or files.

A **dark launch at 0% / `ZERO_PERCENT`** is normal and expected. Only flag a
dead-at-0% feature when the PR's stated intent is to launch it **now** and no
follow-up rollout is mentioned — not whenever traffic is zero.

## What this skill catches

Most settings rules are eventually enforced by `settings-boss`
reviewers, apply-time validators, or the Bazel FSL build. **Do not
wait for CI** — every rule below is diff-visible, so apply it from
the diff alone before CI completes (or in addition to CI when the
rule has a known scope gap, e.g. `validateProductionFollowsStaging`
covers single-segment experiments only).

Three reasons review-time rule checking adds value beyond CI:

- **Faster feedback.** Author fixes the PR in one review cycle
  instead of waiting for the FSL build → red check → re-push.
- **Coverage gaps.** Several rules in the **Pre-flight checklist**
  below are partially or fully unenforced by CI — the reviewer is the
  only check.
- **`break-glass` bypass.** A PR with the `break-glass` label causes
  `settings-boss` to skip every reviewer and return empty. Treat
  green check runs as meaningless and re-apply every rule below
  manually. Always call out in your review that you ran the rule set
  by hand.

For where each rule is enforced (validator class, file:line, exact
exception thrown), load
[framework-internals.md](../faire-settings-backend/references/framework-internals.md)
on demand.

## Pre-flight checklist

Each line is a diff-visible check; quote the line in the finding.

- New `*Setting.kt` value has a matching `*ConfigurationModule.kt`
  (`setting(NAME) { … }`) — otherwise the FSL pairing check
  (`SettingsFslValidator.validateNewSettingsIncludeFsl`) hard-fails
  the Bazel Build FSL step.
- **New enum value referenced by an existing setting's FSL values
  (deploy-ordering gate, HIGH).** If the same PR both **adds a new
  enum constant** and **references it in FSL / the `settingsValues`
  source set** (`*ConfigurationModule.kt`, by constant or by name
  string) of a setting that **already exists on main**, for any
  environment, file a HIGH finding. If every FSL reference to the new
  constant belongs to a setting whose definition is itself new in this
  PR, do **NOT** file — that is the net-new exception below, not a
  weaker version of this gate. Proto-generated enums (`*.proto` →
  Wire `enum class`) and hand-written Kotlin enums are **equally
  affected** — settings values deserialize through Gson by enum _name_
  (`EnumValueCheckTypeAdapterFactory` in `core-gson` matches any
  `isEnum` type), so proto unknown-enum tolerance does not apply.
  Mechanism: FSL values are applied by settings-boss **when the PR
  merges**, decoupled from binary deploys. Every running consumer then
  deserializes the new value against the enum compiled into its
  **currently deployed** binary; an unknown name is silently mapped to
  **`null`** (logged as `Invalid enum value '<X>' … Treating as null`;
  it only throws when `GSON_THROW_ON_INVALID_ENUM_VALUE` is
  on), and the null lands in a non-null Kotlin type — every consumer
  of the setting NPEs until the code deploy completes, and any other
  service reading the setting (`MultiServiceSettingRegistry`, generated
  clients) stays broken until it picks up the new enum. This shipped a
  SEV1 (2026-08-07, PR #286170): five settings referenced a
  `QueueItem.Type` proto value added in the same PR, and nine job
  handlers NPE'd for ~80 minutes. A quiet apply on prerelease/staging
  is **not** evidence of safety — in that incident both applied 30
  minutes earlier without logging anything. No apply-time validator or CI check
  covers this today (GitHub Apply, post-merge pushes, and Eppo applies skip
  `RealMultiServiceConfigurationValidator`, and `ValidateSettingConfigurationService`
  only checks top-level nullability); the reviewer is the only gate. The same
  deploy-before-use hazard applies to **manual overrides** (Admin2/UI/API) —
  never enter an undeployed enum constant on an existing setting before every
  consumer deploys it. To check from the diff alone: for each enum constant
  added in the diff, grep the changed `*ConfigurationModule.kt` /
  `settingsValues` hunks for the same identifier.
  **Required fix:** split the PR — land and fully deploy the enum constant
  first (including every consumer service), then reference it in FSL or a
  manual override in a follow-up. Compiled defaults in `*Setting.kt`
  (`defaultValue` / `defaultTestValue`) ship atomically with the enum and may
  stay in the first PR; only applied FSL values and manual overrides need the
  split. For frequently evolving keyed settings, an optional design alternative
  is a string-keyed map (`Map<String, ...>` or proto `map<string, ...>`) whose
  readers skip unknown keys.
  **Exception — net-new setting (do NOT file):** if the setting
  definition itself is added in the same PR (the setting key does not
  exist on main — check with `git diff main`; the definition may live
  in any collection file, `*Setting.kt` or `*Settings.kt`), the
  deploy-ordering gate does not apply to **that setting's own FSL
  values**, even when the PR also adds the enum. The exception is
  per-setting, not per-PR: if the same PR also references the new enum
  constant in an **existing** setting's FSL, the gate still fires for
  that existing setting — its already-deployed readers lack the
  constant and deserialize it as null.
  Settings reads are definition-driven pulls: the client fetches
  and deserializes a value only for setting names present in its own
  compiled-in metadata (`CoreSettingsProvider.bulkSelectBuckets` keys
  segment lookups by `metadata.toSettingName()`), so a binary that
  predates the PR has no definition, never requests the value, and
  cannot NPE on it. Every binary that does know the setting also
  carries the enum, because they ship together. The SEV1 pattern
  requires an **existing, already-deployed** setting definition whose
  readers receive a value naming an enum constant they lack. Flagging a
  fully net-new setting+enum+FSL PR is a known false positive
  (PR #284349, `MULTI_LOCATION_INVENTORY_MIGRATION_PHASE_260727`).
  Key-reuse caveat: "new" means the key never existed, not merely
  absent from today's `main`. If the PR re-adds a recently deleted
  setting name (check with `git log -S '<NAME>' --oneline -- '*.kt'`),
  treat it as existing — binaries deployed before the deletion still
  carry the compiled definition and will pull the re-published value.
  When applying the exception, add a non-blocking note: once this
  setting is live, ramping to a _future_ new enum constant will need
  the deploy-before-FSL split above.
- `notifyAfter` set on `FeatureToggleSetting` /
  `ExperimentSetting`, **null** on `ConfigurationSetting` /
  `ServiceSetting`. Format `yyyy-MM-dd` (parsed in EST). Past dates
  are accepted; treat them as a cleanup signal, not a finding.
- `defaultValue` type matches FSL `singleValue { … }`; the
  value-type literal is unchanged across base ↔ update
  (`ForbiddenDefinitionChangeReview` blocks otherwise).
- `FeatureToggleSetting` / `ExperimentSetting` `defaultTestValue`
  must be set **and must not equal `defaultValue`** — enforced at
  setting initialization by `maybeCheckDefaultValueAndTestValue`
  (`core-settings-api/.../SettingDefinitionException.kt:86–102`,
  called from `AbstractSettingDelegate.kt:52`). Any unit /
  component / integration test (or local boot) that touches the
  setting throws `SettingDefinitionException` and logs
  `[<NAME>] Failed to initialize setting: <TYPE> setting [<NAME>]
shouldn't have the same defaultValue and defaultTestValue`. Set
  `defaultTestValue` to the expected post-rollout production value
  (the value the experiment / toggle would carry if it launches).
  Exceptions:
  - Name listed in
    `core-settings-api/src/main/resources/settings/same_default_value_and_test_value_baseline.txt`
    — legacy grandfathered allow-list. Do **not** add new entries;
    allow-listed settings are also held to the **inverse** check
    (the two values must remain equal, or
    `maybeCheckDefaultValueAndTestValue` throws "doesn't have the
    same defaultValue and defaultTestValue, please remove it from
    the allow list").
  - Setting defined inside a collection annotated `@TestSetting`
    (the check short-circuits via `hasAnnotation<TestSetting>()`).
- `identifierType` change is in `SAFE_TRANSITIONS` (matrix below);
  else block as "create a new setting." Even when the change is in
  the table, switching to `NoIdentifier` blocks experiments at
  apply time.
- **`testSegment` on a `NoIdentifier` setting.** `testSegment` exists
  only so a per-identifier setting-bucket override can force a caller
  into that segment ("Users will only fall into this segment if a
  setting bucket override forces them into it." —
  `SettingDsl.testSegment` doc, `core-settings-api/.../dsl/SettingDsl.kt`).
  Overrides are rows in `setting_overrides` keyed on a non-null
  `identifier` column (`DbSettingOverride.kt`); a `NoIdentifier`
  setting has no per-caller identifier for an override to attach to,
  so the segment can never be entered — it ships as dead
  configuration. `verifyNoIdentifierRequirements`
  (`core-settings-validation/.../SettingValidatorImpl.kt:250`) only
  rejects `segment.experiment != null` on a `NoIdentifier` segment; a
  plain `testSegment { directValue { … } }` carries no `experiment`
  and passes CI silently, so the reviewer is the only gate. Flag any
  PR that adds a `testSegment(...)` block to a segment whose setting's
  `identifierType` is `NoIdentifier`: "`<NAME>` is `NoIdentifier`;
  `testSegment` segments only activate via a per-identifier bucket
  override, which `NoIdentifier` settings cannot receive. Either give
  the setting an identifier type or remove this segment."
- One owner per setting; cross-service reads use
  `MultiServiceSettingRegistry`.
- New settings belong in the owning service's `*-settings` module,
  not in shared / "large collection" settings files. Flag in
  review when you see a new setting added to:

  - `core-settings-settings/**` or
    `core-mobile-settings/.../MobileAppsSetting.kt` — the two
    paths currently scoped by detekt rule
    `SettingsNotAllowedInCoreSettingsAndLargeCollections`
    (`active: false` during the detekt 2.0 upgrade); **or**
  - any other large / shared `ObjectSettingsCollectionDefinition`
    file that has accumulated cross-cutting settings, even if it
    isn't in the rule's `includes` list. The "large collection"
    half of the rule's name is the principle to enforce, not the
    `includes` list, which is updated by hand as files cross a
    subjective size threshold.

  Ask the author to move the setting to the owning service's
  `*-settings` module; `@Suppress` is not an acceptable resolution
  (`AGENTS.md`: "DO NOT EVER add annotations like `@Suppress`").

- New non-`FE_` setting uses primitive / Wire proto / compliant
  collections / exactly `DurationValue` only (`NonCompliantTypeReview`).
- `valueVisibility != PUBLIC` ⇒ `serializeToClients` empty (or
  `EDGE`). `SHOPIFY_SALES_CHANNEL` clients ⇒ `BrandToken`. No
  `TESTABLE` setting on two page contexts unless on
  `VALID_CONFLICTING_CONTEXTS`
  (`SettingsFrameworkMetadata.kt`).
- Segment / bucket names use `≤` / `≥`, not `<` / `>` / `=`. Backend
  CI fails on a regex check for new entries; existing offenders are
  baselined.
- **Gradual rollout (catch before Apply 1%).** No diff-time reviewer
  exists; rollout rules fire only at apply time
  (`GradualRolloutValidator`). **Scope: every rule below keys on the
  `rolloutStrategy` field only** — `GradualRolloutValidator` reads
  `it.experiment?.rolloutStrategy != null`, and `rolloutStrategy` is
  populated _exclusively_ by an explicit `rolloutStrategy(<pattern>)`
  call in the FSL DSL (`CustomExperiment.kt:33`, which also forces
  `traffic = 100%`). A segment is **not** rollout metadata and must
  **not** be flagged just because it uses `partialBooleanRollout`,
  `partialRollout`, or `experiment { traffic = … }` — those set
  `experiment.traffic`, leaving `rolloutStrategy` null. In
  particular, a fresh `partialBooleanRollout { traffic = ZERO_PERCENT }`
  on CREATE is fine; it carries no `rolloutStrategy`, so
  `validateNoRolloutOnCreate` short-circuits. Grep the changed FSL for
  the literal `rolloutStrategy(` before raising any rollout finding.
  Walk every changed segment and flag if any of these hold:
  - `stages` does not match a defined `RolloutPattern.stagesBps`
    exactly. As of `main`, the two patterns are
    `STANDARD = listOf(100, 1000, 10000)` (1% → 10% → 100%) and
    `GRANULAR = listOf(100, 500, 1000, 2500, 5000, 10000)`
    (1% → 5% → 10% → 25% → 50% → 100%) in
    `core-settings-api/src/main/kotlin/com/faire/settings/dsl/RolloutPattern.kt`.
    Custom stages, partial patterns, or wrong order all hard-fail
    (`GradualRolloutValidator.validateStandardStages` uses
    `RolloutPattern.entries` — anything not in that list is
    rejected).
  - More than one segment in the same setting carries
    `rolloutStrategy`.
  - More than one setting in the same PR carries `rolloutStrategy`.
  - `rolloutStrategy` is on a setting **CREATE** in a non-`skipTrials`
    env. The `skipTrials` extension property
    (`settings-boss/.../SettingsBossUtils.kt`) returns **`true` for
    `STAGING`, `STAGING2`, `TEST`, `TOOLS2`, and `ENVIRONMENT_UNKNOWN`**;
    the rule fires in `PRERELEASE` and `PRODUCTION`. In-code
    comments still abbreviate to "TOOLS2/STAGING/TEST" — rely on the
    extension property, not the comments.
- **Prod-on / staging-off guardrail.** Walk the diff for both envs
  and file a finding when staging is at 0% / off while prod is
  being lit up. CI hard-fails this only for **single-segment
  experiments**
  (`SettingsFslValidator.validateProductionFollowsStaging`) — config
  settings, feature toggles, and multi-segment XPs are the
  reviewer's job. If staging isn't in the diff, fetch it via the
  settings MCP (`fetch_setting_configuration` /
  `query_setting_metadata`) before approving.
- **Live manual overrides.** Two distinct concepts share the word
  "override":
  - **Per-identifier bucket overrides** — rows in the
    `setting_overrides` table (`DbSettingOverride.kt`). Aggregate
    stats are exposed by `GET /api/admin/setting/override-metadata?setting=<NAME>`
    → counts grouped by bucket (`SettingApi.kt:62–84`).
  - **`SettingConfiguration.isManualOverride`** — a per-env boolean
    meaning "this env's value was applied by hand and main-build
    FSL should not stomp it"
    (`InternalApplyChangesAction.kt:146`).
    Before approving any PR that **modifies or deletes** a setting,
    call the settings MCP and check both kinds. List any in a comment;
    for deletion PRs default to blocking until they're cleared. MCP
    visibility is best-effort today — if it returns nothing, fall back
    to the override-metadata HTTP path or ask the author directly.

## `SettingIdentifierType` safe-change matrix (`SAFE_TRANSITIONS`)

From
`settings-boss/src/main/kotlin/com/faire/settings_boss/reviews/ForbiddenDefinitionChangeReview.kt:14–35`.
Anything not listed is blocked. `null` on either side is always
forbidden.

| Allowed change                                                     |
| ------------------------------------------------------------------ |
| `RetailerToken` ↔ `RetailerTokenInSession`                        |
| `RetailerToken` → `RetailerTokenOrLoggedOutSessionToken` (one-way) |
| `BrandToken` ↔ `BrandTokenInSession`                              |
| `BrandToken` → `BrandTokenOrLoggedOutSessionToken` (one-way)       |
| `UserToken` ↔ `UserTokenInSession`                                |

Even when the change is allowed, switching to `NoIdentifier` blocks
experiments at apply time
(`SettingValidatorImpl.verifyNoIdentifierRequirements`).

## Cross-client cleanup gate

A backend setting (definition, FSL entry, `serializeToClients` flip,
or proto field) **must not** be removed while any client surface
still references it. Settings-boss only emits a green advisory on
deletes — the reviewer is the gate. Verify references via the
settings MCP (`find_setting_usages` / `query_setting_metadata`).

> **Posting bar (read first):** Only comment when you have **confirmed a live
> reference** and can quote it — a `find_setting_usages` hit or a concrete
> `repo/file:line`. **"The PR description doesn't document the cross-client
> verification" is not a finding** and must never be posted; it was the single
> most-rejected comment from this skill. If you cannot run the MCP check, stay
> silent rather than nag about missing documentation. A removal PR with no
> confirmed live reference gets **no comment**, even if the verification is
> undocumented.

Surfaces that may reference a setting:

- `Faire/frontend` — `useSetting(...)`, `getSettingFactory(...)`,
  `IFrontendSetting` import, `*.fsl.ts` reference,
  `window.settingsValues[<NAME>]`.
- `Faire/ios` — `SettingName(<key>)`, typed `SettingsReader`
  accessor, `getProtoType(<NAME>)`.
- `Faire/android` — `IUserSetting` entry whose `toString()` matches
  the BE name; every `UserSettingsRepository.get*Setting(<entry>, …)`
  caller.
- AI coding agent / autonomous tooling repos that hard-code the
  setting name.
- Any other repo or service reading via
  `MultiServiceSettingRegistry`, generated client, or raw
  `GET /api/setting/*`.

**Reviewer protocol on a removal PR:**

1. Quote the deleted line(s); extract the setting name string.
2. Call `find_setting_usages` to enumerate live references across
   surfaces.
3. Call `fetch_setting_configuration` / `query_setting_metadata`
   and check for active manual overrides. If any exist, list them in
   a comment and block the PR until they're cleared.
4. Block **only** when a reference is **confirmed live** (quote the
   `find_setting_usages` hit / `file:line`). If the check returns nothing or
   you cannot run it, do **not** comment — unverifiable ≠ a finding.
   > "Don't remove this setting yet — `<NAME>` is still referenced
   > in `<repo>` (`<file:line>` or `find_setting_usages` result).
   > Per `settings-review-backend` cross-client cleanup gate, remove all
   > client reads first, land those PRs, then re-open this removal."
5. Acceptable safe-default: every client falls back to a documented
   default that already equals the production value, stated in the
   PR.

**Removal order across surfaces:** cross-repo reads first, then the backend surface — for
backend-only settings, definition+FSL must be deleted together in the same snapshot, but one PR
is recommended; don't demand splitting or combining. Stage only client-exposed removals (client
reads and `serializeToClients` flips first, per `faire-settings` `cleanup.md`), then
definition+FSL together, then proto field.

## Cleanup PR review

Cleanup PRs delete a setting and inline its production value at
every read site. Walk every removed read site and classify it
before approving.

| Kind          | Shape in the diff                                                                              | Reviewer must verify                                                                                                                                                                |
| ------------- | ---------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `SIMPLE`      | Plain `settings.get(NAME)` read replaced inline with a literal.                                | No separate check — trust the inlined literal unless a pitfall below applies.                                                                                                       |
| `CONDITIONAL` | `if` / `when` branch gated by a boolean read; the diff collapses to one branch.                | The surviving branch matches the prod value (else "wrong branch preserved").                                                                                                        |
| `TEST`        | Test fixture / assertion that read the setting; replaced with a literal.                       | No remaining test still asserts the dropped branch.                                                                                                                                 |
| `CONFIG`      | Configuration plumbing (DI, builders, factory wiring) where the setting controls construction. | The DI / factory wiring still compiles **and** the surviving path is exercised by tests.                                                                                            |
| `COMPLEX`     | Multi-value setting, split segments, unknown / variable prod value, or anything not above.     | The inlined value(s) reproduce the prod value for **every** segment/cohort, not just one. If the variable/unknown value can't be reproduced in code, the setting is left untouched. |

Cleanup-PR pitfalls (must be covered before approval):

- **Cross-repo reads** — frontend / iOS / Android / agentic tooling
  references. Apply the cross-client cleanup gate above.
- **`exposeToPages` / `serializeToClients` flips** — even a clean
  backend cleanup silently degrades clients still reading the value.
  Flag if a serialized client was removed without the matching
  client-side removal landing first.
- **Renames disguised as removals** — drop + add of similar names.
  Treat as a forbidden value-type / identifier-type change.
- **Live manual overrides on deletion** — block until cleared.

The four-stage cleanup-agent vocabulary
(`CONFIGURATION_ACTIVE`, `STILL_REFERENCED_LAUNCHED`,
`STILL_REFERENCED_UNLAUNCHED`, `READY_FOR_REMOVAL`) is internal
taxonomy, not validator state. Do not use it in findings.

## Backend rollback symmetry

In addition to the generic rollback checks in `faire-settings` (`references/review.md`):

- **Wrong base branch.** Confirm the PR's base branch matches where the original
  change is live (for example, a hotfix/release branch vs. `main`); if the PR
  metadata does not identify it, ask the author to confirm in a comment rather
  than guessing.

- **Partial revert.** The PR removes the FSL change but leaves the
  Kotlin definition behind (or vice versa). Reverts must restore
  the same symmetry the original PR touched.
- **Stale identifier-type rollback.** Reverting an `identifierType`
  change must still satisfy `SAFE_TRANSITIONS` going the other
  direction; if it doesn't, the revert needs a new setting.
- **Cross-client revert.** A backend revert that flips
  `serializeToClients` back on must be paired with the corresponding
  frontend / iOS / Android reverts (or the original code paths
  still being live). Use `find_setting_usages` to see if downstream
  reverts are needed.
- **`break-glass` revert.** If the PR being reverted carried the
  `break-glass` label, every reviewer was bypassed; the revert PR
  must not also carry that label unless the rollback genuinely
  needs to skip the same checks.

## What is **not** enforced (don't false-positive)

- Date suffix `_YYMMDD` on setting name — convention only.
- `ALL_CAPS_WITH_UNDERSCORES` setting names — convention only.
- `…ConfigurationModule` naming — convention only.
- 4-stage cleanup lifecycle vocabulary — internal taxonomy only.
- Auxiliary review-bot labels (`EXPOSED_SETTING_RENAMED`,
  `EXPOSED_SETTING_REMOVED`, `WRONG_BRANCH_PRESERVED`,
  `COMPLEX_SETTING_NOT_PROTO_TYPED`) — surfaced by a separate review
  bot; not this skill's job.

---

_Rule prose verified against `Faire/backend@main` on 2026-12-17._
_When you change a referenced file (renames, line shifts, removed
classes), regenerate the file:line citations and bump
`metadata.version`._
