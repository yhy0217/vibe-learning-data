# Lazy-loaded (filterable paginated) sections

A page can return its structure before all of its content. A filterable paginated section (FPS)
is a placeholder in the initial `ViewLayout` that the client fills by calling a separate batch
endpoint.

## Request flow

1. **Page layout.** The page endpoint calls `getSDUIPage(...)`. The `ViewLayout` holds the page
   structure, immediately rendered components, and the FPS placeholder.
2. **Batches.** When the client needs the placeholder's content, it calls a filtered-components
   endpoint, which delegates to `LayoutCompiler.getSDUIFilteredComponents(...)` for each batch.

So a lazy-loaded section has three parts: the page compiler's template declares the placeholder,
a batch compiler renders each batch, and a batch fetcher (called from the batch endpoint's action)
calls that compiler. To find current examples, grep for `filterablePaginatedSection(` in compilers
and `.getSDUIFilteredComponents(` in fetchers.

## 1. Declare the placeholder in the page template

```kotlin
filterablePaginatedSection(
    isRequiredForInteractivity = true,
    style = SectionStyle(),
    filterBarConfiguration = FilterablePaginatedSection.FilterBarConfiguration(),
)
```

The placeholder only reserves space and configures the filter bar, inter-page spacing
(`interPageSpacing`), `pageFetchMode`, and `numRowsRequiredForInteractivityByViewport`. It does not
fetch or render tiles, and the template walk does not run any recommender for it. Pass
`filterBarConfiguration = null` for a feed with no filter bar.

The `getSDUIFilteredComponents` and `getSDUINavigationTreeRequest` parameters on
`filterablePaginatedSection` are deprecated; only use them for clients that still read the
request off the placeholder instead of calling the batch endpoint themselves.

## 2. Serve batches through a compiler

The batch content still goes through the normal compiler pipeline: recommenders produce the
batch's data, and a template (usually a `flowSection` for a grid) renders it. This is usually a
**dedicated compiler** for the lazy-loaded part, with its own `RecommenderSource`, producer graph,
and Guice wiring, set up the same way as the page's (see "The pieces of a page" in SKILL.md).

```kotlin
fun getFeedComponents(retailerToken: Token<RETAILER>, pageNumber: Int): GetSDUIFilteredComponentsResponse =
    feedCompiler.getSDUIFilteredComponents(
        identifier = retailerToken.id,
        request = ExampleFeedLayoutRequest(),
        pageNumber = pageNumber,
        pageSize = pageSize,
        totalResults = totalResults,
        requestId = sharedRequestId,
    )
```

`getSDUIFilteredComponents` sets `pageNumber` and `pageSize` on the context, runs the normal
compile, and converts the `ViewLayout` into a `GetSDUIFilteredComponentsResponse`. Recommenders
read the page from `context.pageNumber` / `context.pageSize`.

## Rules

- **Share one `requestId` across every batch of a feed session.** Impressions recorded with
  `ImpressionPagination` use absolute positions; a shared request id keeps them one 1..N sequence
  instead of restarting per batch. A null `requestId` mints a new one (first-batch behavior), so
  mint it on the first batch and reuse it for later batches of the same session, for example from
  a session-scoped cache.
- **Keep pagination off the request proto.** Pass page number and size as
  `getSDUIFilteredComponents` arguments only. The request is serialized onto the impression
  request, so a page number there is double-counted when the warehouse derives absolute position.
- **Validate client pagination input** in the action (see `endpoint-input-validation`); derive
  the effective page size server-side when the product defines it (e.g. from a setting).
- **Override `getImpressionBasePath()`** on the batch compiler if the feed's impressions need a
  distinct path prefix.

## Tests

One integration test for the batch endpoint that asserts the rendered components and pagination
fields. `LayoutCompilerFilteredComponentsTest` shows how the framework's batch path is exercised.
