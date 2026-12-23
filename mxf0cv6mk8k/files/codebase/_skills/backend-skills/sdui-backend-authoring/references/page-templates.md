# Page templates

`getPageTemplate(context)` returns a `PageTemplate` built with
`pageTemplate(source) { recs, components -> … }` (`layout_compiler/page_template/PageTemplateDsl.kt`).
`recs` is your `RecommenderSource`; `components` is a `SourceComponentMap` of the components each
source actually rendered, so layout decisions can depend on what survived tile resolution.

Templates are plain code with no fetching. Read settings from `context` if a variant depends on
them; anything that needs a fetch belongs in a producer.

## Section types

**Stack**: a vertical list of full-width components (carousels, banners, headers).
`componentGroup(source)` places every component; the block form caps components per viewport.

```kotlin
stackSection(
    isRequiredForInteractivity = true,
    style = SectionStyle(),
    rowSpacing = responsive(
        mobileAndAbove = Spacing.XS,
        tabletAndAbove = Spacing.L,
        desktopAndAbove = Spacing.L,
        xLargeAndAbove = Spacing.L,
    ),
) {
    numComponentsRequiredForInteractivity = PageTemplate.NUM_COMPONENTS_REQUIRED_FOR_INTERACTIVITY
    componentGroup(recs.header)
    componentGroup(recs.carousels) {
        responsive(mobileAndAbove = 3, tabletAndAbove = 5, desktopAndAbove = 5, xLargeAndAbove = 5)
    }
}
```

**Flow**: a wrapping grid. Every group must set a responsive count and width with
`display(count, width)`. Widths are `ComponentWidths.ONE_HALF`, `ONE_THIRD`, `ONE_QUARTER`,
`ONE_FIFTH`, and so on.

```kotlin
flowSection(isRequiredForInteractivity = true) {
    rowSpacing = ResponsiveValue.uniform(Spacing.SPACING_NONE)
    columnSpacing = ResponsiveValue.uniform(Spacing.R)
    componentGroup(recs.productGrid) {
        responsive(
            mobileAndAbove = display(count = 4, width = ComponentWidths.ONE_HALF),
            tabletAndAbove = display(count = 6, width = ComponentWidths.ONE_THIRD),
            desktopAndAbove = display(count = 8, width = ComponentWidths.ONE_QUARTER),
            xLargeAndAbove = display(count = 10, width = ComponentWidths.ONE_FIFTH),
        )
    }
}
```

**Column list**: side-by-side columns, each filled from one or more sources. `responsiveColumns`,
`componentSpacing`, and `columnSpacing` are required.

```kotlin
columnListSection(isRequiredForInteractivity = false) {
    responsiveColumns = responsive(
        mobileAndAbove = columns(column { componentGroup(recs.main); componentGroup(recs.sidebar) }),
        desktopAndAbove = columns(
            column { componentGroup(recs.main) },
            column { componentGroup(recs.sidebar, maxComponents = 2) },
        ),
    )
    componentSpacing = ResponsiveValue.uniform(Spacing.R)
    columnSpacing = ResponsiveValue.uniform(Spacing.L)
}
```

**Filterable paginated**: a placeholder for a lazy-loaded feed. See `lazy-loaded-sections.md`.

`isRequiredForInteractivity` and `numComponentsRequiredForInteractivity` tell clients which
sections must render before the page counts as interactive; set them on above-the-fold sections.

## Conditional sections and interleaving

Use `components` to insert a block only when it can be filled. Here a featured-brands row goes
between two product-grid chunks only when enough brand tiles rendered to fill the row:

```kotlin
pageTemplate(ExamplePageRecommenderSource) { recs, components ->
    val featuredRowSize = 4
    val showFeaturedRow = components[recs.featuredBrands].size >= featuredRowSize

    flowSection(isRequiredForInteractivity = true) {
        rowSpacing = ResponsiveValue.uniform(Spacing.R)
        columnSpacing = ResponsiveValue.uniform(Spacing.R)
        componentGroup(recs.productGrid) {
            responsive(
                mobileAndAbove = display(count = 8, width = ComponentWidths.ONE_HALF),
                tabletAndAbove = display(count = 8, width = ComponentWidths.ONE_QUARTER),
                desktopAndAbove = display(count = 8, width = ComponentWidths.ONE_QUARTER),
                xLargeAndAbove = display(count = 8, width = ComponentWidths.ONE_QUARTER),
            )
        }
        if (showFeaturedRow) {
            componentGroup(recs.featuredBrands) {
                responsive(
                    mobileAndAbove = display(count = featuredRowSize, width = ComponentWidths.ONE_HALF),
                    tabletAndAbove = display(count = featuredRowSize, width = ComponentWidths.ONE_QUARTER),
                    desktopAndAbove = display(count = featuredRowSize, width = ComponentWidths.ONE_QUARTER),
                    xLargeAndAbove = display(count = featuredRowSize, width = ComponentWidths.ONE_QUARTER),
                )
            }
        }
        componentGroup(recs.productGrid) {
            responsive(
                mobileAndAbove = display(count = 8, width = ComponentWidths.ONE_HALF),
                tabletAndAbove = display(count = 8, width = ComponentWidths.ONE_QUARTER),
                desktopAndAbove = display(count = 8, width = ComponentWidths.ONE_QUARTER),
                xLargeAndAbove = display(count = 8, width = ComponentWidths.ONE_QUARTER),
            )
        }
    }
}
```

- **Groups on the same source don't duplicate.** A per-source cursor (`SourceConsumer`) keeps
  advancing, so the second `productGrid` group takes the next eight components.
- **Empty recommenders are handled for you.** A recommender that returns `null` (or renders no
  components) contributes nothing to its source, and a stack, flow, or column section whose
  sources are all empty is dropped from the layout. Do not add template guards or placeholder
  logic for empty sources; use conditions only to decide whether a complete block (like the
  featured row above) is inserted.
- **Declare conditional sources in the `RecommenderSource` anyway.** Recommender ordering is
  computed by walking the template against an empty `SourceComponentMap`, so a section gated on
  component data is never seen there. Its recommenders still run because they are declared on the
  source; they are appended after the ones the walk found.
- **The template controls which recommenders run.** `produced { }` short-circuits a producer
  recommender whose source the current template does not reference at all.

## Per-component styling

Style components in the recommender's `convert()` by passing builder parameters. Override
`componentStyleAdjustments` on the compiler only for a rule applied across many components (e.g.
alternating backgrounds or section-edge padding), never to restyle a single component.

It receives each section's component list and returns a map from the component's index **within
that section** to a replacement `Component.ComponentStyle`. Build the replacement from
`Component.toComponentStyle()` and `.copy(...)` it. Grep for
`override val componentStyleAdjustments` to find current examples.

## Choosing a template by setting or experiment

Branch inside `getPageTemplate` when the difference is small:

```kotlin
override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
    val retailer = RetailerSessionData.fromSessionData(context.sessionData)
    val useCompactGrid = retailer != null && settings.get(retailer, EXAMPLE_PAGE_COMPACT_GRID_XP_261101)
    return pageTemplate(ExamplePageRecommenderSource) { recs, _ ->
        flowSection(isRequiredForInteractivity = true) {
            columnSpacing = ResponsiveValue.uniform(if (useCompactGrid) Spacing.XXS else Spacing.R)
            // …
        }
    }
}
```

For completely different experiences, return a separate template or a parameterized
`RecommenderSource` per variant. Either way, bind the union of all variants' sources and add all
their producer recommenders to the producer graph (see "Template-level experiments" in SKILL.md).

## Testing template logic

When the template has real logic (conditional groups, variant selection), unit-test it against a
`SourceComponentMap`; see `PageTemplatesTest`.
The page's integration test must still select each template variant that uses materially
different wiring.
