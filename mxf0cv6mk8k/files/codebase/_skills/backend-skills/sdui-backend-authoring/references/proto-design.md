# Proto field design

The proto is a view-model contract. Clients decide _how_ to render; backend
decides _what_ is configurable. Read this before drafting fields.

## What belongs on the wire

| Include                                                           | Leave off the proto                                                         |
| ----------------------------------------------------------------- | --------------------------------------------------------------------------- |
| Copy, images, tokens, counts that change per instance or retailer | Spacing, padding, alignment, absolute position                              |
| Actions the backend must choose (navigate URL, open modal)        | Default tap chrome that always does the same thing on every instance        |
| Settings-driven flags/enums the backend owns                      | Design-system typography, radius, and color that never vary                 |
| Impression / request IDs clients cannot invent safely             | Business objects the client would have to remap (`LeanProduct`, cart state) |

`BrandHighlightTile.CompleteYourCart` is empty because the progress tracker is
derived from live cart state plus `brandInfo.minimumOrderAmount`. Do not send
data the client already has.

## Elements vs simplified fields

Prefer live element types from
`protos/src/main/proto/indigofair/sdui/core/server_driven_layout_core_elements.proto`:

- `SDUIText`, `SDUIIcon`, `SDUIButton`, `SDUIIconButton`, `SDUIAvatar`, `SDUIImage`

Never introduce `TextElement`, `ButtonElement`, `ResponsiveTextElement`, or
anything from `server_driven_layout_core_elements_deprecated.proto`.
`CarouselComponent` still carries those as `[deprecated = true]` for old
clients; new messages must not.

When full element configurability is unused, a primitive is better:

- CTA label only, style/action hardcoded → `string`
- Image URL only, no alt/srcset/overlay → `string` (see `VisualNavTile`)
- Shape choice owned by Slate → enum (`SquareImageTile.AspectRatio`), not
  width/height

Community/Slate **wrappers** are stricter: proto fields may not exceed the
library contract even if SDUI elements exist. Load
`references/community-wrappers.md`. Conductor campaign types use
`ConductorTextElement` instead of `SDUIText` — load `references/conductor.md`.

## Variants

Two mechanisms, pick one:

- **`enum Variant`** — same fields, different client layout. Every field must
  remain meaningful for every variant. Do not add fields that only one variant
  renders.
- **`oneof` payloads** — variants need different data. For example,
  `StoresLikeYoursBannerComponent.variant` separates `signalChips` from `matchedCopy`.

`CarouselComponent.variant` / `GridComponent` show the cost of mixing layout
into the proto: later fields (`header`, `itemsPerView`, `gridTitle`) had to
replace earlier ones. Prefer a smaller, purpose-built contract over cloning
`GridComponent`.

## Do not duplicate wrapper fields

`Component` and `Tile` already have `onClick`, `onView`, `loggingData`, and
`style`. Put those on the wrapper, not the inner message.

Exceptions are **child-level** actions the wrapper cannot express: each
`BrandHighlightTile.ProductTileImage.onClick` is PDP navigation for that
image; brand chrome stays on `Tile.onClick`. Reviewers rejected a tile-level
`onClick` on the inner `BrandHighlightTile` proto for this reason.

## Logging and attribution

New product/brand surfaces almost always need impression IDs generated at
build time and echoed on navigate URLs. Put them on the proto (`diffIgnore =
ALWAYS`) rather than making clients recompute. Follow-up PRs on
`BrandHighlightTile` existed only to add `brandInfo.impressionId` and
per-image `impressionId` after the first contract shipped without them.

## Naming

Name the type after what it _is_ (`SquareImageTile`, `BrandHighlightTile`),
not the first surface that wants it. Keep the name no broader than what the
type accepts: a generic-sounding grid that only takes one kind of tile gets
sent back for a rename.

## Shape to copy

Read these when drafting — they encode the conventions above:

| Example                                                                                             | Why                                                                                         |
| --------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------- |
| `components/home/brand_highlight_tile.proto`                                                        | Tile with child and wrapper actions                                                         |
| `components/home/stores_like_yours_banner_component.proto`                                          | `oneof` variants with distinct payloads                                                     |
| `components/community/square_image_tile.proto`                                                      | Content-only tile; styling owned by Slate                                                   |
| `components/community/split_image_banner_component.proto`                                           | Community component + `requireFactory` + simplified CTA                                     |
| `components/core/server_driven_layout_core_components.proto` (`CarouselComponent`, `GridComponent`) | Legacy: deprecated elements, reserved tags, last-tag comments — do not clone the old fields |
