# SDUI Visualizer JSON Reference

Use this file for **ViewLayout JSON rules**, required fields, and structural templates.

> **Field name authority**: Factory classes — not this doc, not proto files — are the source of
> truth for which fields to populate on any given message. Always look up the relevant factory
> before writing JSON for a message type. See `references/proto-locations.md` for where to find
> factory classes. This doc only encodes the stable outer structural skeleton.

---

## Output shape rule

The output must represent a `ViewLayout` object itself.

- ✅ `{ "id": "...", "content": [...], "logging_data": {...} }`
- ❌ `{ "viewlayout": { ... } }`
- ❌ bare component or component-array JSON

---

## Required ViewLayout fields

At minimum, always set:

- `id`
- `content` (at least one section)
- `logging_data`
  - `view_display_page`
  - `view_instance_identifier`
  - `request_id`

Set `container_identifier` when surface/container conventions require it.

---

## Required Section fields

For each section in `content`, always set:

- `id`
- `logging_data`
  - `section_type`
  - `section_position`
- Exactly one section type payload (`layout_section`, `filterable_paginated_section`, `rotating_section`, etc.)

For default/simple output, use `layout_section`.

---

## Layout type selection

Choose the layout type based on the visual structure of the design. **Read this before writing any `layout` block.**

```text
Are all components full-width and stacked vertically?
├── YES → stack_layout
│       Fields: row_spacing only. No component_widths, no configs list.
└── NO (multi-column, side-by-side, or responsive width variation)
    └── flow_layout
            Use responsive_component_layout_configs (preferred; do not use
            deprecated component_widths):
              {
                "mobile_and_above": [
                  { "component_index": <0-based>, "component_width": <0-100> },
                  ...
                ],
                "tablet_and_above": [ ... ],
                "desktop_and_above": [ ... ],
                "x_large_and_above": [ ... ]
              }
            - one entry per VISIBLE component at that breakpoint
            - component_index always refers to position in the parent components list
            - tile count at each breakpoint should fill complete rows
              (count % (100 / width) == 0)
```

**When to use `stack_layout`** — simple vertical column, all components full-width, no wrapping grid. This covers most single-surface previews of full-width chrome. Fields: `row_spacing` only.

**When to use `flow_layout`** — multi-column, tiling, or components with different widths (including a full-width header above grid tiles in the same section). Fields: `row_spacing`, `column_spacing`, and `responsive_component_layout_configs`.

**Common mistakes:**

- Flat array under `responsive_component_layout_configs` — it must be nested by breakpoint.
- `component_widths: [100]` with two or more components — the client only sees the first component. Prefer `responsive_component_layout_configs` with one entry per component.
- Partial last rows of sample tiles (e.g. three tiles at 50% width). Always fill complete rows.

### Adjacent-recommender / grid preview template

When Sibling context includes a header + product grid (or similar), prefer one
`flow_layout` section.

**Surface config is the source of truth.** Before inventing widths, read the
page template / `FlowSection` / `ResponsiveComponentLayoutConfigs` /
`SDUISectionFactory.createFlowLayout` call for the surface that hosts these
recommenders and **copy those breakpoint widths and spacing**. Do not guess a
uniform density across breakpoints — production grids almost always get denser
on larger viewports (e.g. 2-wide on mobile → 4–5 on tablet/desktop → 5–6 on
x-large).

Illustrative shape only (replace widths/counts with the surface’s real config).
Header at 100%; tiles at `50` / `25` / `20` / `~16.6` (2 / 4 / 5 / 6 across) —
a typical search/home density curve, **not** a substitute for the surface:

```json
{
  "layout": {
    "flow_layout": {
      "row_spacing": { "<copy from surface>": "..." },
      "column_spacing": { "<copy from surface>": "..." },
      "responsive_component_layout_configs": {
        "mobile_and_above": [
          { "component_index": 0, "component_width": 100 },
          { "component_index": 1, "component_width": 50 },
          { "component_index": 2, "component_width": 50 }
        ],
        "tablet_and_above": [
          { "component_index": 0, "component_width": 100 },
          { "component_index": 1, "component_width": 25 },
          { "component_index": 2, "component_width": 25 },
          { "component_index": 3, "component_width": 25 },
          { "component_index": 4, "component_width": 25 }
        ],
        "desktop_and_above": [
          { "component_index": 0, "component_width": 100 },
          { "component_index": 1, "component_width": 20 },
          { "component_index": 2, "component_width": 20 },
          { "component_index": 3, "component_width": 20 },
          { "component_index": 4, "component_width": 20 },
          { "component_index": 5, "component_width": 20 }
        ],
        "x_large_and_above": [
          { "component_index": 0, "component_width": 100 },
          { "component_index": 1, "component_width": 16.6 },
          { "component_index": 2, "component_width": 16.6 },
          { "component_index": 3, "component_width": 16.6 },
          { "component_index": 4, "component_width": 16.6 },
          { "component_index": 5, "component_width": 16.6 },
          { "component_index": 6, "component_width": 16.6 }
        ]
      }
    }
  },
  "components": [
    { "id": "header_1", "header_component": { "...": "..." } },
    { "id": "tile_1", "tile_wrapper_component": { "...": "..." } },
    { "id": "tile_N", "tile_wrapper_component": { "...": "..." } }
  ]
}
```

Sample tile count must fill complete rows at **every** breakpoint from the
surface config (LCM of tiles-per-row, or one full densest row when URL length
forces a trim — never a half-filled last row). When the surface config cannot
be found, fall back to the density curve above and record that assumption.

**Header + grid is a platform split.** Write
`sdui-viewlayout-preview-web.json` and `sdui-viewlayout-preview-app.json` (see
"Platform-specific payloads" below). The shared skeleton above is the layout
shape only — tile `container_style` and header inset differ per file.

---

## Platform-specific payloads (web vs app)

Do not encode one ViewLayout for both preview scripts when production JSON
differs by client. Write two files and encode each (`references/preview-links.md`):

- `.scratchpad/sdui-viewlayout-preview-web.json` → `preview-web.sh`
- `.scratchpad/sdui-viewlayout-preview-app.json` → `preview-revyl.sh` (Android and iOS)

**Split when** `convert()` / a factory takes `isMobileApp` / `isApp`; the
preview is a product or brand **grid** (not a carousel, not PDP); or the
source mentions `isGridImmersionEnabled`, `MOBILE_PRODUCT_TILE_GRID_IMMERSION`,
`ProductTileContainerStyleApplier`, `applyForGridSurface`, or
`ContainerStyle.IMMERSIVE`. Otherwise one shared
`sdui-viewlayout-preview.json` is enough.

Also copy every other `isMobileApp` branch into the matching file (MiniShop:
expandable grid on app vs clip-truncated with extra x-large columns on web).

### Product / brand grid immersion

Immersion is applied **before** the tile factory
(`ProductTileContainerStyleApplier.applyForGridSurface`, or `isMobileApp` on
reorder hub). For grid previews, assume the treatment is **on** for app and
**off** for web. Carousels and PDP stay `DEFAULT`.

**App — tiles (legacy `product_tile` / `product_with_brand_info_tile`):**

Legacy `product_tile` is `Tile.SduiProductTile`, a thin wrapper. Its only fields
are `product` (the `LeanProductTile`), `variant`, `brand_info`, and
`responsive_variant`. `container_style`, `best_image`, prices, `badge_list`,
`images`, and `settings_to_assign_on_view` all belong on the **inner**
`LeanProductTile`, and `token` / `name` / `state` / `brand_token` belong one
level further down on `LeanProduct`:

```json
{
  "tile_wrapper_component": {
    "tile": {
      "logging_data": { "instance_identifier": "p_1", "tile_position": 0 },
      "on_view": [],
      "on_click": [
        { "navigate": { "link": "https://www.faire.com/product/p_1" } }],
      "product_tile": {
        "variant": "EVALUATE_TILE",
        "brand_info": { "token": "b_1", "name": "...", "profile_image": { "url": "...", "tags": [] } },
        "product": {
          "product": {
            "token": "p_1",
            "name": "...",
            "brand_token": "b_1",
            "state": "FOR_SALE",
            "board_tokens": [],
            "promoted_by": []
          },
          "best_image": { "url": "...", "tags": [] },
          "min_option_wholesale_price": { "amount_cents": 1800, "currency": "USD" },
          "min_option_retail_price": { "amount_cents": 2999, "currency": "USD" },
          "badge_list": { "badges": [] },
          "images": [],
          "settings_to_assign_on_view": [],
          "container_style": "IMMERSIVE"
        }
      }
    }
  }
}
```

This snippet is the complete minimum for one app tile: every field in "Android
hard requirements" and "Always-emitted defaults" below is present, so it can be
copied as-is and only the values changed. Three nested levels — `product_tile` → `product` (`LeanProductTile`) →
`product` (`LeanProduct`) — and none of them may be flattened. Placing
`best_image` or `container_style` directly on `product_tile` is the most common
way an Android preview ends up with an empty grid: Wire has no such fields on
`SduiProductTile`, the viewer's Gson decoder silently drops them, and the
Android mapper then hits a null `bestImage` and discards the tile. See
"Product tile contract" below for the complete rules.

**App — tiles (`renderable_product_tile`):**

```json
{
  "tile_wrapper_component": {
    "tile": {
      "logging_data": { "instance_identifier": "p_1", "tile_position": 0 },
      "on_view": [],
      "on_click": [],
      "renderable_product_tile": {
        "layout": { "content_layout": "IMMERSIVE_VERTICAL" }
      }
    }
  }
}
```

`logging_data`, `on_view`, and `on_click` live on the `Tile` wrapper
alongside the oneof arm, exactly as in the legacy `product_tile` example
above — `renderable_product_tile` only replaces the oneof payload, it does
not change which wrapper fields are required. See "Wrapper-level repeated
fields" below for why `on_view`/`on_click` must be lists, never `null`.

**Web — same tile slot:** `"container_style": "DEFAULT"` or
`"content_layout": "VERTICAL"`. Brand-grid tiles use `brand_tile.container_style`
the same way.

**App — header above an immersive grid** (sibling `HeaderComponent`, continued
grid title, brand-search header, etc.). Production adds `Spacing.R` because
the grid/section is full-bleed:

```json
{
  "id": "header_1",
  "style": {
    "horizontal_spacing": "R"
  },
  "header_component": {
    "title_element": {
      "slate_text_segments": [
        {
          "content": "...",
          "type": "PAGE_HEADER"
        }
      ]
    },
    "title": { "text": "...", "style": { "type": "PAGE_HEADER" } }
  }
}
```

Responsive form used on some search headers:

```json
"style": {
  "responsive_horizontal_spacing": { "mobile_and_above": "R" }
}
```

If the title lives **inside** `GridComponent`, copy `responsive_header_inset`
from `SDUIGridComponentFactory` instead of padding the sibling header.

**Web — same header:** `"horizontal_spacing": "SPACING_NONE"` (or omit). Do
not copy the app inset onto web.

**App — section / grid container** (search filterable section, home feed):

```json
"style": {
  "responsive_horizontal_padding": { "mobile_and_above": "SPACING_NONE" }
}
```

Tighter app gutters when the source sets them (`column_spacing` `XXS`/`XS`,
`row_spacing` `XS`). Web keeps the surface's side padding and `R`/`L`
gutters.

### Other `isMobileApp` branches

Copy them into the matching file, not the immersion table. Example:
`BrandPageFaireSourceMiniShopProductGridSduiRecommender` builds an expandable
grid on app and a clip-truncated grid (with an extra x-large column) on web.

---

## Default/simple mode (no explicit surface requested)

Use this when user did not explicitly request a specific surface layout.

- Use one section
- Use `layout_section` + `layout.stack_layout`
- Place generated components in `layout_section.components`
- Set required logging fields at both view and section levels

### Default/simple template

```json
{
  "id": "view_layout_preview",
  "logging_data": {
    "view_display_page": "DISPLAY_PAGE_TYPE_UNKNOWN",
    "view_instance_identifier": "sdui_preview",
    "request_id": "preview_request_id"
  },
  "content": [
    {
      "id": "section_1",
      "logging_data": {
        "section_type": "layout_section",
        "section_position": 1
      },
      "is_required_for_interactivity": false,
      "layout_section": {
        "layout": {
          "stack_layout": {
            "row_spacing": {
              "mobile_and_above": "SPACING_NONE"
            }
          }
        },
        "components": [
          {
            "id": "component_1",
            "logging_data": {
              "<look_up_ComponentLoggingData_factory_fields>": "..."
            },
            "on_view": [],
            "<component_type_field>": {
              "<look_up_component_factory_fields>": "..."
            }
          }
        ]
      }
    }
  ]
}
```

**Note**: Replace `<look_up_*>` placeholders by reading the relevant factory class.
Do not guess field names from memory. Keep `"on_view": []` even after filling in
the rest — every `Component` needs it (see "Wrapper-level repeated fields").

### Path B provided factory / snippet — write this skeleton immediately

After the Path B entry point is in context, write this outer shape to
`.scratchpad/sdui-viewlayout-preview.json` (or the `-web.json` / `-app.json`
pair when **Platform-specific payloads** applies) before searching for any
other file.
Fill component bodies from constructor arguments in the provided source
(snake_case). Nested factories that are not in the workspace must not delay
this write.

If the factory builds a vertical list of full-width cards, use `stack_layout`
(not `flow_layout`). Kotlin `SimpleActionBannerComponent(...)` becomes the
Component oneof key `simple_action_banner_component`.

```json
{
  "id": "view_layout_preview",
  "logging_data": {
    "view_display_page": "DISPLAY_PAGE_TYPE_UNKNOWN",
    "view_instance_identifier": "sdui_preview",
    "request_id": "preview_request_id"
  },
  "content": [
    {
      "id": "section_1",
      "logging_data": {
        "section_type": "layout_section",
        "section_position": 1
      },
      "layout_section": {
        "layout": {
          "stack_layout": {
            "row_spacing": {
              "mobile_and_above": "SPACING_NONE"
            }
          }
        },
        "components": [
          {
            "id": "header_1",
            "on_view": [],
            "header_component": {
              "title_element": {
                "slate_text_segments": [
                  {
                    "content": "<headerTitle from the provided factory call>",
                    "type": "PAGE_HEADER"
                  }
                ]
              },
              "title": {
                "text": "<headerTitle from the provided factory call>",
                "style": { "type": "PAGE_HEADER" }
              }
            }
          },
          {
            "id": "card_1",
            "on_view": [],
            "simple_action_banner_component": {
              "main_text": {
                "slate_text_segments": [
                  {
                    "content": "<missionName>"
                  }
                ]
              }
            }
          }
        ]
      }
    }
  ]
}
```

---

## Surface-specific mode (only when explicitly requested)

When user explicitly asks for a known surface, align with that surface's existing ViewLayout patterns:

- `logging_data.view_display_page`
- `logging_data.view_instance_identifier`
- `logging_data.container_identifier` (if used)
- section type (`layout_section` vs other)
- section `style` and layout defaults

If no reliable surface match is found, fallback to default/simple template.

---

## Multi-section template

Use this when the design decomposes into multiple visual blocks.

```json
{
  "id": "view_layout_preview",
  "logging_data": {
    "view_display_page": "DISPLAY_PAGE_TYPE_UNKNOWN",
    "view_instance_identifier": "sdui_preview",
    "request_id": "preview_request_id"
  },
  "content": [
    {
      "id": "section_1",
      "logging_data": {
        "section_type": "layout_section",
        "section_position": 1
      },
      "layout_section": {
        "layout": { "stack_layout": {} },
        "components": [
          {
            "id": "component_1",
            "<component_type_field>": { "<look_up_factory>": "..." }
          }
        ]
      }
    },
    {
      "id": "section_2",
      "logging_data": {
        "section_type": "layout_section",
        "section_position": 2
      },
      "layout_section": {
        "layout": { "stack_layout": {} },
        "components": [
          {
            "id": "component_2",
            "<component_type_field>": { "<look_up_factory>": "..." }
          }
        ]
      }
    }
  ]
}
```

---

## Component-level rules

- Always include `id` on `Component` objects (production uses UUID; deterministic placeholder is fine in preview)
- Populate the fields the corresponding factory class sets — no more, no less (but see "Leaf data messages" below)
- Always include `"on_view": []` on every `Component`, and `"on_view": []` / `"on_click": []` on every `Tile`, even when the factory doesn't set actions — see "Wrapper-level repeated fields" below
- Use valid enum values only; confirm from proto if unsure
- Keep component styling inside component `style`; section-level styling in `Section.style` (not inside `layout_section`)
- All JSON field names must be snake_case (proto JSON mapping convention); verify exact names from factory source

---

## Leaf data messages: default-populate enums and lists (required)

The "mirror the factory, no more no less" rule applies to the **wrapper/component** messages a
factory _constructs_. It does **not** apply to the **leaf data messages** a factory _consumes_ —
e.g. `LeanProductTile`, `LeanProduct`, `BrandTile`, `Image`, money. These objects arrive
already-populated from an upstream data source (recommenders, DB, search), so the factory only
touches a couple of fields (e.g. `badgeList`, `containerStyle`) and leaves the rest intact.

If you only copy "what the factory sets" for these leaf objects, you will omit fields that
production always sends — and clients will silently fail to render the tile/component.

**For every leaf data message, always populate:**

- **Required scalar enums** — with a sensible **non-`*_UNKNOWN`** value.
  Example: `LeanProduct.state` → `"FOR_SALE"` (never leave unset, never use the `_UNKNOWN` zero value).
- **Repeated fields** — as an **empty array `[]`** when there is no data, never omitted.
  Examples on a product tile: `board_tokens: []`, `images: []`, `tags: []` (on `Image`),
  `settings_to_assign_on_view: []`, and `badge_list: { "badges": [] }`.
- **`container_style` on product/brand tiles in a grid** — this is set
  upstream of the tile factory. App payload: `"IMMERSIVE"` (or renderable
  `content_layout: "IMMERSIVE_VERTICAL"`). Web payload: `"DEFAULT"`. See
  "Platform-specific payloads". Never leave it unset on a grid tile.

**Why this matters**: protobuf wire serialization always emits scalar enum defaults and repeated
fields, so clients deserialize expecting them present. A missing `state` enum or a null list is a
common cause of a tile/component that parses but never appears on screen.

---

## Wrapper-level repeated fields: on_view / on_click (required)

Every `Component` and every `Tile` object — regardless of which oneof arm it carries
(`grid_component`, `tile_wrapper_component`, `renderable_product_tile`, `product_tile`, etc.) —
must always emit:

- `Component.on_view` → `"on_view": []` (or the real actions list)
- `Tile.on_view` → `"on_view": []`
- `Tile.on_click` → `"on_click": []` (or the real navigate/action list)

The backend always sends repeated fields, as `[]` when empty, and web deserializes the gzip
payload into plain JS objects with no proto defaults. `encode-payload.py` adds any repeated field
you leave out as `[]` and drops `null`, so the encoded payload matches production. Never write
`null` for a list in the scratchpad JSON: an explicit `null` list (for example `Image.tags`)
crashes the web visualizer with `Cannot read properties of null` and makes the Android viewer
throw a `NullPointerException`.

---

## Product tile contract (required for every product tile)

Android decodes preview JSON into Wire protos with a lenient Gson adapter: any
field that does not exist on the target message is silently dropped, and any
tile that then fails a `!!` in `ProductTileDataListBuilderUseCase` is discarded
without failing the layout. The result is a grid that renders its header but no
tiles. These rules are derived from that Android path and from the proto, and
apply to `product_tile`, `product_with_brand_info_tile`, and `renderable_product_tile`.

### 1. Nesting is fixed

| JSON path                           | Proto message                 | Holds                                                                                                                                                                     |
| ----------------------------------- | ----------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `tile.product_tile`                 | `Tile.SduiProductTile`        | `product`, `variant`, `brand_info`, `responsive_variant` only                                                                                                             |
| `tile.product_tile.product`         | `LeanProductTile`             | `product`, `best_image`, `badge_list`, `min_option_wholesale_price`, `min_option_retail_price`, `images`, `container_style`, `settings_to_assign_on_view`, `quick_add`, … |
| `tile.product_tile.product.product` | `LeanProductTile.LeanProduct` | `token`, `name`, `brand_token`, `state`, `board_tokens`, `promoted_by`, …                                                                                                 |
| `tile.product_with_brand_info_tile` | `ProductWithBrandInfoTile`    | `product` (`LeanProductTile`), `brand` (`BrandTile`)                                                                                                                      |
| `tile.renderable_product_tile`      | `RenderableProductTile`       | its own `layout` / sections shape (see the renderable template)                                                                                                           |

Never place a `LeanProductTile` field on the wrapper, and never place a
`LeanProduct` field on the `LeanProductTile`. If you are unsure which level a
field belongs to, grep the proto: `LeanProductTile` in
`protos/src/main/proto/faire/tiles/core_tiles.proto`, `SduiProductTile` in
`protos/src/main/proto/indigofair/sdui/core/server_driven_layout_tiles.proto`.

### 2. Android hard requirements (tile is discarded if any is missing)

Paths below are written for `product_tile`; for `product_with_brand_info_tile`
read `…product` as `tile.product_with_brand_info_tile.product`. Only
`tile.logging_data` applies to `renderable_product_tile`.

- `tile.logging_data` — non-null object (`instance_identifier`, `tile_position`)
- `tile.product_tile.product` — non-null `LeanProductTile`
- `…product.product` — non-null `LeanProduct` with `token`, `name`, `brand_token`, and `state` (non-`*_UNKNOWN`)
- `…product.best_image` — non-null `Image` with `url` and `tags: []`
- `…product.min_option_wholesale_price` — non-null `FaireMoney` (`amount_cents`, `currency`)
- If `…product.quick_add.quick_add_option` is present, it must carry `option_token`; otherwise omit `quick_add` entirely

### 3. Always-emitted defaults (protobuf wire parity)

On `LeanProductTile`: `badge_list: { "badges": [] }`, `images: []`,
`settings_to_assign_on_view: []`, and `container_style` (`IMMERSIVE` on app
grids, `DEFAULT` on web and everywhere else). On `LeanProduct`:
`board_tokens: []`, `promoted_by: []`. On every `Image`: `tags: []`.

### 4. Variant

`product_tile.variant` is whatever `Tile.ProductTileVariant` name the source
sets (`EVALUATE_TILE`, `DISCOVERY_TILE`, `CONDENSED`, `HEADER`,
`IMAGE_ONLY_TILE`, `IMAGE_ONLY_TILE_WITH_PRICE`, …); copy it, do not rewrite it.
Be aware that the Android viewer renders only `EVALUATE_TILE`, `DISCOVERY_TILE`,
`CONDENSED`, and `HEADER` natively and falls back to discovery with an error log
for anything else, so an image-only grid will look like a discovery grid on the
Android preview — note that in the output rather than changing the variant.
`brand_info` is a `BrandTile` (`token`, `name`, `image`, `profile_image`;
the Android tile reads `profile_image` for the brand avatar), not a
`LeanProductTile.Brand`.

### 5. Pre-encode self-check (run before writing the scratchpad file)

For each product tile, confirm all of the following are true; fix the JSON if
any is false:

1. The nesting matches the tile type: `product_tile` → `product`
   (`LeanProductTile`) → `product` (`LeanProduct`); or
   `product_with_brand_info_tile` → `product` (`LeanProductTile`) → `product`
   (`LeanProduct`) plus a sibling `brand`; or `renderable_product_tile` with its
   own `layout` / sections shape and **no** `LeanProductTile` nest at all.
2. No `LeanProductTile` keys (`best_image`, `min_option_*`, `container_style`,
   `badge_list`, `images`) appear directly under `product_tile` or
   `product_with_brand_info_tile`.
3. For `product_tile` and `product_with_brand_info_tile`, every field in
   "Android hard requirements" is present and non-null on the `LeanProductTile`
   nest (`tile.logging_data` applies to every tile type).
4. For `product_tile` and `product_with_brand_info_tile`, every list in
   "Always-emitted defaults" is present (empty is fine).
5. `variant` is copied from the source unchanged (see "Variant").
6. Every tile — **including `renderable_product_tile`** — has `on_view: []`
   and `on_click: []` on the `Tile` wrapper (see "Wrapper-level repeated
   fields"); every `Component` wrapping it has `on_view: []` too.

Mis-nesting is not caught by the web visualizer, which is why an app-only empty
grid alongside a healthy web preview almost always means rule 1 or 2 failed.
`encode-payload.py` adds any repeated field from rule 4 or rule 6 you leave out
as `[]`, but not messages or enums such as `badge_list` or `container_style`,
and not the non-null Android hard requirements in rule 3.

---

## Factory-aligned field population (required)

The authoritative rules are in SKILL.md, "Critical Requirement: Factory-First Field
Population". Leaf data messages and wrapper-level repeated fields (above) are the write-time
exceptions.

---

## Placeholder and fallback values

- If required image URL missing, use:
  `https://cdn.faire.com/fastly/2a154ee46102d3f1b2a135d88375f2b2162a2b819664472553fe2341b6ea60a4.png`
- If required field missing and unknown, fill placeholder and annotate `// TODO: verify [field]`
- For empty repeated fields and unset enums on leaf data, see "Leaf data messages" above.

---

## Output/iteration workflow

- Save preview JSON to `.scratchpad/sdui-viewlayout-preview.json`, or to
  `-web.json` and `-app.json` when web and app payloads differ (see
  "Platform-specific payloads")
- Keep updating the same file(s) during iteration unless user asks for a new file
- Run `tools/preflight-revyl.sh` once, then build previews (pass the matching JSON to each; full recipe in `references/preview-links.md`):
  - `tools/preview-revyl.sh .scratchpad/sdui-viewlayout-preview-app.json --platform android` and `--platform ios` (or the shared file) → public screenshot URL and live Revyl session link per platform
  - `tools/preview-web.sh .scratchpad/sdui-viewlayout-preview-web.json` (or the shared file) → hosted web URL (staging by default; add `--local` for `http://localhost:3000`)
  - optional `tools/screenshot-web.sh "$WEB_URL"` → local screenshot to check the web render (not published or linked; skip if no headless Chrome)
- `tools/preview-revyl.sh` enforces a max Android deep link length (`SDUI_REVYL_MAX_DEEPLINK_LENGTH`, default `50000`, exit 2). iOS drops deep links over 2048 characters, so the script types longer payloads into the viewer's editor and only fails (exit 2) above `SDUI_REVYL_IOS_MAX_JSON_LENGTH` (default `100000`)
- If the payload exceeds the limit, simplify payload and retry:
  1. Keep one item per visual row type
  2. Drop optional metadata/image fields where possible
  3. Remove extra sections/components not needed to communicate structure
- `tools/preview-web.sh` prints a hosted staging URL by default; pass `--local` to use localhost and the script will non-blockingly check/start the dev server
- Present JSON in fenced block, plus the preview links (do not auto-open any):
  - SDUI Visualizer docs link
  - Android and iOS screenshot and live session links
  - Web URL (`https://www.staging.faire.dev/sdui-visualizer?payload_gzip=...` or `http://localhost:3000/sdui-visualizer?payload_gzip=...` with `--local`)

Always present them as **markdown hyperlinks** — never raw or truncated URLs.
The gzip-encoded query param will be long; that is expected and correct. Never use `...`.

```markdown
Preview docs: [SDUI Visualizer docs](https://www.notion.so/faire/SDUI-Visualizer-Tools-2552efb5c25a80f69d7fd6c009d64296)
Android preview: [Screenshot](https://backend.revyl.ai/api/v1/reports-v3/proof-media/...) · [Live session](https://app.revyl.ai/sessions/...) (Revyl sign-in; ends after 30 min idle)
iOS preview: [Screenshot](https://backend.revyl.ai/api/v1/reports-v3/proof-media/...) · [Live session](https://app.revyl.ai/sessions/...) (Revyl sign-in; ends after 30 min idle)
Web preview: [Web preview](https://www.staging.faire.dev/sdui-visualizer?payload_gzip=...) (no login needed)
```
