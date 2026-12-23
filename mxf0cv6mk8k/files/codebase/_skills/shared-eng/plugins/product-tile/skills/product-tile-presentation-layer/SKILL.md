---
name: product-tile-presentation-layer
description: >
  Spec for the product tile's presentation layer: the RenderableProductTile wire contract
  (faire/tiles/presentation) that backend populates and iOS, Android and web render. Read before
  changing a tile proto, the code that populates it or a tile renderer, and when reviewing such a
  change. Reference only: each repo's tile spec cites its requirements by ID.
user-invocable: false
metadata:
  product_area: PRODUCT_TILE
  id: a8616443-99fa-423a-8bdb-c6ba8a27365e
  version: 1
---

# Product tile presentation layer

The presentation layer is the wire contract for a product tile: the `RenderableProductTile`
message and its sections, defined in `backend` under
`protos/src/main/proto/faire/tiles/presentation/`. Backend populates it. iOS, Android and web
render it.

This spec holds what is true of the contract on every platform. How backend populates it is
specified in `backend`. How each client renders it is specified in that client's repo.

## Requirements

Stated only in [references/product-requirements.ears](references/product-requirements.ears), in
EARS, with IDs `TILE-n`. Nothing here repeats them.

- Cite a requirement by ID from a spec, a PR or a code comment. Never restate it.
- A test that proves a requirement cites its ID.
- IDs are permanent. Never renumber or reuse one.
