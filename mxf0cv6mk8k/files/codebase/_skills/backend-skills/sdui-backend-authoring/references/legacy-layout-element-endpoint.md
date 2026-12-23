# Serving the legacy LayoutElement-only endpoint

Used by `create-sdui-recommender` (STEP 2.5) and `migrate-recommender` (when the modern
recommender must keep serving LayoutElement-only fetches after the gate flips).

When `context.convertToLegacyLayoutElementComponents` is true, wrap an equivalent
`LayoutElement` via `createLayoutElementConversionInput(...).toLegacyComponent()` — otherwise
those endpoints extract `Component.layoutElement` and drop the slot.

## When this branch is required

Several surfaces still pipe recommenders through endpoints that call
`LayoutCompiler.getLayoutElements()` (or a surface fetcher that sets
`LayoutCompilerContext.convertToLegacyLayoutElementComponents = true` on the
compiler context). Those endpoints extract `Component.layoutElement` from each
rendered component and **drop any component without one**.

Once the migration gate is ON and the legacy `LayoutElementRecommender` yields,
the modern SDUI recommender is the only contributor — but clients on the legacy
endpoint would see **nothing** unless `convert()` serves a wrapped
`LayoutElement` when `context.convertToLegacyLayoutElementComponents` is true.

**Surfaces that still use this path today** — scoped to surfaces with both an active
LayoutElement endpoint (real 7d production traffic) and an active SDUI endpoint (so the surface
genuinely serves both arms and STEP 2.5 matters). Verified by reading the actual routing, not just
class names — see the per-row notes for surprises:

| Surface           | Legacy endpoint (real client traffic)                                                                                                                                                                                                                       | Fetcher / compiler                                       |
| ----------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------- |
| Brand page        | `POST /api/v3/layout/brand-page`                                                                                                                                                                                                                            | `BrandPageLayoutFetcher.getElements`                     |
| Category / browse | `POST /api/layout/category-page` (monolith — **logged-in retailers only**, RPCs (`GetCategoryPage`) into the same `CategoryPageLayoutCompiler`); low-volume direct `POST /api/v3/layout/category-page` also exists on the same compiler                     | `CategoryPageLayoutFetcher.getElements`                  |
| Product page      | `POST /api/layout/product-page` (monolith — computes the real response in-process; the `POST /api/v3/layout/product-page` route on this same fetcher only receives a discarded shadow-read comparison, so it has ~0 direct traffic despite being live code) | `ConsolidatedProductPageLayoutFetcher.getLayoutElements` |

**Category page caveat:** logged-out traffic on `POST /api/layout/category-page` is served by a
_different_ class, `LoggedOutCategoryPageLayoutCompiler` — its SDUI composer is dormant (never
wired to a live `getSDUIPage()` call site), so recommenders reached only through that logged-out
path don't need this branch; there's no SDUI arm to keep in parity with.

**Removed from this table (confirmed SDUI-dormant):** Discover page and Logged-out store type page
both inject an `SDUI*Composer` (`SDUIDiscoverPageComposer` / `SDUILoggedOutStoreTypePageComposer`)
that has **zero call sites** for `getSDUIPage()` anywhere in the repo — both surfaces are
LayoutElement-only end-to-end today. A recommender there has no SDUI arm to dual-serve, so STEP 2.5
doesn't apply. Re-add a row here only after a real serving-path PR wires either composer to a live
endpoint.

**Not every migrated recommender needs the branch** — only when its surface still
has active clients on a LayoutElement-only endpoint above. If the surface is
SDUI-only (GET `ViewLayout` / native component path only), skip this branch.

Homepage and other surfaces that have fully moved to SDUI fetches do not need it.

## Implementation pattern

Add an early return at the top of `convert()` **before** the native SDUI builder
call. Inject `GenericServerDrivenLayoutConverter`.

```kotlin
if (context.convertToLegacyLayoutElementComponents) {
    return listOf(
        genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
            layoutElement = /* equivalent LayoutElement, see below */,
            requestId = context.requestId,
        ).toLegacyComponent(),
    )
}
// native SDUI path follows
```

Use `createLayoutElementConversionInput(...).toLegacyComponent()` — **not** the
removed `createLayoutElementComponent()` API.

### Building the `LayoutElement`

**Product carousels / grids with tiles:** prefer
`LegacyLayoutElementBuilder.buildProductCarouselElement(...)` in
`layout_compiler/LegacyLayoutElementBuilder.kt`. It mirrors
`LayoutElementEnricher` tile stamping from the same `RecommenderData` +
`TileBatch` the SDUI path uses. Reference:
`BrandPageProductsYouMightKnowSduiRecommender`.

**Banners, headers, and other non-carousel shapes:** construct a `LayoutElement`
proto that matches what the legacy recommender's `getUnpopulatedElement()` +
`updateOrRemoveElement()` + offline `generate()` stamping produced. Copy every
field the legacy element carried — type, `onClickEventName`, `displayPage`,
`platform`, `placement`, `retailerIdentifier`, `priority`, copy/colors, CTA
fields, `pageVariant`, `backgroundColor`, and `recommenderClassName` when the
legacy class name is part of the contract. Reference:
`BrandPageFaireSourceMiniShopHeaderSduiRecommender`.

**Identifier stamping:** global layout recommenders stamp
`identifier = ComponentRecommenderDataDynamoProvider.GLOBAL` in offline
`generate()`, not `context.identifier`. Match the legacy persistence pattern
when the predecessor extended `GlobalLayoutRecommender`.

**Do not** call legacy `LayoutElementRecommender` methods from the SDUI
recommender to build the element — duplicate the field contract explicitly or
use `LegacyLayoutElementBuilder`.

### Unit test

Add a `convert` test with
`compilerContext().setConvertToLegacyLayoutElementComponents(true)` that asserts
the returned `Component.layoutElement` (or the arguments passed to
`createLayoutElementConversionInput`) match the expected proto shape. Mock
`GenericServerDrivenLayoutConverter` to return a real
`LayoutElementConversionInput` when exercising the wrapper call.

## Horizontal spacing alignment (recommender-set binding)

When binding the modern recommender into a `RecommenderSource` block (or Guice
multibinder list) **alongside sibling recommenders on the same surface**, check
adjacent or visually-related recommenders for shared horizontal spacing:

1. Read the legacy recommender's `finalizeSDUIComponent()` and any shared
   provider/factory the SDUI path uses (`FaireSourceMiniShopComponentProvider`,
   `SDUIComponentContainerFactory.HorizontalSpacing`, carousel/grid builder
   defaults).
2. Note `responsiveHorizontalSpacing` / `HorizontalSpacing` on the legacy output
   and on siblings in the same slot family (e.g. mini-shop header + product
   grid on brand page both use `BRAND_PAGE_HORIZONTAL_SPACING`).
3. **Pre-configure the SDUI `convert()` path** to use the same spacing constant
   or builder parameter so components stay flush-aligned on the native SDUI
   path. Flag any mismatch to the user in the PR description — misaligned
   horizontal margins are a common visual regression when only the SDUI branch
   is checked via component parity tests.

The legacy LayoutElement endpoint does not carry component `style` spacing; spacing
parity is enforced on the **native SDUI** path and in `assertBannerFamilyMigrationParity`
/ carousel/grid parity helpers.

## Integration test

When the branch is required, add a `*MigrationParityTest` case using
`RecommenderMigrationParityTestUtils.assertLegacyEndpointElementParity`:

```kotlin
taskRunner.runTask<GlobalLayoutCalculatorTask>() // when offline generation matters

parityTestUtils.assertLegacyEndpointElementParity(
    migrationSetting = MIGRATE_<FEATURE>_<yymmdd>,
    componentName = legacyOnClickEventName, // NOT loggingData.componentName unless they match
) {
    retailer.getBrandPage(...).layoutElements // surface-specific legacy fetch
}
```

- `componentName` is the element's `onClickEventName`, not the SDUI
  `loggingData.componentName` unless they are the same string.
- The closure runs once per arm (gate off / on); regenerate cached layout inside
  the test class `setUp` or before the call when the gate affects Dynamo rows.
- References: `BrandPageProductsYouMightKnowMigrationParityTest`,
  `BrandPageFaireSourceMiniShopHeaderMigrationParityTest`.

The util compares stable `LayoutElement` fields (type, placement, copy, tokens,
tiles by token, etc.) and intentionally ignores `recommenderClassName`,
`identifier`, and per-request impression ids. Use the returned
`LegacyEndpointParityElements` pair only for recommender-specific extras that
the util does not cover.

## Pre-flight checklist (add to PR2 description)

- [ ] Surface still has an active LayoutElement-only endpoint (table above).
- [ ] `convert()` early branch with `createLayoutElementConversionInput(...).toLegacyComponent()`.
- [ ] `LayoutElement` fields match legacy contract (or `LegacyLayoutElementBuilder` for product carousels).
- [ ] Global vs per-identifier `identifier` stamping matches legacy offline `generate()`.
- [ ] Horizontal spacing aligned with sibling recommenders in the same `RecommenderSource` group.
- [ ] Unit test for `convertToLegacyLayoutElementComponents` branch.
- [ ] `assertLegacyEndpointElementParity` in `*MigrationParityTest` (in addition to Component parity).
