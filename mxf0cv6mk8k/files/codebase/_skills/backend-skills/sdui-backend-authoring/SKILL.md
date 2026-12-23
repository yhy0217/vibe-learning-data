---
name: sdui-backend-authoring
description: >
  Author backend SDUI components, tiles, and layout pages in Faire/backend. Use to find or
  reuse a component, define or extend a component/tile/oneof, Community/Slate wrapper, or
  Conductor campaign type proto, implement Figma as a Kotlin factory, preview ViewLayout
  JSON, derive production-shaped test payloads, wire a recommender, migrate a legacy
  LayoutElementRecommender, or compose a LayoutCompiler page. Not for client implementation,
  generic Kotlin/proto work, or the labeled backend PR preview job.
metadata:
  product_area: SDUI
  id: 8f4c824c-2536-4d54-ad69-518029497230
  version: 1
---

# Backend SDUI authoring

Choose the workflow that matches the requested deliverable. Read that document from the
backend checkout before acting. Read a second workflow only when the first one calls for
it or the user requests both.

| Start here when the task is…                                                                                                | Read                                                              |
| --------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------- |
| Identify which component or tile matches a design or decide reuse vs. extend vs. new                                        | [Identify a component](references/identify-component.md)          |
| Add or extend a Component/Tile proto, register a oneof arm, or define a Community wrapper or Conductor type                 | [Define the proto contract](references/define-component.md)       |
| Implement a design as a production Kotlin factory, with tests                                                               | [Build a component factory](references/build-factory.md)          |
| Preview an existing component, Kotlin factory/producer/recommender or Figma mockup as ViewLayout JSON and links             | [Visualize a component](references/visualize-component.md)        |
| Derive client test fixtures from actual Kotlin usages of a shipped SDUI type                                                | [Extract existing-use payloads](references/extract-payloads.md)   |
| Add a new ComponentRecommender or wire a new slot on a recommender-backed page with no legacy owner                         | [Create a recommender](references/create-recommender.md)          |
| Port an existing LayoutElementRecommender, keeping gated legacy/modern parity                                               | [Migrate a legacy recommender](references/migrate-recommender.md) |
| Create, change, or review page composition: compiler, endpoint, templates, sections, lazy loading, or producer graph wiring | [Compose a layout page](references/layout-pages.md)               |

Use the requested output to distinguish a Figma preview from Kotlin implementation.
For interactive preview of a new oneof arm with no shipped client renderer, stop and
explain that preview is unavailable until a renderer ships. The separate PR job uses
JSON only, without preview links, for that case.
For a fixture request, start with real usages; synthetic preview JSON is the fallback
when no usage exists, not a production fixture. If one slot already has a legacy
recommender, start with migration even if the task says “add a new recommender.”
For a new slot on a `LayoutCompiler`-compiled page (whose producer graph hosts
`ComponentProducerRecommender`s), start with [Create a recommender](references/create-recommender.md)
— a producer recommender is a `ComponentRecommender`. Only on a surface outside
`LayoutCompiler` that composes plain `Producer` nodes directly, follow that surface's
existing producer pattern and [the producers skill](../producers/SKILL.md) instead of
introducing a `ComponentRecommender`. For a page-wide change, start with page composition.

Do not use this skill for a client renderer change on Android, iOS, or web, for
unrelated protobuf work, or for general code review. A request to preview the
diff of a backend PR is handled by [SDUI PR visualization](../sdui-pr-visualization/SKILL.md);
the PR job owns labeled PR checkout, visual-change gating, and the Samurai answer file.
