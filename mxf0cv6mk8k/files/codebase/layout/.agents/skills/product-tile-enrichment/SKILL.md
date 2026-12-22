---
name: product-tile-enrichment
description: >-
  Behavior guide for product tile enrichment in the layout service: the page-wide producer graph
  that builds one ProductTileData per product token. Use when changing
  ProductTileEnrichmentProducerGraph, a producer under layout_compiler/product_tiles/enrichment,
  ProductTileDataAssembler, or EnrichedProductTiles.
metadata:
  product_area: PRODUCT_TILE
  spec_kind: feature-guide
  id: b7f85cf0-1726-452d-92a4-bc891034fc74
  version: 2
paths:
  - "layout/src/main/kotlin/com/faire/layout_compiler/product_tiles/enrichment/**"
  - "layout/src/test/kotlin/com/faire/layout_compiler/product_tiles/enrichment/**"
  - "layout/src/integrationTest/kotlin/com/faire/layout_compiler/product_tiles/enrichment/**"
---

# Product tile enrichment

## Feature summary

Product tile enrichment loads the facts about every product on a page, once for the whole page.
It produces `EnrichedProductTiles`: one `ProductTileData` per product token, plus the brands those
tiles refer to. Rendering consumes that output.

## Scope and boundaries

This guide owns `com.faire.layout_compiler.product_tiles.enrichment` in the layout service.

- **Rendering**, the layer that turns enrichment output and a container's policy into the tiles
  that container shows, is `product-tile-rendering`.
- **Where a change to enrichment goes** is `product-tile-enrichment-evolution`.
- **The enrichment layer spec**, meaning what holds for enrichment as a layer of the tile
  framework, is the `product-tile-enrichment-layer` skill in the shared-eng `product-tile`
  plugin. It is a placeholder with no requirements yet.
- **The presentation layer**, meaning the `RenderableProductTile` wire contract (`TILE-n`) and
  framework principles (`TILEFW-n`), is in the shared-eng `product-tile` plugin.
- **The presentation adaptor** in core-layout is `core/core-layout/.agents/skills/renderable-product-tile-adaptor/`.

## Data sources

Tile data comes from the enrichment graph and, for surfaces not yet moved, from the legacy product
tile. Rendering then adds what depends on the container:

- **The enrichment graph** produces facts about each product and each brand, once per page. Each
  producer in the graph owns one group of facts: catalog data, prices, images, media overrides,
  viewer state and brand data. `ProductTileData` and `ProductTileBrandData` declare the fields.
- **Rendering**, per container, adds what depends on the container: cropped images, badges, the
  text of info lines, settings to assign and the impression id. It is outside this guide.
- **The legacy product tile** still feeds the surfaces that are not on the enrichment graph, and
  some fields that the graph does not produce yet. Which fields those are changes with each
  surface that moves; read the code for the current set.

## Where to work

- `ProductTileEnrichmentProducerGraph` declares the graph and every producer it depends on.
- `UniqueProductTokensProducer` gives the set of product tokens on the page.
- `ProductCatalogDataProducer`, `ProductTileBrandDataProducer`, `ProductTileBrandReviewDataProducer`,
  `ProductTileImagesProducer`, `ProductTileMediaOverridesProducer`, and
  `PromotionalEventHighlightedProductsProducer` build the per-product and per-brand inputs.
- `ProductTileDataProducer` and `ProductTileDataAssembler` build one `ProductTileData` per token.
- `EnrichedProductTilesProducer` returns the output, `EnrichedProductTiles`.

## Requirements

Stated only in `references/product-requirements.ears`, in EARS, with IDs `TILEENRICH-n`.

## How to test

```bash
bazel test //layout/src/test/kotlin/com/faire/layout_compiler/product_tiles/enrichment/...
```

Integration tests, including the parity tests against the current path, are under
`layout/src/integrationTest/kotlin/com/faire/layout_compiler/product_tiles/enrichment/`.
