# Settings config

Use this reference for PR 3 when the new FaireSource surface requires a feature flag, experiment,
or per-retailer tunable setting.

Also read [faire-settings-backend](../../faire-settings-backend/SKILL.md) for backend setting definition, FSL,
and deploy-ordering rules.

## Location

Settings live in `core/core-fbf/core-fbf-settings/`:

- Definitions: `src/main/kotlin/com/faire/settings/FulfilledByFaireSetting.kt`
- Values: `src/settingsValues/kotlin/com/faire/settings/FulfilledByFaireSettingConfigurationModule.kt`

## Setting type

Choose the smallest setting type that matches the rollout need:

- `FeatureToggleSetting` - gate the surface behind a flag initially.
- `ExperimentSetting` - A/B test the surface.
- `ConfigurationSetting` - tune a value, such as max result count.

## Naming

Use a name like `FAIRE_SOURCE_MY_NEW_SURFACE_MAX_RECS_DDMMYY`, where `DDMMYY` is the creation date.

## Experiment constraint

For `ExperimentSetting`, `defaultValue` and `defaultTestValue` must differ or the framework will
throw at initialization. Use a smaller or different value for `defaultTestValue`.

## Identifier type

Use `RetailerToken` for surfaces accessed from email or non-session contexts. It is keyed by
`Token<RETAILER>`.

Use `RetailerTokenInSession` for session-based UI surfaces. It is keyed by `RetailerSessionData`.

## Factory wiring

Wire the setting into `FaireSourceProductsSearchTemplateFactory.getDefaultPageSize()`:

```kotlin
FaireSourceSurface.FAIRE_SOURCE_MY_NEW_SURFACE -> {
    params.retailerToken?.toToken<RETAILER>()?.let {
        settings.get(it, FAIRE_SOURCE_MY_NEW_SURFACE_MAX_RECS_DDMMYY)
    } ?: FAIRE_SOURCE_MY_NEW_SURFACE_DEFAULT_PAGE_SIZE
}
```

Run `core-fbf-settings:detekt` in addition to `:search:detekt`; imports in the configuration
module are sorted alphabetically and detekt enforces this.
