# How layout pages work

Every layout service endpoint that returns components, UI elements, or tiles goes through a
`LayoutCompiler`. Nothing assembles a `ViewLayout`, `Component` list, or tiles by hand in an
action, fetcher, or composer. The compiler provides parallel recommender execution in a producer
graph, per-recommender failure isolation and owner alerting, tile enrichment and restriction
filtering, badge rendering, impression logging, pregenerated content, and template
short-circuiting.

Use this workflow whether you are creating a page, changing one (a new section, template, spacing,
experiment, or wiring change), moving a hand-built endpoint onto a compiler, or reviewing any of
those. The pieces below are not ordered steps; work on the ones your change touches, and use the
checklist at the end to confirm the page is consistent.

**Mental model.** A compiler turns a page request into a `ViewLayout`. Recommenders decide _what_
to show; the page template decides _how_ it is arranged. The compiler owns neither decision; it
owns the page's identity and orchestration.

| Piece                     | What it is                                                                                                                                           |
| ------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------- |
| `LayoutCompiler<REQUEST>` | One per page or surface. Owns display page, page template, and impression identifiers.                                                               |
| `RecommenderSource`       | Named, ordered groups of recommenders. Single source of truth for both Guice binding and the template.                                               |
| Recommender               | Decides whether a component shows and with what data, then converts it to `Component`s. Built with [create-sdui-recommender](create-recommender.md). |
| `PageTemplate`            | DSL of sections (stack / flow / column list / filterable paginated) and which source fills each.                                                     |
| `ViewLayoutProducerGraph` | Per-compiler producer graph that runs the page's producer recommenders.                                                                              |
| `LayoutCompilerContext`   | Shared, request-scoped infrastructure (session, locale, platform, identifiers). Not for page-specific data.                                          |

Framework code lives in `layout/layout-migrating/src/main/kotlin/com/faire/layout_compiler/`
(`LayoutCompiler.kt`, `LayoutCompilerContext.kt`, `LayoutRecommendersModule.kt`,
`page_template/`) and `layout/src/main/kotlin/com/faire/layout_compiler/producers/`.

## Where to start

- **Does the page already have a compiler?** Grep for `: LayoutCompiler<` and `RecommenderSource()`
  under `layout/`. Adding or changing one component on it is [create-recommender.md](create-recommender.md); this workflow
  covers the template, sections, wiring, endpoint, and page-level logging around it.
- **Where does the code go?** New Layout-owned code goes in `layout/src`, not
  `layout/layout-migrating` (see `layout-migrating-review`). Use `layout-migrating` only if the
  monolith must compile it too.
- **Is a new component type needed?** Read [identify-component.md](identify-component.md) first. If it says create or
  extend, land the proto with [define-component.md](define-component.md) and its factory with
  [build-factory.md](build-factory.md) before writing recommenders.

## Reference implementations

Copy the shape of these, not of whatever page you happen to find first:

- **Simple page (stack of producer recommenders):** Faire Pay setup complete, in
  `layout/src/main/kotlin/com/faire/layout/faire_pay/`: `FairePaySetupCompleteLayoutCompiler`,
  `FairePaySetupCompleteRecommenderSource`, `FairePaySetupCompleteLayoutFetcher`,
  `FairePaySetupCompleteRequestContext`, `FairePaySetupCompleteViewLayoutProducerGraph`,
  `bindFairePaySetupCompleteRecommendersAndGraph()` in `LayoutAppCommonModule`,
  `GetLayoutV3FairePaySetupCompleteAction`, and `GetLayoutV3FairePaySetupCompleteActionTest`.
- **Other small pages:** Orders (`layout/orders/`) and Post-ATC toast (`layout/post_atc_toast/`).
- **Shared producer feeding many recommenders:** `BrandPageFeedPlacementProducer`
  (`BrandPageCarouselGate`).
- **Lazy-loaded sections:** grep for `filterablePaginatedSection(` in compilers and
  `.getSDUIFilteredComponents(` in fetchers to find current examples.

**Do not copy** endpoints that compose SDUI without a compiler, such as `FlashSalesPageFetcher`,
`FaireSourceShopPageComposer`, `LayoutSDUIFindSimilarPageFetcher`, and
`RecommendationsLandingPageLayoutBuilder`. They predate this guidance: they construct
`ViewLayout`/`Component` directly and call `ImpressionsRecorder` themselves. If your change touches
one, prefer moving it onto a compiler (and say so in the PR) over extending the hand-built path.

Name clash: `com.faire.layout.page_template.PageTemplateSelector` (used by some of those pages) is
an older, separate template config. The compiler's template DSL is
`com.faire.layout_compiler.page_template` (`pageTemplate(...)`, `PageTemplate`).

## The pieces of a page

### Request proto and page identity

- A request message per page, e.g. `message ExamplePageLayoutRequest {}` in
  `protos/src/main/proto/indigofair/sdui/core/layout_data.proto`, holding every page-specific input
  (tokens, filters, mode flags). Follow the repo proto rules (camelCase fields; new fields can be
  renumbered freely until merged).
- A `LayoutElement.DisplayPage` value (same file, `enum DisplayPage`) and a `DisplayPageType` value
  (`sdui/core/server_driven_layout_view.proto`, `SDUI_*_PAGE`). `displayPage` is the Dynamo
  storage key for pregenerated content; `displayPageType` goes into component logging.
- Land new protos first if clients call a new endpoint. Run `proto-blast-radius-review` checks when
  touching existing messages.

### Compiler

```kotlin
@Singleton
class ExamplePageLayoutCompiler @Inject internal constructor() :
    LayoutCompiler<ExamplePageLayoutRequest>(
        displayPage = DisplayPage.EXAMPLE_PAGE,
        displayPageType = DisplayPageType.SDUI_EXAMPLE_PAGE,
        badgeRenderingConfig = { LegacyRenderingConfig.DISCOVER },
        viewInstanceIdentifier = { request -> request?.examplePageToken },
    ) {
    override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate =
        pageTemplate(ExamplePageRecommenderSource) { recs, _ ->
            stackSection(
                isRequiredForInteractivity = true,
                style = null,
                rowSpacing = ResponsiveValue.uniform(Spacing.L),
            ) {
                componentGroup(recs.header)
                componentGroup(recs.carousels)
            }
        }
}
```

Constructor arguments:

- `displayPage` / `displayPageType`: page identity.
- `badgeRenderingConfig`: default badge rendering for tiles on this page; recommenders can
  override it through `RecommenderConfig.badgeRenderingConfigOverride`.
- `viewInstanceIdentifier`: distinguishes instances of the same page (e.g. the product token on
  PDP). Goes into `ViewLoggingData`. Default `null`.
- `containerIdentifier`: distinguishes multiple SDUI containers on one page. Default `null`.
- `regenerateSyncIfEmpty`: only for identifier-based recommenders; runs `generate()` inline when
  the identifier has no Dynamo row. Leave `false` unless the page has identifier-based
  recommenders that must render before a backfill.

Other overrides: `getImpressionBasePath()` (impression path prefix), `componentStyleAdjustments`
(see `page-templates.md`), and `setAdditionalContext` (rare; prefer the typed request).

Tag the page's classes (fetcher, action, producer graph, recommenders) with `@TagProductArea` for
the owning team.

### Recommender source

```kotlin
internal object ExamplePageRecommenderSource : RecommenderSource() {
    val header = source { recommender<ExampleHeaderProducerRecommender>() }
    val carousels = source {
        recommender<ExampleTrendingProductsProducerRecommender>()
        recommender<ExampleFeaturedBrandsProducerRecommender>()
    }
}
```

- Each `source { }` is a named group the template places; declaration order inside it is render
  order within the group.
- Declare every recommender the page can ever use, including ones a template variant places
  conditionally.
- A source that varies per request (a class with constructor flags) needs the union of all
  variants bound in Guice.
- Build each recommender with [create-sdui-recommender](create-recommender.md). Default to producer recommenders.

### Producer graph

```kotlin
@ProducerGraph
@TagProductArea(ProductArea.SOME_AREA)
@LayoutCompilerExecutor
@Dependency(BaseLayoutCompilerSubgraph::class)
@Dependency(ExampleHeaderProducerRecommender::class)
@Dependency(ExampleTrendingProductsProducerRecommender::class)
@Dependency(ExampleFeaturedBrandsProducerRecommender::class)
internal interface ExamplePageViewLayoutProducerGraph : ViewLayoutProducerGraph
```

Lives in `layout/src/main/kotlin/com/faire/layout_compiler/producers/`. `BaseLayoutCompilerSubgraph`
provides recommender orchestration, tile enrichment, template-driven SDUI rendering, pregenerated
content, and backend impression logging. **Every producer recommender on the page needs a
`@Dependency` here or it never runs.** Shared producers that recommenders inject need one too.

### Guice wiring

In the `LayoutRecommendersModule` subclass that owns the surface (usually `LayoutAppCommonModule`;
some surfaces have their own, such as `BrandPageRecommendersModule`), a private bind method called
from `configure()`:

```kotlin
private fun bindExamplePageRecommendersAndGraph() {
    bindRecommendersFromSource<ExamplePageLayoutCompiler>(ExamplePageRecommenderSource)

    newMapBinder<KClass<out LayoutCompiler<*>>, ViewLayoutProducerGraph>().apply {
        addBinding(ExamplePageLayoutCompiler::class).to<ExamplePageViewLayoutProducerGraphImplementation>()
    }
}
```

- `bindRecommendersFromSource` is required; a compiler without a bound source has no recommenders.
- The producer-graph binding is what runs producer recommenders. Without it the compiler falls
  back to the generic `ViewLayoutProducerGraph`, which has no producer recommenders, and the page
  renders empty.
- Per-request sources: `bindRecommendersFromSource<C>(unionOf(SourceA(flag = true), SourceA(flag = false)))`.
- A dual-deployed compiler mirrors the binding in the monolith's `BackendLayoutModule`, excluding
  recommenders that only exist in the layout service.

### Request data and shared context

- **Page-specific data lives on the typed request.** Recommenders read it with
  `context.typedRequest<ExamplePageLayoutRequest>() ?: return@produced null`. Never add fields to
  `LayoutCompilerContext`; it is for infrastructure shared across compilers, set once before any
  recommender runs.
- **Resolve repeated per-request values once.** If every recommender needs the same non-fetched
  values (retailer token, session data, request id), add a small resolver like
  `FairePaySetupCompleteRequestContext`.
- **Shared fetched context goes in its own producer.** If several recommenders need the same
  fetched value, or one recommender's visibility depends on another's, add a producer for that
  decision and inject its output into each recommender's `@Produces` method. Do not use
  `finalAdjustment()` for this (see [create-sdui-recommender](create-recommender.md), cross-recommender behavior).

### Endpoint

The action stays thin: authenticate, validate input, gate the endpoint if needed, call a fetcher.
The fetcher builds the request and calls the compiler:

```kotlin
@Singleton
@TagProductArea(ProductArea.SOME_AREA)
class ExamplePageLayoutFetcher @Inject internal constructor(
    private val compiler: ExamplePageLayoutCompiler,
) {
    fun getPage(retailerToken: Token<RETAILER>, request: ExamplePageLayoutRequest): ViewLayout =
        compiler.getSDUIPage(identifier = retailerToken.id, request = request)
}
```

- `identifier` is the Dynamo row key for identifier-based recommenders (usually the retailer
  token) and is available to recommenders as `context.identifier`.
- Optional `getSDUIPage` parameters: `secondaryIdentifier` (e.g. a category scope for
  pregenerated rows), `pageTemplate` (override the compiler's template), `requestId` /
  `dataFetchIdentifiers` (correlate logging across fan-out).
- Follow `endpoints-backend`, `endpoint-input-validation`, and the authz skills for the action.

### Page template

See `page-templates.md` for section types, responsive counts and widths, conditional
groups and interleaving, empty sources, per-component styling, and choosing a template by setting.

- The template controls which recommenders run. `produced { }` short-circuits a producer
  recommender whose source the current template does not reference.
- Two `componentGroup`s on the same source do not duplicate components; a per-source cursor keeps
  advancing.
- Prefer styling components in the recommender's `convert()`. Use `componentStyleAdjustments`
  only for a rule that applies across many components.

### Lazy-loaded sections

Sections that load after the initial page (infinite feeds, filterable grids) use a
`filterablePaginatedSection` placeholder plus a batch endpoint that calls
`getSDUIFilteredComponents`. See `lazy-loaded-sections.md`.

### Template-level experiments

- Branch in `getPageTemplate()` on a setting to change sections, spacing, or group order. For two
  completely different experiences, return a separate template or a parameterized source.
- Keep wiring compatible with every variant: bind the union of sources and add every producer
  recommender of every variant to the producer graph. Gate each recommender's `produced { }` on
  the setting where needed.
- Record assignment where the user is guaranteed to see the difference. If the change may not be
  seen (below the fold), assign on view from a component instead; recommender-level patterns,
  including the control no-op carrier, are in [create-sdui-recommender](create-recommender.md) (experiments).

### Impression logging

The framework mints impression ids for every product and brand tile, stores one impression
request per fetch, and records component, product-tile, and brand impressions for everything
rendered. Nothing is recorded for an empty page. **Do not mint impression ids or call
`ImpressionsRecorder` / `LayoutImpressionsRecorder` from a fetcher, action, or recommender on a
compiled page.**

Page-level knobs: `viewInstanceIdentifier` and `containerIdentifier` (populate `ViewLoggingData`)
and `getImpressionBasePath()`. Component-level knobs (`onClickEventName`,
`componentContainerData`, `ComponentLoggingSpec`) are in [create-sdui-recommender](create-recommender.md) (impression
logging).

### Tests

- **Each recommender:** unit tests plus at least one real-page integration test, per
  [create-sdui-recommender](create-recommender.md). Component tests are optional extra coverage.
- **The page:** at least one integration test that calls the real action or fetcher with
  `@MiskTest(startService = true)`, selects a template variant, and asserts the rendered
  components by `loggingData.componentName` (`getComponentsByName`), tile count/tokens, and proto
  kind. Cover endpoint gating (not found / unauthorized) here too. Reference:
  `GetLayoutV3FairePaySetupCompleteActionTest`.
- **Lazy-loaded sections:** one integration test for the batch endpoint asserting components and
  pagination fields.
- **Templates with logic** (conditional groups, variant selection): unit-test the template
  decision against a `SourceComponentMap`; see `PageTemplatesTest`.

Use `choose-tests-for-changes-backend` before pushing, and `run-bazel` to build and test.

## Checklist

Use this to finish a change or to review one:

- [ ] The endpoint returns what a compiler produced; no hand-built components, tiles, or
      `ViewLayout`s.
- [ ] Every producer recommender is in the `RecommenderSource`, has a `@Dependency` on the page's
      producer graph, and the graph is bound to the compiler.
- [ ] Every template variant's sources are covered by `bindRecommendersFromSource`.
- [ ] No SDUI protos constructed outside a factory or builder; no `.copy()` of a builder's output.
- [ ] No fetching in `convert()` or in the template.
- [ ] No page-specific fields on `LayoutCompilerContext`.
- [ ] No manual impression minting or recording on a compiled page.
- [ ] No `finalAdjustment()` where a shared producer can decide up front.
- [ ] No experiment checks in `generate()` of identifier-based or global recommenders.
- [ ] Unit tests per recommender plus at least one real-page integration test that renders the
      change.
