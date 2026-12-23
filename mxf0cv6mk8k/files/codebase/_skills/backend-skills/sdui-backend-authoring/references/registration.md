# Proto registration

Apply after the user accepts the draft in Step 2. Copy a nearby target rather
than inventing BUILD shapes.

## File placement

Root: `protos/src/main/proto/indigofair/sdui/components/`

| Kind                            | Directory                                                                             | Typical `productAreaName` on `Component.componentType`   |
| ------------------------------- | ------------------------------------------------------------------------------------- | -------------------------------------------------------- |
| Core (all surfaces, SDUI-owned) | `core/` — **new file**, not an append to `server_driven_layout_core_components.proto` | `"SDUI"`                                                 |
| Community / Slate library       | `community/` or `slate/`                                                              | `"COMMUNITY_LIBRARY_COMPONENTS"` or `"SLATE_COMPONENTS"` |
| Home feed                       | `home/`                                                                               | `"HOME_FEED"`                                            |
| Search                          | `search/`                                                                             | `"SEARCH_SUGGESTIONS"` (or the owning area)              |
| Digest                          | `digest/`                                                                             | `"DIGEST_PAGE"`                                          |
| Conductor                       | `conductor/`                                                                          | `"CONDUCTOR"`                                            |
| Orders                          | `orders/`                                                                             | `"RETAILER_ORDER_MANAGEMENT"`                            |

`BrandHighlightTile` shipped under `community/` and was moved to `home/` in
review. File the type where it is owned, not where it is convenient.

One message (plus its nested types) per new file. `package indigofair.data;`
and `option java_package = "com.faire.proto.data";` match every existing SDUI
proto.

## Message boilerplate

```protobuf
syntax = "proto2";

package indigofair.data;

import "faire/proto-extensions/protobuf.proto";
import "indigofair/sdui/core/server_driven_layout_core_elements.proto";

option java_generic_services = true;
option java_package = "com.faire.proto.data";

message YourComponent {
  option (faire.protobuf.requireFactory) = "SDUIYourComponentFactory";

  optional SDUIText title = 1;
}
```

Rules from `styleguide/kotlin/protos.md`:

- `proto2`, `optional` / `repeated` only — never `required`
- Field names are **camelCase** (`brandToken`, not `brand_token`)
- Sequential tags starting at 1 for a brand-new message. No `reserved` / no
  `[deprecated = true]` until the message has shipped to `main`
- After it is on `main`, never reuse a tag; update the last-tag comment when
  adding fields:

```protobuf
/**
 * The tags are out of order. All tag numbers must be unique. When adding fields,
 * also update the field below and the tag number.
 * The last tag added was `yourNewField`. The next tag number is N.
 */
```

`requireFactory` is the conventional Kotlin factory name derived from the
message — `SDUIYourComponentFactory` or `SDUIYourTileFactory` — not a name
from a later factory step. Detekt then blocks `YourComponent(...)` / `.copy()`
outside that class. Set it on the top-level message even in a proto-only PR so
the follow-up factory is enforceable. Nested payloads do not need it unless
they have their own factory (`SplitImageBannerCta` does).

## Oneof registration

**Component** — `protos/src/main/proto/indigofair/sdui/core/server_driven_layout_data.proto`

1. `import` the new file.
2. Add `YourComponent yourComponent = NEXT;` inside `oneof componentType` with
   `[(productAreaName) = "..."]`.
3. Advance the last-tag comment (`The last tag added was … The next tag number is …`).

**Tile** — `.../sdui/core/server_driven_layout_tiles.proto`

1. `import` the new file.
2. Add `YourTile yourTile = NEXT;` inside `oneof tileType`.
3. Advance the last-tag comment there too.

A type is one or the other. Tiles used inside carousels/grids go on `Tile`.
Putting a tile-only message on `Component.componentType` forces every caller
to invent a one-off wrapper.

**Conductor campaign types** also need `ConductorComponentType` and
`SerializableConductorComponent.component` in
`sdui/conductor/conductor.proto`. See `references/conductor.md`. Do not skip
those because the SDUI `Component` oneof already has an entry.

Read the current next-tag from the comment in the file — do not guess from
memory. `reserved` numbers on `Component` / `Tile` must not be reused.

## Bazel

In `protos/src/main/proto/indigofair/BUILD.bazel`, copy a nearby
pair (e.g. `indigofair_sdui_components_home_brand_highlight_tile`):

1. `wire_kotlin_compile` named from the file path with `/` → `_`
   (`indigofair/sdui/components/home/foo.proto` →
   `indigofair_sdui_components_home_foo`).
2. Matching `kt_jvm_library` (`…_foo_jar`) whose `srcs` is the compile target.
3. Add both to the parent oneof proto's `deps` / `_jar` `deps`
   (`indigofair_sdui_core_server_driven_layout_data` for Components,
   `indigofair_sdui_core_server_driven_layout_tiles` for Tiles).

`deps` on the compile target are the proto files this file imports, using the
same labels as a sibling that imports them. Public visibility.

When the factory lands, its Kotlin target needs a **direct** dep on
`//protos/src/main/proto/indigofair:<name>_jar`. Transitive deps
through `server_driven_layout_data_jar` fail strict-deps. The factory skill
should add that dep; if you create the factory in the same PR, add it here.

## Checks before handing off

- [ ] Message lives in the owning folder, own file
- [ ] Registered on exactly one of `Component.componentType` / `Tile.tileType`
- [ ] Last-tag comment updated
- [ ] `requireFactory` set
- [ ] No deprecated element types
- [ ] No wrapper fields (`onClick` / `loggingData` / `style`) duplicated on the inner message
- [ ] BUILD compile + jar + parent deps
