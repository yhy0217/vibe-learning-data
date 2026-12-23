---
name: product-tile-framework-principles
description: >
  What the Modular Product Tile framework is: its five foundations, and where each layer of the
  tile is specified across backend, iOS, Android and web. Read before proposing a change to the
  shape of the tile framework. Reference only. The wire contract is specified in
  product-tile-presentation-layer, and the enrichment layer in product-tile-enrichment-layer.
user-invocable: false
metadata:
  product_area: PRODUCT_TILE
  id: d9aa70c9-c5e7-40e2-94fc-7967ddca7d04
  version: 1
---

# Product tile framework principles

What the Modular Product Tile framework is, on every platform. A change that contradicts a
foundation is a new framework, not a tile change.

## Foundations

Stated only in [references/product-requirements.ears](references/product-requirements.ears), in
EARS, with IDs `TILEFW-n`. Nothing here repeats them.

- Cite a foundation by ID from a spec, a PR or a code comment. Never restate it.
- IDs are permanent. Never renumber or reuse one.

## Where each layer is specified

| Layer                                              | Its spec lives in                                             |
| -------------------------------------------------- | ------------------------------------------------------------- |
| Enrichment: loading the data a tile is built from  | `product-tile-enrichment-layer`, in this plugin (placeholder) |
| How backend implements enrichment                  | `backend`                                                     |
| Presentation: the wire contract every client reads | `product-tile-presentation-layer`, in this plugin             |
| How backend populates the presentation layer       | `backend`                                                     |
| Client rendering                                   | Each client repo, nested in its ProductTile module            |

Each statement has one home. Cite an ID from elsewhere. Never restate it.

## Requirements and preferences

In every tile `.ears` file, in this plugin and in each repo, the keyword says how strong an
entry is:

- `SHALL` and `SHALL NOT` state a requirement. It holds without exception.
- `SHOULD` and `SHOULD NOT` state a preference. Follow it unless there is a reason not to, and
  say the reason where you depart from it.

## Vocabulary

- **Section**: one named region of the tile, and one field on the root message
  `RenderableProductTile`. The nine are Layout, Media, Badges, ProductInfo, BrandInfo, Tags,
  AdDisclaimer, Actions and Metadata.
