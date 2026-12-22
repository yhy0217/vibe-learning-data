# Agent guidance for the layout service

## Pages and SDUI endpoints

Every layout endpoint that returns SDUI components, UI elements, tiles, or a `ViewLayout` is built with a
`LayoutCompiler`: a `RecommenderSource`, a page template, a per-compiler `ViewLayoutProducerGraph`, and recommenders.
Do not assemble components, tiles, or a `ViewLayout` by hand in an action, fetcher, or composer, and do not mint
impression ids or call impression recorders yourself; the compiler does both.

Use [Backend SDUI authoring](../.agents/skills/sdui-backend-authoring/SKILL.md) to choose the workflow:

- For layout endpoints, sections, lazy-loaded feeds, templates, wiring, or moving an endpoint onto a compiler,
  read [page composition](../.agents/skills/sdui-backend-authoring/references/layout-pages.md).
- For a new slot with no legacy owner on a recommender-backed page, read
  [new recommender](../.agents/skills/sdui-backend-authoring/references/create-recommender.md).
- To port a legacy `LayoutElementRecommender`, read
  [recommender migration](../.agents/skills/sdui-backend-authoring/references/migrate-recommender.md).

Some existing endpoints still compose SDUI without a compiler; do not use them as references. The page composition guide
lists the pages to copy instead.

## Where code goes

New Layout-owned code goes in `layout/src`. Add to `layout/layout-migrating` only when the monolith must compile it
too; see the `layout-migrating-review` skill, `SERVICE_BOUNDARY.md`, and `SERVICE_EXTRACTION.md`.
