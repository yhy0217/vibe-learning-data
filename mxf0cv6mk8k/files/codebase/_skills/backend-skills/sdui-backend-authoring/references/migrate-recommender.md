# Migrate a layout recommender to SDUI

Migrate the requested recommender. One recommender only; **stop after PR2** — rollout, bake,
and cleanup are human-gated.

Use [create-recommender.md](create-recommender.md) to build and wire the modern
recommender. This workflow covers what [create-recommender.md](create-recommender.md) does not: LE-free extraction, the `MIGRATE_*` gate,
behavioral parity vs the legacy class, and predecessor parity tests.

You are cleared to run build/test/lint and commit/PR yourself (never `--draft`, never push to
`main`/`green`). If delegating to a subagent, give it [create-recommender.md](create-recommender.md) for
construction and pass the gate name, parity setup, and extraction rule.

## Read first

1. Playbook hub: <https://www.notion.so/3722efb5c25a81568cf3e88269040991>
2. Tracker DB via `notion-query-data-sources`,
   `collection://b673cf0c-be95-4c63-8370-044d4184565a`
3. Reference diffs: #269226, #269434, #270382, #272087; also #265217 / #265685 / #268562

## Shared infra (migration)

- `SduiComponentParity`, `SduiCarouselTestExtensions`, `SduiGridTestExtensions` (testFixtures)
- `RecommenderMigrationParityTestUtils` — including `assertLegacyEndpointElementParity` when the
  surface still has a LayoutElement-only endpoint
  ([`legacy-layout-element-endpoint.md`](legacy-layout-element-endpoint.md))

## STEP 1 — Pre-flight

- Confirm the module can import shared builders + parity fixtures; else Stage = **Blocked**, STOP
- Locate legacy `recommend()`, `updateOrRemoveElement()`, `finalizeSDUIComponent()`,
  and `finalAdjustment()`, plus any sibling `finalAdjustment()` rules that mention it
- Branch off `green`, all-lowercase, `gh stack` stack

## STEP 2 — Extract shared logic (PR1 when non-trivial)

The modern recommender must never call legacy `LayoutElementRecommender` methods — a later migration
gate on those methods would silently return null. Extract shared work into an LE-free helper both
recommenders call:

- **Trivial** (copy, spacing, small helper) → same PR as the migration
- **Non-trivial** (data fetch, or fetch mixed with LE assembly) → **PR1 first**: shared service
  (e.g. `CartPageRecentlyViewedRecommendationService.resolveCarousel()`), wire legacy to it; PR2
  is the SDUI recommender

Inject `StringTranslator`, not `LayoutElementTranslator`.

## STEP 3 — Build the modern recommender

### 3a — Create the recommender

Use [`create-sdui-recommender`](create-recommender.md) to implement
`<Surface><Feature>SduiRecommender` and its `RecommenderData`.

Migration constraints while doing so:

- Match the legacy persistence pattern (do not flatten Identifier/Global → Online)
- Keep `onClickEventName` / component name byte-identical to legacy
- Reproduce the legacy rendered output (tile type, onView, sizing, positions) via shared builders —
  find the existing legacy integration test and converter first
- For the LayoutElement dual-path ([create-sdui-recommender](create-recommender.md) STEP 2.5), mirror the legacy element's
  field contract (`getUnpopulatedElement()` + offline stamping). Prefer
  `LegacyLayoutElementBuilder.buildProductCarouselElement` for product carousels
  ([`legacy-layout-element-endpoint.md`](legacy-layout-element-endpoint.md))

### 3b — Behavioral parity audit

Before locking `update()` / `generate()`, compare legacy `recommend()`,
`updateOrRemoveElement()`, `finalAdjustment()`, and `finalizeSDUIComponent()` to the modern path.
Reproduce each item or record why it is dropped (bugs stay latent while the gate is OFF):

1. Every legacy input (request, config, session, upstream fetches)
2. Serve-time work in modern `update()`, not baked into `generate()`
3. Exact thresholds (e.g. `size < LAYOUT_ELEMENT_DATA_MIN_LIMIT`, not `isEmpty()`)
4. Side effects (`getAndRecordAssignment`, exposure recording)
5. Sibling suppression via `finalAdjustment()` on `onClickEventName` /
   `recommenderClassName` — not `filterIsInstance<LayoutElementRecommenderDataInterface>()`

Skip divergences that no SDUI client can hit. Test each real divergence so it fails on the
pre-fix code ([`testing.md`](testing.md)).

### 3c — Gate and bind

- Add `MIGRATE_<FEATURE>_<yymmdd>`, register **OFF**;
  `defaultValue != defaultTestValue`, `defaultTestValue = true`
  ([`testing.md`](testing.md))
- Legacy yields when ON (`updateOrRemoveElement()` for IdentifierBased — not `recommend()`)
- Modern contributes only when ON (typically early in `update()`)
- Bind modern immediately after its legacy pair so the slot stays stable; if Online append order
  would move it, add a `defaultTemplate` with both class names
- Prefix leftover legacy notes with `// MIGRATION CLEANUP:`

### 3d — Surface conflict-removal

If a sibling's `finalAdjustment()` suppresses this recommender, keep that rule's behavior on the
modern path. Prefer moving the shared decision into a producer that both recommenders inject and
decide from inside `produced { }` ([create-sdui-recommender](create-recommender.md) STEP 4.6). Reproduce it in modern
`finalAdjustment()` against the SDUI recommender data only when the rule depends on every
sibling's final produced data and cannot be computed up front.

Use `filterIsInstance<LayoutElementRecommenderDataInterface>()` only for Dynamo rows that expose
`.layoutElement` (e.g. `SeeMoreRecentlyViewedSduiRecommender`); never for sibling checks.

### 3e — Migration tests (before PR2)

In addition to [create-sdui-recommender](create-recommender.md) STEP 5 tests
([`testing.md`](testing.md)):

1. **Legacy yield (ON)** — legacy returns null / no migrated element
2. **Modern contents (ON)** — unit `convert()` + a mandatory real page fetch (title, tiles,
   componentName, kind). Inspect the surface's `LayoutCompiler.getPageTemplate()` and the
   `LayoutSettingConfigurationModule` mapping or `RecommenderSource` it reads to enumerate active
   variants, and add the recommender to every intended variant. Activate at least one inclusion
   variant in a real page fetch and assert that the rendered Component is present; cover additional
   variants when they use materially different wiring paths. Direct recommender or compiler calls
   do not replace this wiring coverage
3. **Component parity** — `*MigrationParityTest` via `SduiComponentParity` +
   `RecommenderMigrationParityTestUtils` (never allow-list real behavior)
4. **Legacy endpoint parity** — `assertLegacyEndpointElementParity` when STEP 2.5 applies
5. **Existing surface tests (ON)** — same UX; update assertions, do not pin the gate off in
   existing integration `@BeforeEach`

## STEP 4 — Validate

Lint changed files, run affected unit + integration tests until green with Bazel (see
`run-bazel`). Stale cached test result → `--nocache_test_results`;
`FakeInferencePipelineServiceClient` tile-count flake → rerun once.

## STEP 5 — PR

Stack with the `gh-stack` skill and open the PRs ready for review; base `main`. Restack if you
merged green. Body: Summary / Why / Related.

## STEP 6 — Tracker

Set Stage (PR1 → PR2 gated off), append PR links, set the real `MIGRATE_` name, fix Output type /
Bucket if wrong, note deviations.

## Guardrails

- All applicable migration test layers present before submit
- Never defer the real-page integration test. If the service cannot generate or fetch the
  recommender through an intended live template, mark the migration blocked instead of shipping
  wiring that no test exercises
- One recommender; stop after PR2
- Never push `main`/`green`; never `--draft`
- Shared builders unimportable → Stage = **Blocked**, STOP
