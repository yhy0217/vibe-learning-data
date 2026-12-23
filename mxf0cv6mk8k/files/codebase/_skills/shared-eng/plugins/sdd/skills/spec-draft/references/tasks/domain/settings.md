# Settings Reference

Loaded on demand when the spec involves creating or consuming settings.
Linked from prompts/analyzer.md and prompts/generator.md.

---

## Setting Types

| Type                   | Use                                                    | Lifespan   | Has `notifyAfter` |
| ---------------------- | ------------------------------------------------------ | ---------- | ----------------- |
| `FeatureToggleSetting` | Temporary feature flag, manual per-identifier override | Short      | ✅ required       |
| `ExperimentSetting`    | A/B test with random assignment                        | Short      | ✅ required       |
| `ConfigurationSetting` | Tunable values (limits, thresholds)                    | Long-lived | ❌ optional       |
| `ServiceSetting`       | Service-level config, no request context needed        | Long-lived | ❌ optional       |

**When in doubt:** if it gates a new feature → `FeatureToggleSetting`. If it runs a randomised test → `ExperimentSetting`. If it's a long-lived config value → `ConfigurationSetting`.

---

## Identifier Types

| Identifier             | Kotlin type                           | When to use                          |
| ---------------------- | ------------------------------------- | ------------------------------------ |
| Per-brand              | `SettingIdentifierType.BrandToken`    | Feature targeting specific brands    |
| Per-retailer           | `SettingIdentifierType.RetailerToken` | Feature targeting specific retailers |
| Per-user               | `SettingIdentifierType.UserToken`     | User-level overrides                 |
| Global (no identifier) | `SettingIdentifierType.NoIdentifier`  | Environment-wide kill switch         |
| Service-level          | `KubernetesPodName`                   | `ServiceSetting` only                |

---

## Backend Code Patterns

### FeatureToggleSetting

```kotlin
// File: {service}/src/main/kotlin/com/faire/{domain}/settings/{Feature}Setting.kt
val {SETTING_NAME}: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
    identifierType = SettingIdentifierType.BrandToken,
    docs = "{what this flag enables}",
    defaultValue = false,
    defaultTestValue = true,
    notifyAfter = "{YYYY-MM-DD}",   // ~3 months out
)
```

### ExperimentSetting

```kotlin
val {SETTING_NAME}: ExperimentSetting<Boolean, Token<BRAND>> by experiment(
    identifierType = SettingIdentifierType.BrandToken,
    docs = "{what this experiment tests}",
    defaultValue = false,
    notifyAfter = "{YYYY-MM-DD}",
)
```

### ConfigurationSetting

```kotlin
val {SETTING_NAME}: ConfigurationSetting<Long, Unit> by configuration(
    identifierType = SettingIdentifierType.NoIdentifier,
    docs = "{what this configures}",
    defaultValue = {value},
    exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),  // only if FE needs it
)
```

### FSL Configuration (required for all backend settings)

```kotlin
// File: {service}/src/settingsValues/kotlin/com/faire/settings/{Feature}SettingConfigurationModule.kt
internal class {Feature}SettingConfigurationModule : SettingConfigurationModule({Feature}Setting) {
    override fun configureValues() {
        setting({SETTING_NAME}) {
            productionAndStaging { singleValue { false } }
        }
    }
}
```

---

## Frontend Code Patterns

Frontend settings use `FE_` prefix and live in `packages/core/web-settings/`.

### FeatureToggleSetting (FE-scoped)

```typescript
// File: packages/core/web-settings/src/FE_{SETTING_NAME}_{YYMMDD}.ts
export const FE_{SETTING_NAME}_{YYMMDD} = featureToggle({
  name: "FE_{SETTING_NAME}_{YYMMDD}",
  identifier: "BrandToken",
  defaultValue: false,
  client: ["MAKER"],          // RETAILER | VISITOR_WEB | MAKER | ADMIN
  productArea: "{AREA}",
  notifyAfter: "{YYYY-MM-DD}",
});
```

### FSL (FE settings also need FSL)

```typescript
// File: packages/core/web-settings-fsl/src/FE_{SETTING_NAME}_{YYMMDD}.fsl.ts
export default fsl(FE_{SETTING_NAME}_{YYMMDD}, {
  PRODUCTION: singleValue(false),
  STAGING: singleValue(false),
});
```

---

## Where to Define — Decision Rule

| Scope          | Define in                                             | FE consumes via                            |
| -------------- | ----------------------------------------------------- | ------------------------------------------ |
| FE-only change | `packages/core/web-settings/src/FE_{NAME}.ts`         | `useSetting()` directly                    |
| BE-only change | `{service}-settings/`                                 | N/A                                        |
| BE + FE        | `{service}-settings/` with `exposeToPages(BRAND_WEB)` | `useSetting()` via `window.settingsValues` |

**Never define a setting on multiple services.** Define once on the most relevant service; other services read it via `MultiServiceSettingRegistry`.

---

## Code Pointer Patterns per Type

Use these when writing `CREATE` code pointers for setting tasks:

| What                    | Action    | Target pattern                                                                                   |
| ----------------------- | --------- | ------------------------------------------------------------------------------------------------ |
| Setting definition (BE) | `CREATE`  | `{service}/src/main/kotlin/com/faire/{domain}/settings/{Feature}Setting.kt`                      |
| FSL config (BE)         | `CREATE`  | `{service}/src/settingsValues/kotlin/com/faire/settings/{Feature}SettingConfigurationModule.kt`  |
| Setting definition (FE) | `CREATE`  | `packages/core/web-settings/src/FE_{NAME}_{DATE}.ts`                                             |
| FSL config (FE)         | `CREATE`  | `packages/core/web-settings-fsl/src/FE_{NAME}_{DATE}.fsl.ts`                                     |
| Pattern to follow (BE)  | `PATTERN` | `{service}/src/main/kotlin/com/faire/{domain}/settings/` — follow existing setting for structure |
| Pattern to follow (FE)  | `PATTERN` | `packages/core/web-settings/src/` — follow existing FE\_ setting for structure                   |
| Test (BE)               | `TEST`    | `{service}/src/test/kotlin/com/faire/{domain}/settings/{Feature}SettingTest.kt`                  |

---

## Setting as Deploy Gate

When a task has a cross-unit `depends_on`, the feature's existing `FeatureToggleSetting`
(default=false) acts as the deploy-order gate — it prevents new code from activating before
the upstream service is deployed.

**Rule:** Do NOT create a new setting just for deploy safety. Reuse the feature's existing flag.
If no flag exists and one is needed, add a `CREATE` code pointer for it to the first BE task.

**Setting removal** (inverted process — future `/cleanup-setting`):

```text
Remove callers on dependent services first → then remove setting definition
```
