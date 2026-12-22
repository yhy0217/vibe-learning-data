---
name: product-tile-enrichment-evolution
description: >-
  How the enrichment layer of the product tile changes on backend: where a new fact about a
  product is produced, and what does not belong in enrichment. Use before adding data to a product
  tile or adding or changing a producer in the product tile enrichment graph.
metadata:
  product_area: PRODUCT_TILE
  spec_kind: feature-guide
  id: c9f7596d-ece1-4a48-b7e9-6fb265579a9e
  version: 1
paths:
  - "layout/src/main/kotlin/com/faire/layout_compiler/product_tiles/enrichment/**"
---

# Product tile enrichment evolution

## Feature summary

Enrichment produces the facts about each product on a page, once, the same for every container.
This guide says what a change may add to it and what belongs in rendering.

## Scope and boundaries

- **How enrichment works** is `product-tile-enrichment`.
- **How rendering changes**, which covers anything about how a tile presents, is
  `product-tile-rendering-evolution`.
- **How the policy changes** is `product-tile-config-evolution`, and **how the wire changes** is
  `product-tile-contract-evolution`, both in the shared-eng `product-tile` plugin.

## Where a change goes

| The change                                    | Where it goes                                                                 |
| --------------------------------------------- | ----------------------------------------------------------------------------- |
| A new fact about a product                    | A producer in the enrichment graph. It reaches rendering on `ProductTileData` |
| Display text or a formatted value from a fact | Not here. Produce the fact here and build the text in rendering               |
| Anything that differs between containers      | Not here. Rendering, reading the policy                                       |

For example, to show a label about shipping, enrichment produces the shipping fact and rendering
builds the label's text.

## Requirements

Stated only in `references/product-requirements.ears`, in EARS, with IDs `TILEENRICHEVOLVE-n`.
