---
name: faire-settings-backend
description: >
  Create, configure, roll out, investigate, or clean up/remove backend settings (feature flags,
  feature toggles, experiments, configuration values) in `Faire/backend`. Use for `notifyAfter`,
  `exposeToPages`, Kotlin/FSL definitions, `EXPERIMENT_CONCLUDED` / cleanup override checks, mobile
  consumer detection, deploy-ordering gates, Bazel commands, rollout analysis/notebooks, incident
  correlation, framework internals, trial optimization, or `settings-review-backend`.
use_in_faire_review: false
metadata:
  id: befd6090-e926-41f4-b32c-f5c85c977b98
  version: 9
  product_area: SETTINGS
---

Owns `Faire/backend`-local Settings mechanics and routed references. Cross-platform lifecycle,
environment-map, code-mapping, and assignment-triage workflows live in the shared `faire-settings`
skill (`default-eng`); this skill owns backend-local mechanics directly without delegating back.

> **Updating Settings guidance:** Put common cross-platform Settings guidance in `faire-settings`
> (`plugins/default-eng/skills/faire-settings/` in `Faire/shared-eng`), not here. Keep this
> platform skill strictly for `Faire/backend`-local details.

## Kotlin Definitions & FSL Configuration

Follow `faire-settings` (`default-eng`) for setting types, initial OFF vs. kill-switch ON policy,
environment inheritance, and no-secrets rules. Backend specifics:

- **Types & constants:** `FeatureToggleSetting`, `ConfigurationSetting`, `ExperimentSetting`
  (`NoIdentifier` forbidden), `ServiceSetting` (by pod name). Use `private const val` for fixed
  constants. Never put secrets in Settings; use `ConfigVar`.
- **Naming (`SettingDefinitionException.kt`):** `FeatureToggleSetting` and `ExperimentSetting`
  **require** a `_YYMMDD` date suffix (e.g., `ENABLE_NEW_CHECKOUT_260130`). `ConfigurationSetting`
  and `ServiceSetting` (both `SettingType.CONFIGURATION`) **must not** have a date suffix (e.g.,
  `_YYMMDD`) — adding one throws `SettingDefinitionException`.
- **Definition + FSL pair:** Ship `*Setting.kt` + `*SettingConfigurationModule.kt`
  (`SettingEnvironmentCollector` resolves env inheritance; add explicit
  `prerelease { singleValue { ... } }` when verifying in `*_prerel` / `staging.faire.dev`).

### Deploy-ordering and rollout safety gates

- **New enum constants (SEV1):** Never reference a newly added Kotlin/Wire enum constant in an
  **existing** setting's FSL **or a manual override** (Admin2 / UI / API) until every consumer
  service has deployed the enum. Both PR FSL applies and manual overrides reach already-running pods
  before code deploy; Gson (`EnumValueCheckTypeAdapterFactory`) maps unknown constants to `null`
  (NPE), and nested/collection unknown enum values or keys are not reliably caught by
  `ValidateSettingConfigurationService`. Land and deploy the enum across all consumers first, then
  reference it in FSL or a manual override (only a brand-new setting key may ship together in a PR).
  For settings whose keys evolve frequently across deploys (such as keyed maps), consider a
  string-keyed map (`Map<String, ...>` or proto `map<string, ...>`) whose readers skip unknown keys
  so new keys remain forward-compatible across rolling deploys.
- **`rolloutStrategy(...)`:** Forces `traffic = ONE_HUNDRED_PERCENT`; supports only
  `RolloutPattern.STANDARD` (`1% → 10% → 100%`) and `GRANULAR` (`1% → 5% → 10% → 25% → 50% → 100%`);
  max one segment per setting and one setting per PR; forbidden on CREATE in `PRERELEASE` /
  `PRODUCTION` (plain `partialBooleanRollout` without `rolloutStrategy` is valid on CREATE). Never
  roll out `production` while `staging` is 0%.

## Setting Placement

**Look at the code changes** to decide where to place the setting:

1. **Single project** (e.g., changes in `catalogs-products`):

   - Add to the feature's `settings/` folder, for example `catalogs/src/main/kotlin/com/faire/catalogs/products/settings`
   - Use existing similar collection OR create new collection

2. **Multiple projects in same domain** (e.g., changes across `catalogs-*`):

   - Add to a higher-level location like `com.faire.catalogs.settings` in `catalogs`

3. **Avoid `core/` projects** when possible:
   - Causes dependencies across services; never add new settings to `core-settings-settings/**`,
     `core-mobile-settings/.../MobileAppsSetting.kt`, or other large shared collections (never add
     `@Suppress`).
   - Scaffold a new `*-settings` project via `python3 scripts/new_project.py` when none exists.

**Infer from context**: Look at the current code changes to determine placement.
Only ask if changes span unrelated domains or placement is unclear.

## Identifier Types

See `com.faire.settings.definitions.SettingIdentifierType` for more details as needed.

| Identifier                          | Use For                                                                     |
| ----------------------------------- | --------------------------------------------------------------------------- |
| `NoIdentifier` / `Unit`             | Site-wide config (no per-user override, no gradual rollout, no experiments) |
| `RetailerToken`                     | Per-retailer                                                                |
| `BrandToken`                        | Per-brand                                                                   |
| `SessionToken`                      | Logged-out users                                                            |
| `RetailerTokenInSession`            | Retailer experiments (requires session)                                     |
| `RetailerTokenOrLoggedOutInSession` | Both logged-in + logged-out retailers                                       |

**Infer from code context first**:

- Code uses `retailerToken` → `RetailerToken`
- Code uses `brandToken` → `BrandToken`
- Code is in a Job/Task → use `*Token` (not `*InSession`)
- Code checks session/request context → `*InSession` variants OK
- Site-wide config with no user variation → `NoIdentifier`

**Ask only when ambiguous** (e.g., unclear who is affected, A/B test vs simple toggle)

**Identifier-type transitions (`SAFE_TRANSITIONS`)**: Changing an existing setting's
`identifierType` is blocked unless the exact directional pair is in `SAFE_TRANSITIONS` (otherwise
create a new setting). **Do not guess from memory** — read
[references/framework-internals.md#settingidentifiertype-safe-change-matrix-safe_transitions](references/framework-internals.md#settingidentifiertype-safe-change-matrix-safe_transitions)
before approving, rejecting, or editing any `identifierType` change.

## Client Exposure (`exposeToPages`) — decide for every new setting

`exposeToPages` controls which web pages and mobile apps receive the setting's value. Without it, the
value is backend-only and frontend / iOS / Android code cannot read it. Adding it later costs a
follow-up PR, so **decide the exposure for each new setting while creating it**. Omit it only after
deciding the setting is backend-only, not because the parameter is optional.

1. **Infer it first**:
   - **Who reads the value?** If the task, the linked ticket, or a linked frontend/mobile PR mentions
     UI (a page, banner, modal, button, client-side gating), a client reads it and needs exposure.
     If only backend code (APIs, jobs, consumers) reads it, omit `exposeToPages`.
   - **Look at nearby settings**: sibling settings in the same collection, and settings for the same
     feature or page in the same `*-settings` project. Reuse their `SerializeToClient` values when
     the new setting gates the same surface.
   - **Match the identifier type to the surface**: `BrandToken` usually means `BRAND_WEB` (plus
     `BRAND_IOS` / `BRAND_ANDROID` for brand app features); `RetailerToken` / `RetailerTokenInSession`
     usually means `LOGGED_IN_RETAILER_WEB` or `RETAILER_WEB` (plus `RETAILER_IOS` / `RETAILER_ANDROID`);
     `SessionToken` / `RetailerTokenOrLoggedOutInSession` usually means `RETAILER_WEB` / `VISITOR_WEB`.
2. **Ask the user when you can't infer it** (e.g. it's unclear whether a client reads the value, or
   which platforms). Ask one concrete question per setting, listing the candidate pages, such as:
   "Should `ENABLE_X_260130` be exposed to clients? Candidates: `BRAND_WEB`, `BRAND_IOS`,
   `BRAND_ANDROID`, or backend-only."
3. **State the decision** in the PR description for each new setting: the pages it is exposed to,
   or "backend-only".

## Definition Parameters

| Parameter                      | Required   | Description                                |
| ------------------------------ | ---------- | ------------------------------------------ |
| `identifierType`               | Yes        | Who this varies by (see table above)       |
| `docs`                         | Yes        | Description of the setting's purpose       |
| `defaultValue`                 | Yes        | Value when no FSL config matches           |
| `defaultTestValue`             | Toggle/Exp | Value in tests — see below                 |
| `notifyAfter`                  | Toggle/Exp | Cleanup reminder date (`"YYYY-MM-DD"`)     |
| `exposeToPages`                | Decide     | Pages/apps that read the value — see above |
| `productArea`                  | No         | Override collection's default product area |
| `recordAccessInActionMetadata` | No         | Log setting access for observability       |

### `defaultTestValue`

`defaultTestValue` can be set to the expected post-rollout production value so that tests exercise the end state.

The requirements around valid values differ by setting type:

- **FeatureToggleSetting / ExperimentSetting** — required, and **must not equal `defaultValue`**.
- **ConfigurationSetting / ServiceSetting** — optional and unconstrained. `defaultTestValue` may
  equal `defaultValue`. Omit it unless tests need a different value (for example a shorter timeout).

For advanced parameters, read these source files:

- `core/core-settings/core-settings-api/src/main/kotlin/com/faire/settings/definitions/collections/ObjectSettingsCollectionDefinition.kt`
- `core/core-settings/core-settings-api/src/main/kotlin/com/faire/settings/definitions/SettingsFrameworkMetadata.kt`

**Common `exposeToPages` values** (see `SerializeToClient` enum for full list):

- Web: `RETAILER_WEB`, `LOGGED_IN_RETAILER_WEB`, `BRAND_WEB`, `VISITOR_WEB`, `ADMIN_WEB`
- Mobile: `RETAILER_IOS`, `RETAILER_ANDROID`, `RETAILER_ANDROID_STARTUP`, `BRAND_IOS`, `BRAND_ANDROID`
  (legacy unauthenticated mobile endpoints also pass `SettingValueVisibility.PUBLIC` in
  `exposeToPages(PUBLIC, ...)`)
- Analytics / session recording: use `SESSION_RECORDING_WEB` for web session-recording exposures.
- Session recording kill switch: `SessionRecordingSetting.RECORD_SESSION`.
- Integrations: `SHOPIFY_SALES_CHANNEL`, `RETAILER_SHOPIFY_INTEGRATION`

### Mobile consumers

Check whether iOS or Android clients receive or read the setting on every create, edit, FSL change,
or cleanup (including backend-only PRs):

- **Mobile-client signals:** Mobile targets in `exposeToPages` (`RETAILER_IOS`, `RETAILER_ANDROID`,
  `RETAILER_ANDROID_STARTUP`, `BRAND_IOS`, `BRAND_ANDROID`); `SettingValueVisibility.PUBLIC` for
  legacy mobile endpoints; `core/core-mobile-settings/**`; or `ios`/`android` hits from
  `find_setting_usages` MCP.

When any of those apply, follow `settings-mobile.md` in `faire-settings` (`default-eng`) for
shipped-app-version and serialization lifecycle rules. Server-only settings read in backend
endpoints or SDUI/ViewLayout builders are not serialized to mobile apps (normal API/SDUI payload
backward compatibility still applies, not mobile setting lifecycle).

**Value types**: Use **protos for complex types** - enables frontend export and schema evolution.

**Non-testable variants**: Use `nonTestableConfiguration()` or `nonTestableFeatureToggle()`
for `NoIdentifier` settings where you explicitly don't need partial rollout or bucket overrides.

## Quick Definition Examples

```kotlin
// Feature Toggle with frontend exposure
val ENABLE_FEATURE_260130: FeatureToggleSetting<Boolean, Token<RETAILER>> by featureToggle(
    identifierType = RetailerToken,
    docs = "Enable new feature for retailers",
    defaultValue = false,
    defaultTestValue = true,
    notifyAfter = "2026-07-30",
    exposeToPages = exposeToPages(LOGGED_IN_RETAILER_WEB),
)

// Configuration read only by backend code: no exposeToPages
// (no notifyAfter; must not have a date suffix)
val REQUEST_TIMEOUT: ConfigurationSetting<DurationValue, Unit> by configuration(
    identifierType = NoIdentifier,
    docs = "Request timeout duration",
    defaultValue = DurationValue.ofSeconds(5),
)
```

## Settings Collections

Settings are defined in `ObjectSettingsCollectionDefinition` objects:

```kotlin
object MyModuleSetting : ObjectSettingsCollectionDefinition(ProductArea.MY_AREA) {
    val MY_SETTING_260130: FeatureToggleSetting<Boolean, Unit> by featureToggle(...)
}
```

Requires `//core/core-settings/core-settings-api/src/main/kotlin:core_settings_api` in the target's `deps` in `BUILD.bazel`.

## Cleanup and override gates

- **`CONCLUDE` != `CLEANUP`:** `ending = EXPERIMENT_CONCLUDED_*` leaves `*Setting.kt` and
  `*ConfigurationModule.kt` in place.
- **Two-kind live override check (before inlining/deleting):** Check per-identifier bucket overrides
  (`setting_overrides` via Settings MCP, or `GET /api/admin/setting/override-metadata`) **and**
  per-env manual overrides (`SettingConfiguration.isManualOverride` via Settings MCP
  `fetch_setting_configuration` / `query_setting_metadata` only — never `override-metadata`). If MCP
  is unavailable/empty, stop and ask. Never inline/delete with active overrides.
- **Audit & removal order:** Use `find_setting_usages` MCP (else grep reads/tests/clients), check
  [Mobile consumers](#mobile-consumers), and remove client reads before
  `exposeToPages` or server declarations. For backend-only settings (no
  `exposeToPages`/`serializeToClients` or cross-repo consumers, no live overrides), inline the
  verified prod branch, then delete call sites, the setting declaration (file only if now
  empty), and FSL together in one PR (recommended; call-sites-first is also fine — but
  declaration and FSL must be deleted together). Run `bazel build` on touched modules.

## PR Review Checklist

Backward-incompatible changes to flag:

- **TYPE_CHANGED**: Runtime type changed
- **EXPOSED_SETTING_RENAMED/REMOVED**: Setting with `exposeToPages` renamed/removed
- **WRONG_BRANCH_PRESERVED**: Cleanup preserved wrong branch vs production value
- **COMPLEX_SETTING_NOT_PROTO_TYPED**: Complex types must use protobuf
- **INVALID_SEGMENT_NAME_CHARS**: Segment or bucket name contains `<`, `>`, or `=` — only `[a-zA-Z0-9_ .\-:≤≥]` are allowed (use `≤`/`≥` for comparisons)

## Routed local references

- [references/fsl.md](references/fsl.md) — Kotlin FSL DSL, audience criteria, `testSegment`, segment regex
- [references/experiments.md](references/experiments.md) — Experiment patterns, `rolloutStrategy`, conclusion
- [references/rollout-analysis.md](references/rollout-analysis.md) — 4-section pre-rollout impact report
- [references/rollout-notebook.md](references/rollout-notebook.md) — Datadog rollout notebook (`datadog16`)
- [references/prod-issue-settings-analysis.md](references/prod-issue-settings-analysis.md) — Incident setting correlation (`SlackMessageJob`, US DST)
- [references/framework-internals.md](references/framework-internals.md) — `settings-boss` reviewers/validators, FSL CI, `DbSettingOverride`
- [references/trial-optimization.md](references/trial-optimization.md) — selective settings trial abortion (`RealSettingTrialService`)
- [settings-review-backend](../settings-review-backend/SKILL.md) — Backend Settings PR review (Faire Review lens)
- [setting-creation.md](../../agents/setting-creation.md) — Interactive setting creation subagent
