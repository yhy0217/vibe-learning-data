---
name: product-tile-rendering
description: >-
  Behavior guide for product tile rendering in the layout service: the producer graph that takes
  each container's ProductTilePolicy and the page's enriched tiles, and builds the
  RenderableProductTile that container shows. Use when changing RenderableProductTileGraph, a
  RenderableProductTile producer under layout_compiler/rendering, or a producer under
  layout_compiler/product_tiles/rendering or layout_compiler/product_tiles/producers.
metadata:
  product_area: PRODUCT_TILE
  spec_kind: feature-guide
  id: 8b017ac2-025f-4469-bea5-987085636ee1
  version: 2
paths:
  - "layout/src/main/kotlin/com/faire/layout_compiler/rendering/RenderableProductTile*"
  - "layout/src/main/kotlin/com/faire/layout_compiler/product_tiles/rendering/**"
  - "layout/src/main/kotlin/com/faire/layout_compiler/product_tiles/producers/**"
  - "layout/src/test/kotlin/com/faire/layout_compiler/product_tiles/rendering/**"
  - "layout/src/test/kotlin/com/faire/layout_compiler/product_tiles/producers/**"
---

# Product tile rendering

## Feature summary

Rendering is the layer that decides how a tile presents. Enrichment gives it the facts about each
product, and a container's `ProductTilePolicy` says what that container wants. Rendering builds
each container's `RenderableProductTile`s from the two, one section at a time. It is where a
policy takes effect, and where display text, formatting and the choice among options are made.

## Terminology

Rendering here is backend building the tile that goes on the wire. A client drawing that tile on
screen is a different thing, and is not covered here.

## Scope and boundaries

This guide owns the `RenderableProductTile` producers in `com.faire.layout_compiler.rendering`,
and `com.faire.layout_compiler.product_tiles.rendering` and
`com.faire.layout_compiler.product_tiles.producers`.

- **Enrichment**, which runs before this and produces the facts about each product, is
  `product-tile-enrichment`.
- **The policy** is `product-tile-policy`, in core-layout.
- **The section mappers** in core-layout, which a section's producer here can call, are covered
  by the section guides beside `renderable-product-tile-adaptor`. The adaptor is the older route
  to the same mappers, starting from legacy tile data.
- **How this layer changes** is `product-tile-rendering-evolution`.

## Where to work

- `RenderableProductTileGraph` declares the graph. It takes each container's
  `ProductTileContainerData` and returns that container's tiles.
- Each section has a `RenderableProductTile…Producer` that builds the section for every
  container. `RenderableProductTilesProducer` puts the sections together into tiles.
- `RenderableProductTileCandidatesProducer` picks the tiles each container renders: those with a
  product token, cut to `maxTilesToShow`. Steps that work per tile take this list as
  `@TruncatedProductTiles`, not the container's full `tiles`.
- `product_tiles/rendering` holds rendering steps that feed a section's producer.
  Title suggestions and info line texts use the truncated tiles, so tiles excluded by
  `maxTilesToShow` do not produce applied-suggestion records.
- `product_tiles/producers` builds what the graphs take in. `ProductTileEnrichmentInputProducer`
  reads each container's policy from its recommender. `ProductTileContainerDataProducer` pairs
  each container's configuration with its enriched tiles.

## Requirements

Stated only in `references/product-requirements.ears`, in EARS, with IDs `TILERENDER-n`.

## In a layer walk

`product-tile-help`, in the shared-eng plugin, walks the tile's layers to answer a question. For
the rendering step, answer from here and from the section's guide:

- Which producer or mapper builds the section, and whether it is reached through the rendering
  graph or through the adaptor.
- Whether the request needs a fact that rendering is not given. If so, the change starts in
  enrichment: see `product-tile-enrichment-evolution`.

## How to test

```bash
bazel test //layout/src/test/kotlin/com/faire/layout_compiler/product_tiles/rendering/...
bazel test //layout/src/test/kotlin/com/faire/layout_compiler/product_tiles/producers/...
```
