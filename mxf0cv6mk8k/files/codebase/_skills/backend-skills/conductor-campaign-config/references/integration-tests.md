# Conductor campaign integration test setup

Companion to the `conductor-campaign-config` skill. Covers how to seed config campaigns in
`backend-conductor` integration tests and migrate existing tests.

## Seed campaigns and sync to Conductor tables

A config campaign needs **two things** before a test can use it:

1. **It must be added to the fake client** so it is available for rendering.
2. **It must be synced into the Conductor database tables** via `updateConfigCampaigns()`. This is
   required for enrollment triggers, eligibility checks, and any logic that reads campaign state
   from the database rather than the client.

`ConductorConfigCampaignSeeder` (in `backend/backend-conductor/src/testFixtures`) does both and
returns the campaign identifier. Inject it and call it instead of writing the two calls by hand:

```kotlin
@Inject
private lateinit var conductorConfigCampaignSeeder: ConductorConfigCampaignSeeder

val campaignIdentifier = conductorConfigCampaignSeeder.seed(MyCampaignConfig)

conductorConfigCampaignSeeder.seedAll(MyBannerConfig, MyModalConfig)
```

The identifier is built from `CampaignConfig.campaignClassName`, so it stays correct when a config
overrides its class name. Do not add new private `syncConfigCampaign` / `addConfigCampaign`-style
helpers that wrap the seeder; call it directly. A per-test helper is still fine when it does more
than seeding (settings, clock, collaborators, enrollment).

Tests that inject the seeder must install `FakeConductorCampaignClientModule` (or a module that
includes it) so Conductor reads campaigns from the same fake client the seeder writes to. Tests
outside `backend-conductor` need `//backend/backend-conductor/src/testFixtures/kotlin:backend_conductor`
on their classpath; it is already there for any test that uses `ConductorTestUtils`.

Call `conductor.updateConfigCampaigns(...)` directly only when re-syncing a campaign that is
already seeded is the behavior under test (for example, regenerating components after a config
change).

Do not keep using old admin-backed helpers such as `adminUser.createCampaign(...)` or
`createGlobalCampaign(...)` for tests whose purpose is to validate the migrated config. If
the test previously built an admin campaign from hard-coded templates, switch that setup to
the config campaign path (`FakeConductorCampaignClientModule` and `ConductorConfigCampaignSeeder`).

Put **all required config eligibility setup** in the same helper that seeds the config campaign.
For example, if every template has an `EXPERIMENT_SETTING_ELIGIBILITY` condition, write the
expected setting value in `createConfigCampaign()` before rendering. Do not rely on each test
method remembering to set the gate:

```kotlin
private fun createConfigCampaign(...) {
    settingsMutator.writeSingleValue(MY_CAMPAIGN_GATE_260000, false)
    conductorConfigCampaignSeeder.seed(MyCampaignConfig)
    setupFeatureCollaborators(...)
}
```

If the surface requires an explicit enrollment before rendering, enroll with the identifier the
seeder returns. Enrollment is intentionally not part of the seeder because user data, start delays,
and trigger-driven vs direct enrollment differ per test:

```kotlin
val campaignIdentifier = conductorConfigCampaignSeeder.seed(MyCampaignConfig)
conductor.enrollByUser(
    campaignIdentifier = campaignIdentifier,
    userToken = retailerUser.userToken.toToken(),
    userData = UserData(/* metadata needed by the renderer */),
)
```

## Migrate existing tests

When migrating a campaign, search for existing **integration tests** that set up campaigns for
the same surface or component type. Update these to exercise the real `CampaignConfig` data
instead of adding separate config-shape unit tests. Prefer this order:

1. Use `conductorConfigCampaignSeeder.seed(MyCampaignConfig)`.
2. Add `conductor.enrollByUser(campaignIdentifier = identifier, ...)` when the renderer/flow
   only returns enrolled components.
3. Keep bespoke test templates only for renderer edge cases that the production config does not
   intentionally cover.

**Where to search:**

- `backend/backend-conductor/src/integrationTest/kotlin/com/faire/conductor/renderers/`
- `backend/backend-conductor/src/integrationTest/kotlin/com/faire/conductor/`
- Any test files related to the specific feature or surface your campaign targets

## Test fixture reference

| Class                               | Location                                           | Purpose                                                                    |
| ----------------------------------- | -------------------------------------------------- | -------------------------------------------------------------------------- |
| `ConductorConfigCampaignSeeder`     | `backend-conductor/src/testFixtures/`              | Adds configs to the fake client and syncs them via `updateConfigCampaigns` |
| `FakeConductorCampaignClient`       | `comms-planner-conductor-client/src/testFixtures/` | Mocks the comms-planner RPC; backs the seeder                              |
| `FakeConductorCampaignClientModule` | Same location                                      | Guice module binding the fake client                                       |
| `TestCampaignConfig`                | `comms-planner-conductor/src/testFixtures/`        | Convenience data class for ad-hoc test campaigns                           |
