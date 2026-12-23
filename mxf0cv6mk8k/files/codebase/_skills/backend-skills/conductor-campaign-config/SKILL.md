---
name: conductor-campaign-config
description: >
  Write, update, or migrate Conductor campaign configs defined as Kotlin CampaignConfig objects.
  Use when creating a new config campaign, migrating an existing Admin-managed campaign to
  Config Mode, updating campaign templates or eligibility, or understanding how Conductor Config Mode
  works. Trigger keywords: "conductor campaign", "campaign config", "CampaignConfig", "conductor
  config", "migrate campaign", "Conductor config mode", "Conductor campaign template", "conductor
  migration".
paths:
  - comms-planner/comms-planner-conductor/**
  - backend/backend-conductor/**
metadata:
  id: 7c1e4a30-3d67-4aaf-a0d6-1f2ce6a8eb44
  version: 8
  product_area: CONDUCTOR
---

## Overview

Conductor **Config Mode** defines campaigns as Kotlin `CampaignConfig` objects in version-controlled
code rather than JSON edited in the Admin tool. This gives us type-safety, code review, CI
validation, clean rollbacks, and easy templating via Kotlin composition.

- [Config Mode design doc](https://www.notion.so/faire/Conductor-Config-Mode-2fd2efb5c25a804f9d2bf287a3ecb007)
- [Migration guide](https://www.notion.so/faire/Conductor-Config-Mode-Migration-Guide-3352efb5c25a8029a834dc1b7a33f9e5)

## CRITICAL: Deploy ordering for `backend-conductor` changes

Campaign configs live in **comms-planner** but frequently reference functionality (component
types, eligibility conditions, triggers, renderers, surfaces, feature names, etc.) that is
implemented in the **backend monolith** under `backend/backend-conductor`. Comms-planner and the
monolith deploy on **independent pipelines**, and the comms-planner deploy can ship the new
config to production **before** the monolith deploy ships the supporting code. If the config
references a component type or behavior that the monolith does not yet understand, rendering
will fail in production.

**Rule:** Any change to `backend-conductor` (or other monolith code) that a `CampaignConfig`
depends on **must be deployed to production first**, before the config change that
uses it is merged.

### Required workflow: split into two sequenced PRs

Whenever your work touches both `backend-conductor` (or any monolith code the config will
reference) **and** a `CampaignConfig`, you **must** split the work into two sequenced PRs:

1. **PR 1:** All `backend-conductor` / monolith changes — new component types, renderers,
   eligibility conditions, triggers, proto enum values, settings, etc.
   - Merge this PR and **wait for it to be deployed to production** before creating PR 2. Do not
     rely solely on the merge — ask the user to confirm the monolith deploy containing PR 1 has
     rolled out to production before proceeding.
2. **PR 2:** The `CampaignConfig` changes that reference the new monolith functionality (the
   new object, registry entry, template helpers using the new component type, etc.).
   - Only merge this PR **after** PR 1 has been deployed to production.

### When this applies

Split into a stack whenever the config change references **anything new** in the monolith,
including (non-exhaustive):

- A new `ConductorComponentType` or component renderer
- A new `EligibilityConditionType` or eligibility evaluator
- A new `ConductorTrigger` type or trigger handler
- A new `FeatureName`, surface, or proto enum value used by the config
- New fields on serialized component payloads that the monolith must deserialize
- Any setting, feature toggle, or experiment that the new component-level eligibility
  condition reads

If the config change only uses functionality that already exists on `main` **and** is already
deployed to production, a single PR is fine.

## Project Layout

```text
comms-planner/comms-planner-conductor/comms-planner-conductor-configs/
└── src/main/kotlin/com/faire/comms_planner/conductor/
    ├── ConductorCampaignRegistry.kt              # Add new campaigns here
    └── campaigns/
        ├── CampaignConfig.kt                     # Interface + toConductorCampaign()
        ├── OrdersPagePosBannerConfig.kt           # Example: template helpers + when blocks
        ├── OrderDetailsPageTeamsAdoptionConfig.kt # Example: inline template construction
        └── utils/
            └── StringKey.kt                      # stringKey() for IDE-navigable i18n keys

core/core-conductor/
└── src/main/resources/core_conductor/
    ├── strings_en.properties                     # Conductor localized strings
    ├── strings_de.properties                     # ... and other locales
    └── ...
```

**Bazel package:** `//comms-planner/comms-planner-conductor/comms-planner-conductor-configs`

## Writing a Campaign Config

### 1. Create the config object

Create a new Kotlin file in the `campaigns/` package as an `object` implementing the `CampaignConfig` interface.
All campaign config objects **must** use the `Config` suffix (e.g., `MyCampaignConfig`, not
`MyCampaign`), and the file name must match the object name (e.g., `MyCampaignConfig.kt`):

```kotlin
@TagProductArea(ProductArea.YOUR_AREA)
object MyCampaignConfig : CampaignConfig {
    override val startAt: DateTime = DateTime(2026, 4, 1, 0, 0, 0, DateTimeZone.UTC)

    override val userEligibilityPolicy: UserEligibilityPolicy = ALL_USERS
    override val userEnrollmentPolicy: UserEnrollmentPolicy = ENROLL_USERS_INDIVIDUALLY

    override val featureName: FeatureName = FeatureName.MY_FEATURE
    override val productArea: ProductArea = ProductArea.YOUR_AREA

    override val triggers: List<ConductorTrigger> = listOf()

    override val templates: List<SerializableConductorComponent> = listOf(
        // Build templates here — see "Template Construction" below
    )
}
```

### 2. Required properties

| Property                   | Type                                   | Notes                                                                  |
| -------------------------- | -------------------------------------- | ---------------------------------------------------------------------- |
| `startAt`                  | `DateTime`                             | **Required** by registry validation. When the campaign becomes active. |
| `endAt`                    | `DateTime?`                            | Optional. Must be after `startAt` if set.                              |
| `userEligibilityPolicy`    | `UserEligibilityPolicy`                | `ALL_USERS`, `OWNER_ONLY`, or `ACCOUNT_USERS_ONLY`                     |
| `userEnrollmentPolicy`     | `UserEnrollmentPolicy`                 | `ENROLL_USERS_INDIVIDUALLY` or `ENROLL_ALL_USERS`                      |
| `featureName`              | `FeatureName`                          | Proto enum — pick the appropriate feature                              |
| `productArea`              | `ProductArea`                          | Must match the `@TagProductArea` annotation                            |
| `triggers`                 | `List<ConductorTrigger>`               | Campaign triggers; can be empty                                        |
| `templates`                | `List<SerializableConductorComponent>` | **At least one** required by validation                                |
| `dismissInvalidComponents` | `Boolean`                              | Defaults to `true`                                                     |
| `campaignClassName`        | `String`                               | Defaults to the object's simple name. Don't override                   |

### Gating a component on an experiment or feature toggle

Use component-level eligibility conditions:

- `EXPERIMENT_SETTING_ELIGIBILITY` — for experiment-gated components
- `FEATURE_TOGGLE_ELIGIBILITY` — for feature-toggle-gated components

These are set as `eligibilityConditions` on individual `SerializableConductorComponent` templates.

`EXPERIMENT_SETTING_ELIGIBILITY` records the experiment assignment when it evaluates, so every
render of an eligible surface buckets the retailer. To bucket on click instead, set
`experimentSettingSkipAssignment = true` on the condition and add
`Action(assignSetting = AssignSettingAction(settingName = ...))` to the template's `onClick`.
Every arm must carry the `AssignSettingAction`, or only one arm gets recorded.

### Where to define the setting referenced by eligibility conditions

**Settings must be defined in `CoreConductorSetting` in `core/core-conductor`.**

Add the toggle there alongside other campaign-gating toggles (e.g.,
`INSIDER_TRIAL_COUNTDOWN_CONDUCTOR_BANNER_260615`),
and add the default value binding to `CoreConductorDefaultSettingConfigurationModule`. Keep the
setting's `productArea` aligned with the feature's product area — it does not have to be
`CONDUCTOR`.

Then, in the campaign config, reference it via the typed property so renames stay safe:

```kotlin
EligibilityConditionWithMetadata(
    condition = FEATURE_TOGGLE_ELIGIBILITY,
    featureToggleSettingName =
    CoreConductorSetting.MY_TOGGLE_260402.name,
),
```

Prefer `.name` on a typed reference over a string literal — it gives you rename refactoring,
IDE navigation, and fail-fast compile errors if the setting is deleted.

If the toggle is already being used by service-specific production code and must remain in a
`*-settings` project, add a second definition to `CoreConductorSetting` with exactly the same
setting name, used only for the Conductor reference. The clean solution is still to keep
Conductor-referenced toggles in `core-conductor` from the start.

**Validate before pushing:**

```bash
bazel build //comms-planner/comms-planner-conductor/comms-planner-conductor-configs/...   # Bazel-owned modules — see run-bazel
```

### 3. Register it

Add the new object to `ConductorCampaignRegistry.campaigns` and add the corresponding import:

```kotlin
object ConductorCampaignRegistry {
    val campaigns: Set<CampaignConfig> = setOf(
        // ... existing campaigns ...
        MyCampaignConfig,
    )
}
```

### 4. Run validation

```bash
bazel test //comms-planner/comms-planner-conductor/comms-planner-conductor-configs/...   # Bazel-owned modules — see run-bazel
```

## Debugging a campaign that isn't showing

Use the `conductor-debug` skill. It walks through each stage that can drop a component (campaign
resolution, enrollment, dismissal, targeting, eligibility, prioritization, backend rendering, and
frontend arbitration and rendering), with the logs, Snowflake queries, and test levers for each.

## Template Construction Principles

### Prefer declarative, data-driven definitions

Campaign configs should read like **declarations**, not programs. Minimize branching so someone
can understand every variant at a glance.

### Use template helper functions

When multiple templates share structure, extract a **private template factory** (or a private
`Templates` object):

```kotlin
private object Templates {
    fun myBannerTemplate(
        variant: MyVariant,
        titleText: String,
        buttonText: String,
    ): SerializableConductorComponent {
        return SerializableConductorComponent(
            type = MY_COMPONENT_TYPE,
            name = "my_banner_${variant.name.lowercase()}",
            surface = MY_SURFACE,
            // ... component-specific fields ...
        )
    }
}
```

Then the `templates` list becomes a clean enumeration:

```kotlin
override val templates = listOf(
    Templates.myBannerTemplate(variant = A, titleText = "...", buttonText = "..."),
    Templates.myBannerTemplate(variant = B, titleText = "...", buttonText = "..."),
)
```

### When conditionals are acceptable

Use `when` expressions (never `if`/`else` chains) only when they **simplify** the config
compared to enumerating every combination. If you find yourself nesting conditionals, enumerate
variants explicitly instead.

### Style rules

- Use `stringKey("my_feature.banner.title")` for all localized string references (provides IDE
  navigation to `strings_en.properties`).
- **Localized strings for Conductor campaigns** are defined in
  `core/core-conductor/src/main/resources/core_conductor/strings_en.properties`, not in the
  configs module. This keeps strings with the framework layer rather than in a leaf module.
- Use **named parameters** on all proto constructors (per Faire's proto style guide).

### Admin JSON parity and deprecated fields

Faithfully migrating Admin JSON does **not** mean copying deprecated component fields blindly.
Before preserving a field from the exported JSON, inspect the component proto and renderer:

- If the proto marks the field deprecated and the renderer does not read it, omit it from the
  config. Do not keep it only for JSON parity.
- If the field is rendered, keep it and wrap localized keys with plain `stringKey(...)`.
- Do not add bypass APIs like `stringKey(validate = false)` or one-off plural helpers to silence
  `ConductorCampaignStringsResolutionTest`.
- Legacy plural strings pass a key prefix to `getPluralized()`; config code should still use
  `stringKey("prefix")`. If resolution fails for a real rendered plural prefix, fix the shared
  resolution logic or classpath so `prefix.one` / `prefix.many` are recognized.

## Migrating from Admin-Managed to Config Mode

### CRITICAL: set `sourceCampaignClassName` before deploying

When migrating an existing Admin-managed campaign, the user **must** set the `config class` field
on the Admin campaign (in **all environments**: Staging, New Staging, Production) to the class
name of the new config object **before the code is deployed**. This links the Admin campaign as
an override and prevents duplicate campaigns.

> **Always ask the user to confirm:** Have you set the `config class` field in the
> [Conductor Admin tool](https://www.faire.com/admin2/eng/conductor/campaigns) for all
> environments? **Do not merge or push until they confirm.**

### Migration workflow

1. **Get the campaign JSON** from the user (exported from Admin UI).
2. **Create the `CampaignConfig` object** that faithfully reproduces the JSON. Use proto enums,
   preserve component names/surfaces/eligibility, and extract template helpers where possible.
3. **Register** in `ConductorCampaignRegistry`.
4. **Find and update existing integration coverage** for the same surface/component type before
   adding new tests. Prefer adapting renderer or flow tests that already exercise the user-visible
   behavior.
5. **Confirm the Admin override is set** (the critical prerequisite above).
6. **Run validation** locally.
7. After deployment, the user verifies parity via the Admin comparison tool (green shield =
   match). Once confirmed, they remove the Admin override.

## Testing

### No unit tests for campaign configs

**Do not** write unit tests for individual campaign configs in the
`comms-planner-conductor-configs` package. Unit tests that assert config properties (image
URLs, copy keys, eligibility conditions, enrollment policies) are trivial — they can only
verify that fields are set to the values the code already says they are. They add maintenance
churn without proving the campaign actually works end-to-end.

The only campaign config tests are the shared validation tests that apply to **all**
campaigns:

- `ConductorCampaignRegistryValidationTest` (registry invariants), the only test that belongs in
  `comms-planner-conductor-configs/src/test/`
- `ConductorCampaignStringsResolutionTest` (string keys resolve) and
  `ConductorCampaignSettingsResolutionTest` (settings resolve), in
  `backend/src/test/kotlin/com/faire/conductor/` so they run on the FaireApp classpath

**Delete existing per-campaign unit tests.** If you find a campaign-specific test in
`comms-planner-conductor-configs/src/test/` (for example `<Campaign>ConfigTest`), delete it in
the same PR whenever you touch that campaign. Do not update it, extend it, or copy its pattern.
If it asserts behavior that matters (for example which platforms or app versions see a
template), cover that behavior with an integration test in `backend-conductor` instead.

### Write integration tests in `backend-conductor`

All campaign-specific tests must be **integration tests** in
`backend/backend-conductor/src/integrationTest/`. Integration tests exercise the full
rendering stack — database, Guice wiring, eligibility checkers, renderers — and prove the
campaign actually works rather than just asserting it is configured.

**Test location:**
`backend/backend-conductor/src/integrationTest/kotlin/com/faire/conductor/renderers/`

### Focus on campaign-specific behavior

Integration tests are expensive. Be judicious — test only behavior that is **specific to
this campaign** and not already covered by the framework's generic test suites.

**Do NOT test** (already covered generically by `ConductorSduiComponentTest`,
`ConductorEnrollmentTest`, `ConductorComponentEligibilityCheckerTest`, etc.):

- Campaign does not render before `startAt` / after `endAt`
- Campaign respects frequency caps / seen-count limits
- Campaign respects generic enrollment policies
- Campaign is hidden after being stopped/suspended

**DO test:**

- The campaign renders the expected component shape for its target audience
- Eligibility conditions specific to this campaign (e.g., insider state, POS type, sub-users)
- Variant selection (control vs treatment, viewport-specific content)
- Trigger-based enrollment/unenrollment unique to this campaign

For simple campaigns with a single template and no complex eligibility, **one test** that
renders the component and asserts it is present with correct content is sufficient.

### Seed campaigns and migrate tests

In integration and component test setup, seed config campaigns with the shared
`ConductorConfigCampaignSeeder` (`backend-conductor` testFixtures):
`conductorConfigCampaignSeeder.seed(MyCampaignConfig)`. It registers the config with the fake
campaign client **and** syncs it into the Conductor tables via `updateConfigCampaigns`; without the
sync, the campaign is missing from the database queries that drive enrollment, triggers, and
lookups. Do not write new private helpers that repeat those two calls. Put all required eligibility
setup (settings, toggles) in the same helper that seeds the campaign.

See [references/integration-tests.md](references/integration-tests.md) for the full setup,
enrollment, migrating existing admin-backed tests, and the test fixture reference.

## Build & Lint

```bash
# Compile
bazel build //comms-planner/comms-planner-conductor/comms-planner-conductor-configs/... --config=remote_cache

# Run unit tests (includes registry validation)
bazel test //comms-planner/comms-planner-conductor/comms-planner-conductor-configs/... --config=remote_cache

# Lint changed files
./tools/hooks/pre-commit-or-push-hook.sh commit
```

For renderer test migrations, run the **full renderer test target** uncached after any focused reproduction; a
single method can miss shared setup and ordering issues:

```bash
bazel test //backend/backend-conductor/src/integrationTest/kotlin/com/faire/conductor/renderers:<target> \
  --config=faire_remote_executor \
  --test_output=errors \
  --test_timeout=900 \
  --nocache_test_results
```

**Note on localized strings:** If you are adding or updating strings for a Conductor campaign, edit
`core/core-conductor/src/main/resources/core_conductor/strings_en.properties`. The translated
strings in other locales will be generated automatically by CI.

## Checklist

- [ ] Campaign is an `object` implementing `CampaignConfig` with the `Config` suffix (e.g., `MyCampaignConfig`)
- [ ] File name matches object name (e.g., `MyCampaignConfig.kt`)
- [ ] Registered in `ConductorCampaignRegistry`
- [ ] `startAt` is set; at least one template defined
- [ ] `@TagProductArea` matches `productArea`
- [ ] Template helpers used where repeated structure exists
- [ ] Minimal conditionals; `when` preferred over `if`/`else`
- [ ] `stringKey()` for rendered localized strings; no validation-bypass helper added
- [ ] Deprecated renderer-unused Admin JSON fields were omitted from the config
- [ ] Named params on proto constructors
- [ ] Localized strings added to `core/core-conductor/src/main/resources/core_conductor/strings_en.properties` (if any new strings)
- [ ] Strings resolve on the FaireApp classpath (`ConductorCampaignStringsResolutionTest` enforces this).
- [ ] Settings referenced by eligibility conditions live in `CoreConductorSetting` (not in a service-specific `*-settings` project), referenced via typed `.name`
- [ ] Setting names resolve on the FaireApp classpath (`ConductorCampaignSettingsResolutionTest` enforces this; unresolved names silently disable the gate).
- [ ] Registry validation test passes
- [ ] **No unit tests** for the campaign config in `comms-planner-conductor-configs/src/test/`; existing per-campaign tests for touched campaigns are deleted
- [ ] Integration test in `backend/backend-conductor/src/integrationTest/` tests campaign-specific behavior only
- [ ] Integration tests do not duplicate generic framework behavior (start/end dates, frequency caps, enrollment policies)
- [ ] Integration tests seed campaigns with `ConductorConfigCampaignSeeder.seed()` / `seedAll()`
- [ ] Config eligibility settings are set in the shared config setup helper
- [ ] Full affected renderer/flow test target ran after any focused failing-method run
- [ ] Existing renderer/surface tests were updated before adding new campaign-specific tests
- [ ] **If migrating:** User confirmed `config class` is set in Admin (all environments)
- [ ] **If migrating:** Existing integration tests updated to use the real config
- [ ] **If the config references new `backend-conductor` functionality:** Work is split into two sequenced PRs; the `backend-conductor` PR will be merged and deployed to production **before** the `CampaignConfig` PR is merged

## References

- [Config Mode design doc](https://www.notion.so/faire/Conductor-Config-Mode-2fd2efb5c25a804f9d2bf287a3ecb007)
- [Migration guide](https://www.notion.so/faire/Conductor-Config-Mode-Migration-Guide-3352efb5c25a8029a834dc1b7a33f9e5)
- [Example: OrdersPagePosBannerConfig](https://github.com/Faire/backend/blob/main/comms-planner/comms-planner-conductor/comms-planner-conductor-configs/src/main/kotlin/com/faire/comms_planner/conductor/campaigns/OrdersPagePosBannerConfig.kt)
- [Example: OrderDetailsPageTeamsAdoptionConfig](https://github.com/Faire/backend/blob/main/comms-planner/comms-planner-conductor/comms-planner-conductor-configs/src/main/kotlin/com/faire/comms_planner/conductor/campaigns/OrderDetailsPageTeamsAdoptionConfig.kt)
