# Testing a recommender SDUI migration

Migration test layers for [migrate-recommender.md](migrate-recommender.md) STEP 3e. Base modern
unit/integration tests are in [create-recommender.md](create-recommender.md) STEP 5. This file
covers settings pinning, the parity harness, the required test layers, and collateral-breakage fixes.

## Settings & test pinning

`MIGRATE_*` settings use `defaultTestValue = true` (the setting's eventual rolled-out state — a general
Faire settings convention, see the `faire-settings-backend` skill). So the instant the setting is registered, EVERY
test in the codebase silently exercises the new SDUI path.

What decides the rule is **what the test exercises**, not which source set it lives in:

- **Recommender as the SUT in isolation** — a `src/test` unit test, or a `src/componentTest` that
  directly constructs/injects the recommender and calls `generate()`/`update()`/`convert()`: pinning
  `settingsMutator.writeSingleValue(MIGRATE_..., false)` in `@BeforeEach` is fine and expected — without
  it, `defaultTestValue=true` breaks every other method in that class.
- **Tests that drive the surface/compiler/producer through wiring — do NOT add a `@BeforeEach` pin to
  paper over breakage** (existing `src/integrationTest`, and `src/componentTest` that run the compiler or
  a recommender-data producer such as `ComponentRecommenderForCalculationProducerComponentTest`).
  These tests must keep exercising the surface the same
  way regardless of gate state; a class-wide pin hides real coverage loss and creates cleanup debt
  (someone must remember to remove it when the legacy recommender + setting are deleted). If such a
  test's assertions fail purely because `defaultTestValue=true` now routes it through the modern
  recommender, either:

  1. rewrite the assertions to validate the surface's real (modernized) output, or
  2. move the "legacy yields null when the setting is on" check into a dedicated isolated test of the
     legacy recommender (`src/test` unit or `src/componentTest`).

  New `*MigrationParityTest` classes MAY use `writeSingleValue` in `setUp()` to configure whatever gate
  state each arm needs — that is inherent to the parity test's purpose, not a coverage-hiding pin. Unsure
  how to resolve it for a given surface → flag it and ask, don't guess.

- **Do-not-copy example:** `BrandPageProductsYouMightKnowLayoutElementRecommenderTest`
  (`src/integrationTest`) pins the setting off in `@BeforeEach` for the whole class. It predates the
  resolution above — treat it as a pattern to avoid, not a template.

## The required layers

1. **Legacy yield (setting ON)** — extend the legacy recommender's tests: with the migration setting on
   and a fixture that normally shows content, legacy returns `null` / no migrated `LayoutElement`.
2. **Modern Component contents (setting ON)** — a unit test on `convert()` AND an integration test via a
   real page fetch. Assert title, tile count/tokens, `loggingData.componentName`, and component proto
   kind. Inspect the surface's `LayoutCompiler.getPageTemplate()` and the
   `LayoutSettingConfigurationModule` mapping or `RecommenderSource` it reads, and add the recommender
   to every intended variant. Activate at least one inclusion variant and assert that the real page
   response contains its rendered Component; cover additional variants when they use materially
   different wiring paths. A non-null `UpdatedData`, direct recommender call, or compiler-only test is
   NOT sufficient.
3. **Component parity** — a `*MigrationParityTest` via `SduiComponentParity` +
   `RecommenderMigrationParityTestUtils` (whole-Component, relative — not absolute counts), normalizing
   `productCandidateId`/`impressionId`/`requestId` and regenerating the cache between the OFF and ON
   fetches.
4. **Legacy endpoint parity (when applicable)** — when the migrated surface still exposes a
   LayoutElement-only fetch path (`POST /api/v3/layout/brand-page`, `category-page`, `product-page`,
   etc.), add `RecommenderMigrationParityTestUtils.assertLegacyEndpointElementParity` in the same
   `*MigrationParityTest`. Pass the legacy element's `onClickEventName` as `componentName` and a
   closure that returns `List<LayoutElement>` from the real legacy endpoint fetch. Do not hand-roll
   field-by-field assertions. See [`legacy-layout-element-endpoint.md`](legacy-layout-element-endpoint.md).
   Skip this layer only when no clients remain on a LayoutElement-only endpoint for that surface.

**A green parity run on the default fixture proves little** — that fixture is the one scenario where both
arms agree, which is exactly why logic divergences ship latent. For each item the behavioral-parity audit
([migrate-recommender.md](migrate-recommender.md) STEP 3b) surfaced, add a scenario that would make the arms _differ_ if the port were wrong: set a
request param to a non-default (`minimumSimilarBrands`), populate a config override
(`descriptionTextTranslationString`), seed counts on both sides of a floor (`LAYOUT_ELEMENT_DATA_MIN_LIMIT`),
toggle serve-time state (an active featured promotional event). A trigger that can't run through the parity
harness must be covered in the `update()`/`convert()` unit test instead — but every divergence must be
asserted somewhere that fails on the pre-fix code.

## Parity harness & gotchas

- Drive the control/treatment pair with `RecommenderMigrationParityTestUtils` (`com.faire.layout`,
  testFixtures) — do not hand-roll gate-flip/regenerate/fetch.
- For legacy endpoint parity, use `assertLegacyEndpointElementParity` — not a bespoke
  `assertThat(modernElement.type).isEqualTo(...)` loop. Regenerate offline layout in `setUp` or
  immediately before the call when Dynamo generation matters.
- `UnimplementedLayoutCompilerContext` — override sessionData/retailer/navigationTree, `setRequestId`.
- `RecommenderRetailer.fromLayoutRetailer(...)` throws on a relaxed `LayoutRetailer` mock — build a real
  `LayoutRetailer(...)` (as `ProductsYouMayLikeHelperTest` does) instead of mocking it or `mockkStatic`-ing
  the factory.
- detekt bans `io.mockk.verify`/`slot`/`capture` — stubbing only.
- **Diffs ≠ behavior diffs.** The util compares protos as a WEB client. Many SDUI carousel fields
  (`tileWidth`, `navigationControl`, `loopBehavior`, `transitionStyle`) are web-only and inert on mobile.
  Read the field's `.proto` comment and trace a diff to its root cause before allow-listing. **Never**
  allow-list real behavior (e.g. onView XP assignments). Only invest in mobile parity if a client-honored
  field genuinely differs by platform.

## Collateral breakage (`IdentifierBasedComponentRecommender` only)

Any existing surface integration test that asserts carousel presence (e.g. `layoutComponents.single()`)
crashes with `defaultTestValue=true`: `generate()` hasn't run yet, so the SDUI recommender has no Dynamo
row and produces nothing. Fix: inject `FakeStreamingFeatureStoreServiceClient` + `TestTaskRunner`, seed
click data for the test products in `setUp()`, and call `taskRunner.runTask<GlobalLayoutCalculatorTask>()`
before the first layout fetch (pattern: `TestLayoutHelper.refreshHomepageGlobalLayout()`). Do NOT fix this
with `gate=false` — that hides the problem instead of solving it.

If the PR updates the surface template setting's default in `LayoutSettingConfigurationModule` to include
the new recommender class, do not manually override the template in these tests — trust the default; the
override is redundant and should be removed.
