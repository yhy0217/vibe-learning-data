---
name: product-tile-rendering-evolution
description: >-
  How the rendering layer of the product tile changes on backend: where a new rule for what a tile
  shows goes, where display text and formatting are built, where an experiment is read, and which
  other layers move with the change. Use before adding or changing a RenderableProductTile
  producer, a rule that reads the ProductTilePolicy, a tile experiment, or a section mapper.
metadata:
  product_area: PRODUCT_TILE
  spec_kind: feature-guide
  id: 8df2122b-7c23-4795-926f-9bedb82dc30f
  version: 1
paths:
  - "layout/src/main/kotlin/com/faire/layout_compiler/rendering/RenderableProductTile*"
  - "layout/src/main/kotlin/com/faire/layout_compiler/product_tiles/rendering/**"
  - "layout/src/main/kotlin/com/faire/layout_compiler/product_tiles/producers/**"
  - "core/core-layout/src/main/kotlin/com/faire/layout/product_tiles/presentation/**"
---

# Product tile rendering evolution

## Feature summary

Rendering decides how a tile presents, from the facts enrichment produced and a container's
policy. This guide says where a change to that goes.

## Scope and boundaries

- **How rendering works** is `product-tile-rendering`. The section mappers are in the section
  guides beside `renderable-product-tile-adaptor`, in core-layout.
- **What belongs in enrichment and what belongs here** is stated once, as `TILEENRICHEVOLVE-n`
  in `product-tile-enrichment-evolution`.
- **How the policy changes** is `product-tile-config-evolution`, and **how the wire changes** is
  `product-tile-contract-evolution`, both in the shared-eng `product-tile` plugin.

## Where a change goes

| The change                                              | Where it goes                                         |
| ------------------------------------------------------- | ----------------------------------------------------- |
| A new rule for what a tile shows                        | The section's producer or mapper                      |
| Display text, a formatted value, a choice among options | The section's producer or mapper                      |
| A difference between containers                         | The policy first. See `product-tile-config-evolution` |
| A fact rendering is not given                           | Enrichment. See `product-tile-enrichment-evolution`   |
| A field the wire does not have                          | The wire first. See `product-tile-contract-evolution` |

## Conventions and constraints

- **The adaptor does not fetch.** It reads the `ProductTileData` it is given, its context,
  formatters and `Settings`. A fact it lacks is added in enrichment, not loaded in a mapper.

## Settings, flags, and overrides

- The logged-in adaptor reads tile-wide presentation experiments from `Settings` and applies them
  before the section mappers run.
- The setting's name goes in the tile's `settingsToAssignOnView` only when the tile shows what
  the experiment can change. Clients record exposure from that list.

## Requirements

Stated only in `references/product-requirements.ears`, in EARS, with IDs `TILERENDEREVOLVE-n`.
