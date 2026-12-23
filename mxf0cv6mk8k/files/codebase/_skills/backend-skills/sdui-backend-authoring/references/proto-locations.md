# SDUI Factory and Proto Lookup Guide

The **factory class** for a given message type is the authoritative source of truth for which
fields to populate and how. Proto files alone can't tell you which deprecated fields clients
still read, or which new fields are wired up — the factory shows what production actually sets.

---

## How to find the right factory

### Core element factories (SDUIImage, SDUIText, SDUIButton, SDUIIcon, etc.)

All core element factories live in:

```text
core/core-layout/src/main/kotlin/com/faire/layout/server_driven_ui_converters/utils/
```

Key files:

- `SDUIImageFactory.kt` — authoritative for `SDUIImage` field population
- `SDUITextFactory.kt` — authoritative for `SDUIText` / `SDUITextSegment` field population
- `SDUIButtonFactory.kt` — authoritative for `SDUIButton` field population
- `SDUIIconFactory.kt` — authoritative for `SDUIIcon` field population
- `SDUIAvatarFactory.kt` — authoritative for `SDUIAvatar` field population
- `SDUIComponentContainerFactory.kt` — authoritative for `Component` wrapper field population
- `SDUIIconButtonFactory.kt` — authoritative for `SDUIIconButton` field population
- `SDUIProductTileFactory.kt` — authoritative for `Tile` / product-tile field population
- `SDUIGridComponentFactory.kt` — authoritative for `GridComponent` (including `responsiveHeaderInset`)

Grid immersion (app vs web tile chrome) is **not** set inside the tile factory.
Look at `core/core-layout/src/main/kotlin/com/faire/layout/products/ProductTileContainerStyleApplier.kt`
and call sites (`applyForGridSurface`, `isGridImmersionEnabled`, reorder-hub
`isMobileApp`). See `json-templates.md` → "Platform-specific payloads".

### Component-specific factories

Component-specific factories (e.g., `SearchSuggestionsComponent`, `CarouselComponent`, etc.)
live alongside the producers/fetchers for that surface. Search near the component's
producer or fetcher file:

```bash
grep -r "Factory\|fun build\|fun create" layout/src/main/kotlin/com/faire/<component_area>/
```

### Action factories / helpers

Actions (`Action`, `NavigateAction`, etc.) are typically built inline in producer classes.
Search for usages in:

```bash
grep -r "NavigateAction\|Action(" layout/src/main/kotlin/ --include="*.kt" | head -20
```

---

## Proto locations (for structural reference)

Use proto files to understand message shapes and enum values. Do **not** use them as the
primary field-name authority — use factory classes for that (protos have deprecated fields
that factories intentionally skip).

- **All SDUI protos**: `protos/src/main/proto/indigofair/sdui/`
- **Top-level layout types** (`ViewLayout`, `Section`, `LayoutSection`, `FlowLayout`, `StackLayout`):
  `protos/src/main/proto/indigofair/sdui/core/server_driven_layout_api_data.proto`
- **Core element types** (`SDUIText`, `SDUIImage`, `SDUIButton`, `SDUIAvatar`, etc.):
  `protos/src/main/proto/indigofair/sdui/core/server_driven_layout_core_elements.proto`
- **Action types** (`Action`, `NavigateAction`, `OpenModalAction`, etc.):
  `protos/src/main/proto/indigofair/sdui/core/server_driven_layout_action.proto`
- **Component type registry** (`Component.componentType` oneof, all component message types):
  `protos/src/main/proto/indigofair/sdui/core/server_driven_layout_data.proto`
- **Logging data** (`ComponentLoggingData`, `SectionLoggingData`, `ViewLoggingData`):
  `protos/src/main/proto/indigofair/sdui/core/component_logging_data.proto`
  `protos/src/main/proto/indigofair/sdui/core/server_driven_layout_api_data.proto`
- **Surface-specific components**: `protos/src/main/proto/indigofair/sdui/components/`
