---
name: release-tool-deploy-environment-settings
description: >
  Give a Release Tool setting a different value per target DeployEnvironment with
  `DeployEnvironmentSetting` and `settings.getForEnvironment`. Use when a Release Tool behavior should
  be on, or set differently, in some environments it deploys to or reconciles, such as staging before
  production. Not for other services.
paths:
  - "release-tool/**"
metadata:
  id: 1879e28a-2f34-48d0-af27-99901eda848e
  version: 3
  product_area: RELEASE_TOOL
---

# Release Tool per-environment settings

Release Tool only runs in tools2. A plain `settings.get(X)` always returns the tools2 value, no matter
which environment Release Tool is acting on, and `staging {}` or `production {}` blocks are never read.
`DeployEnvironmentSetting` lets one setting have a value per target `DeployEnvironment`.

Code: `release-tool/release-tool-settings/src/main/kotlin/com/faire/eng/release/settings/DeployEnvironmentSetting.kt`.

## When to use it

Use it when a behavior should differ by the environment being deployed or reconciled, for example
turning on a new reconcile path in `STAGING_US_EAST_1` before `PRODUCTION`.

Don't use it when:

- The behavior is the same everywhere. Use a plain setting.
- The behavior varies by project or service. Use a `ServiceSetting` like
  `EnvironmentFreezeSettings.DEPLOYMENT_FREEZE_CONFIG`.
- You need a percentage rollout inside one environment.
- The code isn't Release Tool.

## Define it

Add a `NoIdentifier` setting whose value is `Map<String, V>`, keyed by `DeployEnvironment.name`, then
wrap it with a fallback for environments that have no key:

```kotlin
val ENABLE_FOO_BY_ENVIRONMENT_261214: FeatureToggleSetting<Map<String, Boolean>, Unit> by featureToggle(
    identifierType = NoIdentifier,
    docs = """
        Whether Release Tool does foo, per target DeployEnvironment name. Environments without a key
        use ENABLE_FOO's fallback. Configured in tools2 only.
    """.trimIndent(),
    defaultValue = mapOf(),
    defaultTestValue = DeployEnvironment.entries.associate { it.name to true },
    notifyAfter = "2027-03-14",
)

val ENABLE_FOO: DeployEnvironmentSetting<Boolean> = DeployEnvironmentSetting(
    setting = ENABLE_FOO_BY_ENVIRONMENT_261214,
    fallback = false,
)
```

- Key by `String`, not `DeployEnvironment`. Settings review rejects enum map keys.
- `V` must be a primitive or a Wire proto.
- The fallback lives in code. There is no `*` key.
- A feature toggle's `defaultTestValue` must differ from its empty default, so turn every environment
  on as above. A `configuration` doesn't need that, or a `notifyAfter` or date suffix.
- See `faire-settings-backend` for naming, `notifyAfter` and review.

In the `*SettingValues` module, only set values in `tools2 {}`. The DSL still requires production and
staging, so give them an empty map:

```kotlin
setting(ENABLE_FOO_BY_ENVIRONMENT_261214) {
    productionAndStaging { singleValue { mapOf() } }
    tools2 { singleValue { mapOf() } }
}
```

## Read it

Always go through `getForEnvironment`, never `settings.get` on the map:

```kotlin
settings.getForEnvironment(MySettings.ENABLE_FOO, environment)
```

- Code that takes a `DeployEnvironment`, like `FaireDeployer`: pass it.
- Code keyed by `Cluster`, like `ReleaseControllerLoop` and `ReleaseReconciler`: pass
  `cluster.deployEnvironmentOrNull()`. Null gets the fallback.
- Read it once where you know the environment and pass the value down. Don't thread `Settings` into
  pure helpers.

## Roll it out

Each step is a normal FSL PR that edits the `tools2 {}` map:

```kotlin
tools2 { singleValue { mapOf("STAGING_US_EAST_1" to true) } }
```

- Copy keys from `faire/release_tool/deploy_environment.proto`. A misspelled key is silently ignored.
- Each edit replaces the whole map, so keep the keys you still want.
- Removing a key sends that environment back to the fallback.

## Test it

Use `FakeSettings.create(definitions = setOf(MySettings))` and
`settings.writeSingleValue(MySettings.ENABLE_FOO_BY_ENVIRONMENT_261214, mapOf(...))`. Mark test-only
collections with `@TestSetting`, as in
`release-tool/src/test/kotlin/com/faire/eng/release/settings/DeployEnvironmentSettingTest.kt`.
