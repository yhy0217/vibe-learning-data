# Create a new SDUI recommender

Build the requested recommender as a brand-new `ComponentRecommender` — new behavior with
no legacy `LayoutElementRecommender` predecessor to port, no `MIGRATE_*` gate, and no
old-vs-new Component parity test against a predecessor.

If a legacy recommender already owns this slot and the task is to **port** it to SDUI, stop and
follow [migrate-recommender.md](migrate-recommender.md) instead — it uses this workflow to build the modern recommender,
then adds extraction, gate, and predecessor parity.

If the page or endpoint the recommender belongs to has no `LayoutCompiler` yet, or the change
also touches the page itself (a section, lazy-loaded feed, template, or wiring), read
[layout-pages.md](layout-pages.md). It covers the compiler, `RecommenderSource`, page template, producer graph,
Guice wiring, and endpoint; this workflow covers each recommender.

**Even for net-new recommenders:** if the target surface still exposes a LayoutElement-only fetch
path (`POST /api/v3/layout/brand-page`, `category-page`, `product-page`, etc.), `convert()` must
also serve a wrapped `LayoutElement` when
`context.convertToLegacyLayoutElementComponents` is true (see STEP 2.5). Without that branch,
clients on the legacy endpoint see nothing even though the native SDUI path works.

**Before you start:** if you're not sure a new component/tile is actually needed, read
[identify-component.md](identify-component.md) first — reusing an existing component may mean you only need a
new recommender wired to it, not new SDUI-building code at all. If component identification recommends
Create New or Extend, read [define-component.md](define-component.md) and land the proto (then
[build-factory.md](build-factory.md)) before writing recommender `convert()`. If an existing proto
needs new bespoke chrome that no shared factory covers, follow [build-factory.md](build-factory.md)
(with a Figma link) rather than hand-rolling it inside the recommender. Skip
[visualize-component.md](visualize-component.md) when the proto is brand-new and clients have not
merged renderers for it yet. An extended existing type may still be visualized.

- [STEP 1 — Choose a persistence pattern](#step-1--choose-producer-vs-identifierglobal-the-persistence-pattern)
- [STEP 2 — Reuse builders and factories](#step-2--reuse-shared-sdui-buildersfactories-never-hand-build-tiles-or-chrome)
- [STEP 2.5 — Check legacy endpoint support](#step-25--legacy-layoutelement-endpoint-dual-path-when-the-surface-still-has-one)
- [STEP 3 — Design the data model](#step-3--design-the-data-object-only-dynamic-fetch-derived-content)
- [STEP 3.5 — Handle experiments and impressions](#step-35--experiments-and-impression-logging)
- [STEP 4 — Wire it up](#step-4--wire-it-up)
- [STEP 5 — Write mandatory tests](#step-5--mandatory-tests)
- [STEP 6 — Validate](#step-6--validate--pr)

## STEP 1 — Choose Producer vs. Identifier/Global (the persistence pattern)

Every `ComponentRecommender<DATA, UPDATED>` fits one of three shapes
(`layout/layout-migrating/src/main/kotlin/com/faire/layout_compiler/`):

| Type                                                     | `generate()`                                                                                                                                                                                                                                                                                                                                                                                                                                             | Storage                                                             | When to use                                                                                                                                                                                                   |
| -------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **`ComponentProducerRecommender<UPDATED>()`**            | Not implemented — the base class seals it to always return `null`, along with `update()`. The recommender is itself a `Producer`: it declares a `@Produces fun produces(context): RecommenderData?` method and calls `produced(context) { ... }` (`layout_compiler/ComponentProducerRecommender.kt`) inside it to run the fetch, with the same per-recommender failure isolation and page-template short-circuiting the legacy pipeline used to provide. | Never reads or writes Dynamo.                                       | **Default choice for new recommenders.** All the data needed to render lives in cheap, request-time sources: session/retailer/navigation-tree, settings, a fast RPC/cache read, a lightweight ranking call.   |
| **`IdentifierBasedComponentRecommender<DATA, UPDATED>`** | `generate(context, identifier)` runs once per identifier **offline**, persists `DATA` to Dynamo (layout-calculator job, ~1h read-through cache, 60d row TTL). `update(context, data)` runs per-request against the persisted row.                                                                                                                                                                                                                        | Writes its own Dynamo column, keyed by `getRecommenderClassName()`. | The recommender needs data keyed per identifier (retailer, brand, category) that's expensive to compute — an ML ranking call, a heavy DB scan, a fan-out fetch — and that cost must not run on every request. |
| **`GlobalComponentRecommender<DATA, UPDATED>`**          | Same as identifier-based but `generate(context)` has no `identifier` — one set of rows for the whole page type, not per-identifier.                                                                                                                                                                                                                                                                                                                      | Same Dynamo mechanics as above.                                     | Same as identifier-based, but the precomputed data isn't scoped to a single identifier (e.g. a sitewide ranked list).                                                                                         |

**Decision rule:** default to `ComponentProducerRecommender`. Only reach for
Identifier/Global when you can name the specific expensive-per-request cost that offline
precomputation avoids — "it might be nice to cache this" is not sufficient justification; if the
underlying fetch is already fast or already cached by the service it calls, a producer recommender
is simpler, has no staleness window, and needs no offline-generation test setup. When in doubt,
start with a producer and revisit only if a real latency/load problem shows up.

Minimal producer shape:

```kotlin
@Singleton
@TagProductArea(ProductArea.SOME_AREA)
class FooSduiRecommender @Inject constructor(...) : ComponentProducerRecommender<FooData>() {
    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            val x = ... ?: return@produced null
            // fetch/compute here — the only place a producer recommender is allowed to fetch
            FooData(...)
        }
    }

    override fun convert(context: LayoutCompilerContext, data: FooData, batch: TileBatch): List<Component> {
        // shared builder call, see STEP 2 — no fetch here
    }
}
```

Add the recommender class itself as a `@Dependency` on the surface's `ViewLayoutProducerGraph`
(an existing per-compiler graph interface in
`layout/src/main/kotlin/com/faire/layout_compiler/producers/`) — see STEP 4 for the full wiring,
including what to do when the surface has no producer graph yet.

Every concrete recommender also needs a `@TagProductArea(ProductArea.X)` tag — see STEP 4.8 for
how to pick the value.

If you do need Identifier/Global, the minimal shape is:

```kotlin
@TagProductArea(ProductArea.FOO)
class FooSduiRecommender @Inject constructor(...) : IdentifierBasedComponentRecommender<FooData, FooUpdatedData> {
    override fun generate(context: LayoutCalculatorContext, identifier: String): List<FooData>? {
        // offline: expensive fetch → recovery keys / ranked tokens only, see STEP 3
    }
    override fun update(context: LayoutCompilerContext, data: FooData): FooUpdatedData? {
        // per-request: light enrichment only; do NOT redo the expensive fetch here
    }
    override fun convert(context: LayoutCompilerContext, data: FooUpdatedData, batch: TileBatch): List<Component> {
        // shared builder call, see STEP 2 — no fetch here either
    }
}
```

**Pregeneration is not a free cache.** Before choosing Identifier/Global, account for its ongoing
costs:

- **Staleness.** Global rows regenerate once a day (`GlobalLayoutCalculatorTask`, 02:30 PT) plus a
  1h read cache. Per-identifier rows refresh only through `LayoutCalculatorV2Job` subclasses
  (`refreshThresholdHours`), which must be published from events or manual backfills.
- **Rollout needs a backfill.** Until rows are generated, a new identifier-based recommender shows
  nothing for most identifiers, unless the compiler sets `regenerateSyncIfEmpty = true`, which
  runs `generate()` inline on a Dynamo miss and writes the row back async.
- **Changing persisted `DATA` is a migration.** Storage is one Dynamo item keyed
  `identifier#displayPage#secondaryIdentifier`, with one JSON column per recommender class name and
  a 60-day TTL. Renaming the class orphans its column. To change the `DATA` shape safely:
  1. Add a `…V2` recommender with the new `DATA` alongside V1, sharing the common logic.
  2. Both keep generating; gate which one `update()` returns behind a setting.
  3. Backfill or wait for regeneration, flip the gate, then delete V1.
- **Never read or record settings in `generate()`.** It can run async and offline, so experiment
  assignment there is wrong. Check settings in `update()` (or `produces()` for producers).

As a cheaper middle step, if a producer's fetch is expensive but a cache read is fast, add a cache
behind the producer before reaching for pregeneration.

## STEP 2 — Reuse shared SDUI builders/factories; never hand-build tiles or chrome

Check in this order before writing any tile/component construction by hand:

1. **Recommender-level builders** (`com.faire.layout.recommendations.sdui`, `layout-migrating`
   module — the highest layer, prefer these whenever the output shape fits):
   - Product: `RecommenderProductCarouselBuilder.buildProductCarousel(...)`,
     `RecommenderProductGridBuilder.buildStandardProductGrid()` /
     `buildLargeProductGrid()` / `buildExpandableProductGrid()`,
     `RecommenderProductTileResolver.resolveProductTiles(...)` (the recover→order→build step the
     two builders above share).
   - Brand: `RecommenderBrandCarouselBuilder.buildBrandCarousel(...)`,
     `RecommenderBrandGridBuilder.buildStandardBrandGrid()` / `buildExpandableBrandGrid()`,
     `RecommenderBrandTileResolver.resolveBrandTiles(...)`.
   - There is no `SduiProductCarouselBuilder` / `SduiProductGridBuilder` — those names don't
     exist; don't guess at them.
2. **Low-level SDUI primitive factories** (`com.faire.layout.server_driven_ui_converters.utils`,
   `core-layout` module) when no recommender-level builder covers your output shape — all
   `object` singletons: `SDUICarouselComponentFactory`, `SDUIGridComponentFactory`,
   `SDUIButtonComponentFactory`, `SDUISpacerComponentFactory` (emit an assignment-only/no-op
   component), `SDUIDividerComponentFactory` (horizontal-line/visual separator — use this, not
   `SDUISpacerComponentFactory`'s deprecated `HORIZONTAL_LINE` variant), `SDUIComponentContainerFactory`
   (container spacing/logging spec), `SDUIImageTileFactory`,
   `SDUIVisualNavTileFactory`,
   `SDUIProductTileFactory`, `SDUIBrandTileFactory`, `SDUITextFactory.createSDUIText(...)`, plus
   banner/marketing/promo factories (`SDUIBannerComponentFactory`, `SDUIMarketBannerComponentFactory`,
   etc.) for non-recommender content.
3. **Surface-specific helper classes** already used by sibling recommenders on the same surface
   (e.g. `BrowseTabTileGridUtils`, `CategoryCtaLinkUtil`, `VisualNavCategoryTileResolver`,
   `SDUINavigationLinkResolver`) — check for one before adding surface-specific logic inline.
4. **Legacy endpoint helpers** (when STEP 2.5 applies): `GenericServerDrivenLayoutConverter`,
   `LegacyLayoutElementBuilder.buildProductCarouselElement` (`layout_compiler` module).

For standard product-tile carousels on the logged-in retailer or Markets homepage, use
`HomepageProductCarouselStyle` with `RecommenderProductCarouselBuilder`. See the
[homepage product carousel guide](../../../../layout/src/main/kotlin/com/faire/layout/homepage/.agents/skills/homepage-product-carousels/SKILL.md)
for styling, tests, and exceptions.

Expected layering: recommender → surface helper (optional) → `Recommender*Builder` (optional) →
`SDUI*Factory`. `convert()` should stay thin — a builder/factory call, not hand-assembled
`Component`/`Tile`/proto construction. If no existing builder/factory covers a genuinely new
output shape, **extend one or add a new one** (following the existing `Recommender*Builder`
pattern — a `@Singleton` class in the same package) so the next recommender inherits it, rather
than inlining bespoke SDUI assembly in your recommender. Never post-hoc `.copy()` a
builder/factory's output to tweak a field — add a parameter to the builder call instead.

## STEP 2.5 — Legacy LayoutElement endpoint dual-path (when the surface still has one)

Some surfaces still run recommenders through fetches that set
`LayoutCompilerContext.convertToLegacyLayoutElementComponents = true` and return only
`Component.layoutElement` (dropping components without one). Brand page, category page, and
product page are the surfaces confirmed to have both an active LayoutElement endpoint and an
active SDUI endpoint today — see the surface table in
[legacy-layout-element-endpoint.md](legacy-layout-element-endpoint.md).
Discover and logged-out store type are LayoutElement-only with no live SDUI arm at all (their
`SDUI*Composer`s are never called) — STEP 2.5 does not apply there; skip this branch entirely on
those surfaces rather than adding a legacy dual-path with nothing to keep in parity.

**Pre-flight:** grep the surface's layout fetcher / `GetLayoutV3Action` for `getLayoutElements` or
`getElements`. If the new recommender is wired into such a surface, add the dual-path in
`convert()` even though there is no legacy predecessor.

Inject `GenericServerDrivenLayoutConverter`. At the **top** of `convert()`, before the native
SDUI builder:

```kotlin
if (context.convertToLegacyLayoutElementComponents) {
    return listOf(
        genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
            layoutElement = /* LayoutElement contract for this recommender */,
            requestId = context.requestId,
        ).toLegacyComponent(),
    )
}
```

- **Product carousels / grids:** `LegacyLayoutElementBuilder.buildProductCarouselElement(...)`.
- **Banners, headers, other shapes:** build a `LayoutElement` with the fields legacy clients on
  that surface expect (`type`, `onClickEventName`, `displayPage`, `platform`, `placement`, copy,
  colors, `priority`, etc.). There is no predecessor to copy from — define the contract from
  product requirements and sibling recommenders on the same surface.
- Set `onClickEventName` on `RecommenderData` / `UPDATED` to the stable string the legacy
  endpoint will key on; it doubles as the integration-test lookup for
  `assertLegacyEndpointElementParity`.

Do **not** call legacy `LayoutElementRecommender` methods. Do **not** skip this branch because
the recommender is "net-new" — the surface's legacy endpoint is independent of whether a
predecessor class existed.

## STEP 3 — Design the `data` object: only dynamic, fetch-derived content

This is the part agents get wrong most often. A `RecommenderData` type (whether it's the
`DATA` a `generate()` persists, or the `UPDATED` an `update()` returns) exists to carry **what
was fetched or computed** — not to cache things that are already cheap to resolve or that never
change per call.

**Base shape** (`layout_compiler/RecommenderData.kt`):

```kotlin
interface RecommenderData {
    val identifier: String?
    val recommenderClassName: String?
    val onClickEventName: String?
    val type: ComponentType?
    val placement: LayoutElement.Placement? get() = null
}
```

Prefer the composable mixins already defined there over hand-rolled tile-fetch logic —
`RecommenderDataWithProductTiles`, `RecommenderDataWithBrandTiles`,
`RecommenderDataWithFlashSaleTiles`, `RecommenderDataWithInsightTiles`,
`RecommenderDataWithCategoryTiles`, `RecommenderDataWithImageFanTiles`,
`RecommenderDataWithPlatform`, `RecommenderDataWithPriority`,
`RecommenderDataWithSecondaryIdentifier`, `RecommenderDataWithCTALink`. The shared builders in
STEP 2 consume these interfaces directly (e.g.
`RecommenderProductCarouselBuilder.buildProductCarousel(data: RecommenderDataWithProductTiles, ...)`).

### What belongs where

| Layer                                             | Produced by                                                                                | Applies to                                                                                                                                                                                                                                                                                                             | Holds                                                                                                                                                                                                                                            | Does NOT hold                                                                                                                                                                                                                             |
| ------------------------------------------------- | ------------------------------------------------------------------------------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `DATA`                                            | `generate(context, identifier?)`                                                           | **Identifier-based/Global only** — producer recommenders never implement `generate()`, so they have no `DATA` layer at all (their `DATA` type is the framework's placeholder `RecommenderSeed`).                                                                                                                       | Recovery keys / ranked tokens, `identifier`, `secondaryIdentifier`, other stable fetch results that justify offline precomputation, persisted to Dynamo.                                                                                         | Anything locale-, session-, or experiment-dependent — it would go stale between generation and request.                                                                                                                                   |
| `UPDATED`                                         | `update(context, data)` (Identifier/Global); `produces(context)`/`produced { }` (producer) | **All recommender types** — for Identifier-based/Global this runs per-request against the persisted `DATA` row; for a producer recommender, the `@Produces` method's `produced { }` block is where the (per-request) fetch itself happens, since there's no offline `DATA` to enrich. In-memory only, never persisted. | Per-request **variable** results: recovery keys (producer case), platform-derived names, logging/eligibility fields resolved from session state, genuinely dynamic copy that depends on request-scoped state (e.g. an active incentive variant). | **Fixed/static localized copy** (a carousel or grid title that's the same on every request) and **static styling** (spacing, navigation-control, chrome that doesn't vary by request) — these belong in `convert()`, not the data object. |
| `convert()` (or the shared builder call it makes) | `convert(context, data, batch)`                                                            | **All recommender types.**                                                                                                                                                                                                                                                                                             | Fixed title/copy resolved directly via `stringTranslator.get(SOME_STRING_KEY)`, passed straight into the builder call. Static styling passed as explicit builder parameters.                                                                     | A data fetch — `convert()` must never fetch, for any recommender type.                                                                                                                                                                    |

**The concrete anti-pattern to avoid:** don't inject `StringTranslator` into a `*RecommendationService`
or a `DATA`/`UPDATED` class just to resolve a fixed title once and stash it on the data object.
Resolve it in `convert()` and pass it straight to the builder (`title = stringTranslator.get(...)`);
colocate the string key as a `private const val` at the top of the recommender file
(e.g. `CAROUSEL_TITLE_STRING_KEY`) so it's easy to find. Use a public `companion object` constant
only if another file, such as a test, must reference the key. The only time translated text belongs on
the data object is when the specific copy varies per request/experiment and can't be resolved as a
plain constant lookup in `convert()` — in that case it lives on `UPDATED`, never on `DATA`.

Example of this DATA/UPDATED split, spelled out in the recommender's own KDoc (the category page buy-from-samples
recommender under `layout/src/main/kotlin/com/faire/layout/category_page/retailer_layout_recommenders/` follows it):

```kotlin
/**
 * Offline-generated data persisted to Dynamo ... Holds only the ranked product recovery keys and
 * the category scope (secondaryIdentifier); it must not carry locale-dependent copy, which is
 * resolved per request in ExampleCarouselSduiRecommender.update and lives on
 * ExampleCarouselSduiUpdatedData.
 */
data class ExampleCarouselSduiData(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String?,
    override val secondaryIdentifier: String?,
    override val recoveryKeys: List<ProductForEnrichment>,
) : RecommenderDataWithProductTiles, RecommenderDataWithSecondaryIdentifier

/**
 * Request-scoped result of update(): the filtered product recovery keys plus the per-request
 * translated copy. Never persisted to Dynamo.
 */
data class ExampleCarouselSduiUpdatedData(
    ...,
    val mainText: String,
    val descriptionText: String?,
) : RecommenderDataWithProductTiles, RecommenderDataWithSecondaryIdentifier
```

Similarly, static per-recommender-class _framework config_ (not per-request content) is fine to
set once and is a different concept entirely — `RecommenderConfig`
(`minTileOverride`, `maxTileOverride`, `filterContent`, `recommenderClassNameOverride`,
`badgeRenderingConfigOverride`, `includeSalesPausedProducts`) is compile-time metadata about the
recommender class, not content resolved per request; it's legitimately static and doesn't belong
in `DATA`/`UPDATED` at all.

### Reading request data

- **Page-specific input comes from the typed request**, including values derived from it. Read it
  with `context.typedRequest<YourPageLayoutRequest>() ?: return@produced null`. Do not add a
  field/setter pair to `LayoutCompilerContext` for one page's data; its KDoc reserves it for
  infrastructure shared across compilers, set once before any recommender runs.
- **Shared fetched context goes in its own producer.** If several recommenders on a page need the
  same fetched value (a plan, an eligibility decision, a search response), add a `@Produces`
  producer for it and inject its output as a parameter of each recommender's `@Produces` method.
  The brand page does this with `BrandPageCarouselGate` from
  `layout/src/main/kotlin/com/faire/layout/brand_page/producers/BrandPageFeedPlacementProducer.kt`.

### Reading recovery keys

Framework filtering (brand/product restrictions when `filterContent` is set, then
`maxTileOverride`) changes the effective keys without mutating your data object. Whenever you
read recovery keys yourself, use `context.getEffectiveRecoveryKeys(data)`, never
`data.recoveryKeys`. The shared builders already do this.

## STEP 3.5 — Experiments and impression logging

### Experiments

Decide **what the experiment changes** and **where assignment is recorded**:

- **Record on the backend** when the backend decides and the user is guaranteed to see the
  difference in this response: `settings.getAndRecordAssignment(retailerSessionData, SETTING)`
  inside `produced { }` (producer) or `update()` (Identifier/Global). Never in `generate()`
  (STEP 1).
- **Record on the client, on view**, when the component may not be seen (below the fold, deep in a
  carousel). Pass
  `onView = listOf(Action(assignSetting = AssignSettingAction(settingName = SETTING.name)))` to the
  builder. For tile-level experiments, set `settingsToAssignOnView` on the tile; the tile converter
  turns it into `onView` actions.
- **Control must still log exposure.** If control renders nothing, keep returning data in control
  with `type = ComponentType.NO_OP_LAYOUT_ELEMENT` and empty recovery keys. In `convert()`, return
  an invisible assignment carrier, for example `SDUISpacerComponentFactory.buildComponent(...,
onView = onView)`. Reference:
  `layout/src/main/kotlin/com/faire/layout/brand_page/BrandPagePopularWithStoresLikeYoursSduiRecommender.kt`.

Template-level experiments (switching sections, spacing, or sources) are covered in
[layout-pages](layout-pages.md).

### Impression logging

The framework mints impression ids for every product and brand recovery key, stores one
impression request per fetch, and records component, product-tile, and brand impressions for
everything rendered. **Do not mint impression ids or call impression recorders from a
recommender.** What you control:

- `onClickEventName` on the data object: the component name and the impression sub-path
  (`<basePath>/<onClickEventName>`).
- `componentContainerData` on the builder call:
  `ComponentContainerDefinitionConverter.getProductComponentContainerData(name)` or
  `toComponentContainerData(name)`, which sets the product/brand surface container.
- `ComponentLoggingSpec` (`componentName`, `componentInstanceIdentifier`, `impressionPath`) when
  building a container with `SDUIComponentContainerFactory`, for example a category path per grid.

## STEP 4 — Wire it up

1. Add `recommender<FooSduiRecommender>()` to the target `LayoutCompiler`'s `RecommenderSource` —
   the single declaration point for both the Guice binding and the compiler's page-template
   section ordering. The `bindRecommendersFromSource<SomeCompiler>(source)` call picks it up
   automatically. That call lives in whichever `LayoutRecommendersModule` subclass binds the
   compiler: `LayoutAppCommonModule`, a surface module such as `BrandPageRecommendersModule` or
   `BrowseTabRecommendersModule`, and/or the monolith's `BackendLayoutModule`. It reclassifies the
   recommender into the
   producer-based multibinder set based on its `ComponentProducerRecommender` supertype: no
   separate multibinder or `bindRecommenderData` call needed.

   **Producer-graph wiring (in addition to the step above):** add
   `@Dependency(FooSduiRecommender::class)` to the target surface's `ViewLayoutProducerGraph`
   interface in `layout/src/main/kotlin/com/faire/layout_compiler/producers/`. If the surface has
   no producer graph yet, create one (a small `@ProducerGraph` interface extending
   `ViewLayoutProducerGraph`, tagged `@LayoutCompilerExecutor` and `@TagProductArea`, with
   `@Dependency(BaseLayoutCompilerSubgraph::class)` plus one `@Dependency` per producer recommender
   on that surface — copy the shape of any existing file in that directory) and bind it in
   `LayoutAppCommonModule`'s (and the monolith's `BackendLayoutModule`'s, if dual-deployed) binding
   method:

   ```kotlin
   newMapBinder<KClass<out LayoutCompiler<*>>, ViewLayoutProducerGraph>().apply {
       addBinding(SomeLayoutCompiler::class).to<SomeViewLayoutProducerGraphImplementation>()
   }
   ```

   A compiler with only producer recommenders on it needs the graph binding to run at all —
   `bindRecommendersFromSource` alone registers the Guice set but does not wire the producer DAG.

   If the target compiler is bound via `bindRecommendersFromSource` in both the monolith's
   `BackendLayoutModule` and layout-app's `LayoutAppCommonModule`, also check the monolith's
   binding call site. This only matters when the compiler is partially migrated to layout
   service: if the new recommender is layout-only (no monolith implementation, typically
   because a dependency it needs isn't wired into the monolith's Guice graph), exclude it
   explicitly from the monolith binding (`source.allRecommenders - FooSduiRecommender::class`) —
   otherwise Guice injector creation breaks in the monolith. If the recommender has a real
   monolith implementation too, no change is needed there.

2. **Surface readiness:** if a sibling recommender's existing `finalAdjustment()` assumes every
   sibling is LayoutElement-backed, port it first
   (see [migration workflow](migrate-recommender.md)'s "Surface conflict-removal" section — the same porting rules
   apply whether the first native recommender on a surface is a migration or brand-new).
3. **Positioning:** within the `RecommenderSource`'s `source { }` block, `recommender<X>()`
   insertion order determines carousel/component position when `template == null`. If the surface
   builds its template from a setting + explicit mapping (homepage, PDP, browse) instead, add the
   new class name to that mapping/template list explicitly — declaration order alone won't place it.
   Some surfaces (Homepage, SeeMore, Discover, and PDP in-flight) are migrating this flat
   mapping to a typed **page-template DSL** instead
   (`layout_compiler/page_template/`: `RecommenderSource`, `PageTemplateDsl`,
   `LayoutCompiler.getPageTemplate()`) — a `RecommenderSource` subclass declares named,
   ordered groups of recommender classes (`source { recommender<X>() }`), and
   `getPageTemplate()` places those named sources into `stackSection`/`flowSection` blocks. If
   the target surface already has a `RecommenderSource`, add the new recommender to the
   appropriate named source there instead of (or in addition to, during a dual-path rollout) the
   legacy mapping. Check the surface's `LayoutCompiler` for a `getPageTemplate()` override before
   assuming the flat-mapping approach is what's live.
   Add the recommender to every template variant in which it is intended to appear. The real-page
   integration test in STEP 5 must explicitly select at least one such variant and assert that it
   renders. Variants that intentionally exclude the recommender need no presence assertion, but
   they do not satisfy this requirement. If variants use materially different wiring paths, cover
   each path.
4. **Horizontal spacing vs siblings.** When the new recommender sits in a `RecommenderSource` block
   next to related chrome (header + grid, banner + carousel, etc.), read adjacent recommenders and
   shared providers for `responsiveHorizontalSpacing` / `HorizontalSpacing` and match them in
   `convert()` so the component aligns flush with its neighbors. Flag spacing choices in the PR if
   non-obvious. Full spacing + legacy-endpoint checklist:
   [legacy-layout-element-endpoint.md](legacy-layout-element-endpoint.md).
5. **Legacy LayoutElement endpoint.** If STEP 2.5 applies, confirm the recommender is registered
   in the same `RecommenderSource` / template list that the legacy fetch uses (not only the native
   SDUI GET path). The dual-path `convert()` branch is what makes the slot visible on
   `POST /api/v3/layout/...` LayoutElement responses.
6. **Cross-recommender behavior:** if the new recommender should show or hide depending on a
   sibling (mutual exclusion, deduplication, "only one of these"), **avoid `finalAdjustment()`**.
   Extract the shared decision into its own producer that both recommenders inject as a
   `@Produces` parameter, and have each recommender decide from that output inside
   `produced { }` (see "Reading request data" in STEP 3). This keeps the rule explicit, testable
   in isolation, and parallel with the rest of the producer graph.

   Use `finalAdjustment(context, ownData, allRecommenderData)` only in rare cases where the rule
   truly depends on the final produced data of every sibling and cannot be computed up front. It
   runs sequentially in memory after all recommenders produce, and it must never fetch. When you
   do use it, check siblings with `allRecommenderData.any { it.onClickEventName == ... }` /
   `.recommenderClassName`; `filterIsInstance<LayoutElementRecommenderDataInterface>()` silently
   drops SDUI siblings. Don't add compiler-level `getAdjustedComponents` logic for a rule that can
   be expressed per-recommender.

7. No `MIGRATE_*` gate setting is needed for a brand-new recommender with no legacy counterpart —
   only add a `FeatureToggleSetting` if the recommender itself needs an experiment/rollout gate
   for its own launch.
8. **Tag product area.** Add `@TagProductArea(ProductArea.X)` to the recommender class, naming the
   product area that owns it. Pick the value that matches the team that owns this recommender's
   behavior (often the same area as the page/surface it renders on), not a generic
   `SDUI`/`LAYOUT_SERVICE` catch-all unless no more specific area fits. Every other
   `ComponentRecommender` implementation already carries this tag, which is what lets the owning
   team be attributed in cost/ownership reporting — match that convention for new recommenders too.

## STEP 5 — Mandatory tests

A from-scratch recommender has no **predecessor** to parity-test against, so there is no
`MIGRATE_*` gate flip and no old-vs-new Component parity layer. When STEP 2.5 applies, add
legacy-endpoint coverage below in addition to the two base layers. Every recommender, including
a producer recommender with no persistence, requires unit tests plus **at least one** real-page
integration test. One integration case per recommender is enough; put branch coverage in unit
tests, not in more integration tests.

Component tests are optional. Add one when you want more coverage of the recommender with real
injected collaborators than mocks give you: bind only the needed implementations and fakes in a
focused test module, call `produces()`/`convert()` directly, and assert data fields, token order,
and logging data. Load the `kotlin-testing` skill before choosing the source set.

1. **Unit test on `produces()`/`generate()`/`convert()`** — construct the recommender directly
   (not via Guice) with mocked collaborators (`mockk<>()`), so you can drive every branch cheaply.
   For a producer recommender, stub `context.layoutCompiler` to `null` in `setUp()` — needed
   because `produced { }` looks up the page template through it to short-circuit when the
   recommender isn't in the current template:
   - `produces()`/`generate()` returns `null` on the empty/ineligible cases.
   - `produces()`/`generate()` populates fields correctly from collaborators — assert on the
     data object's fields, not just non-null (cast the `RecommenderData?` result to the concrete
     data type for a producer recommender, since `produces()` returns the shared interface type).
   - `convert()` returns `[]` on no recovered tiles/content.
   - `convert()` produces the expected component shape — title, tile count/order, logging data,
     component proto kind. Recovery-key order must be preserved regardless of any internal map's
     iteration order — an easy thing to regress silently.
   - When STEP 2.5 applies: unit-test `convert()` with
     `compilerContext().setConvertToLegacyLayoutElementComponents(true)` and assert the wrapped
     `LayoutElement` (or `createLayoutElementConversionInput` arguments). Mock
     `GenericServerDrivenLayoutConverter` to return a real `LayoutElementConversionInput`.
   - When `convert()` sets container spacing (`responsiveHorizontalSpacing`, `HorizontalSpacing`),
     assert the values match sibling recommenders on the same surface (grep the `RecommenderSource`
     block and shared providers).
   - If you use `StringTranslator`, pass `NoopStringTranslator()`, which returns the key (with
     format args, `key:arg1:arg2`), so assertions check the _key_ used, not a hardcoded
     translated string.
   - For a `ComponentProducerRecommender` that calls into a real shared builder (not mocked), use
     the builder's testFixtures constructor (`layout-migrating`'s
     `RecommenderBuildersTestFactory.kt`: `testRecommenderProductCarouselBuilder(...)`,
     `testRecommenderProductTileResolver(...)`, `testRecommenderBrandCarouselBuilder(...)`, etc.)
     so the shared logic is exercised for real rather than mocked away.
   - Unit-test references: `BrowseTabC1C2ComponentsProducerRecommenderTest.kt` (pure producer, all
     collaborators mocked) and `CartDetailsPageCompleteYourCartSduiProducerRecommenderTest.kt`
     (producer, real shared builder via test-fixture factory, `UnimplementedLayoutCompilerContext`
     as the context stub). These examples cover only the unit layer; they do not replace the
     required real-page integration test.
2. **Integration test via a real page fetch** — `@MiskTest(startService = true)` +
   the surface's real app module + `RetailerUserTester`/`UserTester` + the surface's real
   `*Action`/`*LayoutGenerator`. Seed fixtures with the surface's `TestSetupHelper`, fetch the
   real page, and assert on `loggingData.componentName`, tile count/tokens, and component proto
   kind pulled via `getComponents()`/`getComponentsByName(name)`. A non-null `UpdatedData` alone
   is not sufficient — assert on the rendered `Component`.
   - Configure the request, setting, or fixture so the page selects an actual template variant
     that should include the recommender. There must always be at least one such integration case;
     add cases for other variants when they use materially different wiring paths.
   - Do not replace this with direct `generate()`/`update()`/`convert()` calls or a compiler-only
     test. Those paths cannot prove that the recommender was added to the live page template.
   - For `IdentifierBasedComponentRecommender`/`GlobalComponentRecommender`, the offline
     `generate()` step must run before the fetch or the recommender has no Dynamo row yet — run
     the surface's `*LayoutGenerator`/`GlobalLayoutCalculatorTask` first (with
     `@RunJobs(optInJobCategories = [LAYOUT])` if async job processing is involved).
   - If the new recommender changes what a pre-existing surface/page integration test asserts
     (e.g. it now renders where nothing rendered before), update that test's assertions to match
     the new real behavior — don't loosen it to whatever happens to come out.
3. **Legacy endpoint integration test (when STEP 2.5 applies)** — assert the recommender's
   `LayoutElement` appears on the surface's legacy fetch with the expected stable fields via a
   real page fixture. For migrations with a predecessor, use
   `RecommenderMigrationParityTestUtils.assertLegacyEndpointElementParity` (gate off vs on). For
   a **net-new** recommender with no predecessor, there is no control arm — instead:
   - Integration-test the legacy fetch (`getBrandPage(...).layoutElements`, etc.) and assert one
     element with the recommender's `onClickEventName` and expected `type`/copy/tokens.
   - Optionally capture the `LayoutElement` once from a reference fixture and assert the modern
     `convertToLegacyLayoutElementComponents` unit output matches that contract.
   - See [legacy-layout-element-endpoint.md](legacy-layout-element-endpoint.md)
     for fetch closure shape and field expectations.

See [testing.md](testing.md) for more setup detail (test-pinning caveats and
common collateral-breakage fixes) — it's shared with [migrate-recommender.md](migrate-recommender.md) since the mechanics of
driving a recommender's own tests are identical; skip only the `MIGRATE_*` gate flip and
predecessor Component parity layers.

## STEP 6 — Validate & PR

- Changed-files lint: `./tools/hooks/pre-commit-or-push-hook.sh commit`. Run the affected
  module's unit + integration tests until green.
- Before submit, verify the diff adds or updates a real-page integration test that selects an
  intended template and finds the new rendered component. If no such test can be written, the
  recommender is not ready to ship.
- Build and test with Bazel (see `run-bazel`).
- If opening PRs, follow the repo's branching and stacking guidance; the bottom PR targets `main`.
- A brand-new recommender is typically a single PR (add + wire + tests) unless it also requires
  extracting a new shared service or a new shared SDUI builder/factory — split those out as a
  preceding PR if they're non-trivial, same as [migrate-recommender](migrate-recommender.md)'s PR1/PR2 split.

## Guardrails

- Don't reach for `IdentifierBasedComponentRecommender`/`GlobalComponentRecommender` "just in
  case" — justify offline precomputation with a specific expensive-per-request cost, or default
  to `ComponentProducerRecommender`.
- Don't put fixed copy, static styling, or anything resolvable as a plain constant lookup into
  `DATA`/`UPDATED` — resolve it in `convert()` (STEP 3).
- Don't hand-roll tile/component construction that an existing `Recommender*Builder` or
  `SDUI*Factory` already covers (STEP 2); don't `.copy()` a builder's output — add a builder
  parameter instead.
- Don't skip the integration-test layer because the recommender is a producer, has no
  persistence, or passed its unit test — none of those prove the surface template includes and
  renders it.
- Don't use `finalAdjustment()` for show/hide rules between siblings when a shared producer can
  make the decision up front (STEP 4.6).
- Don't mint impression ids, call impression recorders, or record experiment assignment in
  `generate()` (STEP 3.5).
- If this is the surface's first non-LayoutElement recommender, budget time for the surface-prep
  work in STEP 4.2 — it's easy to underestimate.
- If the target surface still has a LayoutElement-only endpoint (STEP 2.5), do not ship native
  SDUI `convert()` alone — clients on the legacy POST path will miss the slot.
- If the task is **porting** an existing `LayoutElementRecommender`, start with
  [migrate-recommender.md](migrate-recommender.md) (it uses this workflow for construction). Net-new recommenders on legacy
  surfaces still use STEP 2.5 here but skip the migration gate.
