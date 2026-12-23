# SDUI Component Visualizer

Generate preview JSON for SDUI as a **`ViewLayout` object** (not bare components).
Can also decompose a Figma design into named visual blocks when the user starts from designs.

**Path B write rule (overrides factory lookup):** if a factory, recommender, or
other direct SDUI-constructing file/snippet is already in context, the next
action is writing ViewLayout JSON. Do not search for nested factories or protos.
Nested `*Factory` names are field-name hints, not a search list.
`RecommenderSource` sibling lookup is allowed only for a recommender when
Samurai / `include adjacent` applies. Producer context tracing is different: it
is required in every invocation when an `@Produces` method returns intermediate
data rather than SDUI, regardless of invocation mode.

---

## Critical Requirement: Factory-First Field Population

> **If Path B already provided the constructing source, skip locate.** Use
> constructor arguments from that file or snippet (snake_case). Do not search.
>
> **Otherwise**, before writing JSON for any SDUI proto message that has a factory (components, elements like `SDUIText`/`SDUIImage`/`SDUIButton`, actions, logging data), you must:
>
> 1. **Find the factory** — Locate the `*Factory` class responsible for building that message type.
>    See `proto-locations.md` for factory file locations.
> 2. **Read what it sets** — Inspect the factory's `build`/`create`/`invoke` methods and note every field it populates.
> 3. **Mirror the factory output for the messages it constructs** — Use those fields, with names derived from the factory source (converted to `snake_case` for JSON). For the wrapper/component messages the factory _builds_, do not add or omit fields based on memory or this skill doc — **the factory is the sole field-name authority**.
>
> **Why this matters**: Proto files alone cannot tell you which deprecated fields clients still read or which new fields are live. Factory classes show exactly what production backends emit today. Skipping this step produces incorrect preview JSON that may crash renderers.
>
> **Deprecated fields are required**: Backend factories deliberately populate both new fields and deprecated fields for backward compatibility (e.g. `SDUIHeaderComponentFactory` sets both `titleElement` and the deprecated `title`; `SDUIImageFactory` sets both `imageElement` and deprecated `url`/`altText`). Frontend renderers often still read only the deprecated field. **Include every deprecated field the factory sets.**
>
> **Non-deprecated fields are the primary.** Write the current field first in its real proto shape (e.g. `SDUIText` = `slate_text_segments[]` + `rich_text`, never `{ "text": ... }`). Then derive the legacy field the way the factory converter does (e.g. `SDUITextTextElementConverter.toTextElement` → `{ "text", "style": { "type", "color" } }`). Never emit only the legacy field, and never put the legacy shape on the current field name: a lenient decoder drops it and the preview falls back to the legacy field with default styling. When the source text/type is known (e.g. `titleType = PAGE_HEADER`), set it on both fields. Common pairs: `gridTitle: SDUIText` / `title: TextElement`, `titleElement` / `title`, `imageElement` / `url`, `gridCtaButton: SDUIButton` / `ctaElement: ButtonElement`.
>
> **Scope**: this requirement applies to proto messages built by a `*Factory`, not
> to primitive fields (plain strings, ints, bare enums) — set those directly.
> Path B: the provided source is the field-name authority for every message it
> constructs. Do not apply the locate/search steps to nested factories named in
> that source. A Producer returning intermediate data is the one exception: use
> Producer-based Path B to find the bounded downstream SDUI assembler.
>
> **Provided direct-construction Path B source is enough to write JSON.** If the
> entry-point factory or snippet directly constructs SDUI, that source is the
> field-name authority for every message it constructs (constructor arguments,
> converted to `snake_case`). Nested `*Factory` types mentioned in that source
> do **not** have to be opened unless already in the workspace. Do not search
> for them, stop, or skip the scratchpad write. For intermediate Producer
> output, read the bounded downstream assembler and synthesize producer inputs.

---

## Exception: Leaf Data Messages

The factory rule above governs the messages a factory **builds**. It does **not** govern the leaf
data objects a factory **consumes** (`LeanProductTile`, `LeanProduct`, `BrandTile`, `Image`, money,
etc.), which arrive already-populated from an upstream data source.

- **Factory-built** (e.g. `GridComponent`) → mirror the factory: no more, no less.
- **Factory-consumed** (e.g. `LeanProductTile`) → always set required scalar enums to a
  non-`*_UNKNOWN` value and emit every repeated field as `[]`, even when empty.

protobuf always serializes enum defaults and repeated fields; clients silently fail to render
without them. Full rule and examples: `json-templates.md` → "Leaf data messages".

**Pre-output checklist** — before writing the JSON, verify for every leaf data object: (a) all
required enum(s) set to a non-`_UNKNOWN` value; (b) every repeated field emitted (empty `[]` if no
data); (c) every required `*_image` populated (use the placeholder URL if needed).

## Product tiles: fixed nesting (required)

Legacy `product_tile` is `Tile.SduiProductTile` (`variant`, `brand_info`,
`product`, optional `responsive_variant`); its `product` is `LeanProductTile`
(image, prices, badges, lists, `container_style`); that one's `product` is
`LeanProduct` (`token`, `name`, `brand_token`, `state`). Field names are the
proto names in `snake_case`; there is no `type` / `shape` key. One element of
`grid_component.tiles[]`:

```json
{
  "id": "tile_1",
  "logging_data": { "instance_identifier": "p_1", "tile_position": 0 },
  "product_tile": {
    "variant": "EVALUATE_TILE",
    "brand_info": { "token": "b_1", "name": "Brand", "profile_image": { "url": "https://…", "tags": [] } },
    "product": {
      "product": {
        "token": "p_1",
        "name": "Product",
        "brand_token": "b_1",
        "state": "FOR_SALE",
        "board_tokens": [],
        "promoted_by": []
      },
      "best_image": { "url": "https://…", "tags": [] },
      "min_option_wholesale_price": { "amount_cents": 1200, "currency": "USD" },
      "min_option_retail_price": { "amount_cents": 2400, "currency": "USD" },
      "badge_list": { "badges": [] },
      "images": [],
      "settings_to_assign_on_view": [],
      "container_style": "IMMERSIVE"
    }
  }
}
```

Android decodes previews with a lenient Gson adapter that silently drops keys
that do not exist on the target Wire message, then discards any tile whose
`tile.loggingData` is null, whose `LeanProductTile.bestImage`,
`.minOptionWholesalePrice`, or `.product` is null, or whose nested
`LeanProduct.token`, `.name`, `.brandToken`, or `.state` is null. A
`best_image` or `container_style` placed directly under `product_tile` thus
yields a grid header with **no tiles on Android** while web looks fine. Before
the scratchpad write, run the "Product tile contract" self-check in
`json-templates.md` for every product tile; it also covers
`product_with_brand_info_tile.product` and carousel `LeanProductTile`s.

---

## Prerequisites

**Required — one of:**

1. Figma design link, **or**
2. Component name, **or**
3. Kotlin file path (e.g. a factory, recommender, producer, graph, fetcher, or converter), **or**
4. Pasted Kotlin code snippet that constructs SDUI objects (components, tiles, sections, or a full `ViewLayout`)

**Also needed (where applicable):**

- Use-case context (titles, images, actions) — inferred from input data classes / parameters when starting from code (file or snippet)
- Proto definition (if component is known) — derived from the code source when starting from code
- Surface name **only if** the user explicitly wants a surface-specific layout

---

## Invocation modes

**Interactive** (default): Path A may confirm a Figma block plan; Step 6 asks the user to validate.

**Non-interactive**: use when the caller is Samurai / a githubTask, `949e2591-274c-4511-8c27-8ea78d647f06` (`sdui-pr-visualization`), or the user said not to ask questions. Take Path B only; if the input is a Figma link rather than code, stop and report that non-interactive mode needs a file path or pasted snippet (no Path A or C). Never confirm a plan, never ask to validate, never offer a follow-up skill, never paste ViewLayout JSON into the reply (preview links only). If the **primary** file cannot be read, stop. Missing nested factories are never a stop — skip them and write the scratchpad JSON.

**JSON-only exception** (only if the caller explicitly says `JSON only` or `do not encode`): write scratchpad JSON and stop after Step 5. Do not run encode or preview scripts. Return the JSON in the reply. Default non-interactive Path B is unchanged — still produce the app (Revyl) and web previews.

---

## Layout types

> **Critical**: Always use SDUI layout type names (`stack_layout`, `flow_layout`) — **never** CSS/web terms like "row", "flex", or "grid".

1. Are **all** components full-width and stacked vertically? → **`stack_layout`**
2. Do **any** components share a row, or have different widths per breakpoint? → **`flow_layout`**
3. In doubt → start with **`stack_layout`** (simpler; only needs `row_spacing`).

**`stack_layout`** — simplest option. Only field is `row_spacing`. No per-component width config needed.

**`flow_layout`** — must set `responsive_component_layout_configs` (not the
deprecated `component_widths` field) with one entry **per visible component**
at each breakpoint (`component_index` + `component_width` percent). Omitting
an entry renders that component at zero width.

**Density comes from the hosting surface**, not from this skill. Copy
breakpoint widths from the page template / `FlowSection` /
`ResponsiveComponentLayoutConfigs`. Grids get denser on larger viewports
(~2-wide mobile → ~4–5 tablet/desktop → ~5–6 x-large). Shape, common
mistakes, and the header+grid template: `json-templates.md`.

---

## Platform-specific payloads (web vs app)

Production JSON differs on web vs mobile. **Do not share one encoded payload**
when the source (or a sibling grid) branches on platform.

**Split** into `.scratchpad/sdui-viewlayout-preview-web.json` (`preview-web.sh`)
and `.scratchpad/sdui-viewlayout-preview-app.json` (`preview-revyl.sh`, Android and iOS) when:

- `convert()` / a factory takes `isMobileApp` / `isApp`, or
- the preview is a **product or brand tile grid** (not a carousel, not PDP), or
- you see `isGridImmersionEnabled`, `MOBILE_PRODUCT_TILE_GRID_IMMERSION`,
  `ProductTileContainerStyleApplier`, `applyForGridSurface`, or
  `ContainerStyle.IMMERSIVE`.

Otherwise one `.scratchpad/sdui-viewlayout-preview.json` is enough.

App grids are immersive (tile `container_style: IMMERSIVE`, extra header inset,
full-bleed section). Web stays `DEFAULT`. Field examples and other
`isMobileApp` branches: `json-templates.md` → "Platform-specific
payloads". Encode each file separately (`preview-links.md`).

---

## Step 1: Identify the starting point and decompose

Choose the path below that matches what the user provided.

### Path A — Figma-first

Run when a Figma link is provided and the component breakdown is not yet known.

- Call `mcp_figma_official_get_design_context` with URL-derived `fileKey` + `nodeId`
- Identify visual blocks top-to-bottom (header, repeating cards, footer actions)
- For each block, follow [identify-component.md](identify-component.md) to confirm proto match
- Text, image, and button slots on those blocks are populated from the matching factory (`SDUITextFactory`, `SDUIImageFactory`, `SDUIButtonFactory`) per **Factory-First Field Population**: current field in its real shape first, legacy field derived from it. A design mock never justifies emitting the legacy field alone.
- Confirm the block plan with the user before JSON generation (skip Path A entirely in non-interactive mode)

If Figma access fails, explain the likely cause (Figma MCP auth/link access) and suggest the user check their Figma MCP setup. Then offer Path C (component name only) as an alternative — noting it renders a generic example of the component, not this specific design.

### Path B — Code-first

Run when the user provides Kotlin code that constructs SDUI objects — either a
**file path** (factory, recommender, producer, fetcher, converter, or any class
that builds components/tiles/sections/`ViewLayout`s) **or a pasted snippet**.
Factory-first is the common special case; Producer-based surfaces are equally
valid. Skip Step 2 and proceed to Step 3 after completing this path.

- Read the code:
  - If a **file path** was provided, open and read it.
  - If a **pasted snippet** was provided, use it as the code source directly — no file access needed.
  - **If the file cannot be read** (sandboxed environment, no file tooling, path moved, etc.): do not silently switch to another path. In interactive mode, explain the access issue and ask the user to paste the code or choose Path A/C. In **non-interactive mode**, stop immediately (see Invocation modes).
- Identify all `build*` / `create*` / equivalent constructor methods and the proto message types they construct (these can live in a `*Factory` object, a recommender, a converter, or inline).
- Find the input data class(es) / parameters and their fields (e.g. a `data class MissionData(...)` passed as a parameter, or the arguments named in the snippet).
- Construct synthetic sample instances with realistic placeholder values:
  - Image URLs → use the standard placeholder URL from `json-templates.md`
  - Display names / strings → realistic short strings matching the field's semantic meaning
  - Counts / integers → small positive integers (e.g. 3, 5, 12)
- Identify any wrapper factories used (e.g. `SDUIComponentContainerFactory.createContainer()`, `SDUIHeaderComponentFactory.buildComponent()`) — these determine which fields appear on the `Component` wrapper.
- Note that most code in this path produces `List<Component>`, not a `ViewLayout` — these components will be placed inside a `layout_section` in Step 3. If the code itself constructs a `ViewLayout`, use that shape directly.
- The code source is the field-name authority; **do not run [identify-component.md](identify-component.md)** — proceed directly to Step 3.
- After the entry point is in context **and Sibling context has run when it applies**, **write ViewLayout JSON immediately**. Constructor arguments in direct SDUI-constructing source (snake_cased) are the field names. For a Producer returning intermediate data, the bounded downstream assembler is the layout/field authority and the changed producer is the input-shape authority. Do **not** search the repository for nested factories (header, image, text, icon, action, logging) unless those files are already in the workspace. A missing nested factory is not a Path B read failure — do not ask the user to paste it, and do not skip Step 5.
- **Exception for a recommender when Sibling context applies:** look up the
  surface `*RecommenderSource` that lists that recommender. Producer/fetcher
  primaries never do this lookup.
- **Exception for an intermediate Producer output:** always follow its
  `@Produces` return type downstream to the first SDUI assembler as described
  below, even when Sibling context is disabled.
- On the `Component` wrapper, the oneof key is the constructed type in snake_case: `SimpleActionBannerComponent(...)` → `"simple_action_banner_component": { ... }`. Do not use the Kotlin class name as the JSON key.
- Wrap `List<Component>` output in one `layout_section` with `stack_layout` using the default skeleton in `json-templates.md`, unless the code itself builds a `ViewLayout`, the components share a row (`flow_layout`), or Sibling context produced a header + grid pair (one combined `flow_layout` section).
- If `convert()` / the factory branches on `isMobileApp` **or** the output is a product/brand grid, write **two** ViewLayouts (see **Platform-specific payloads**). Do not collapse those branches into one JSON.

#### Producer-based Path B

Use this branch when the primary file implements `Producer`, declares
`@Produces`, is a `@ProducerGraph`, or consumes a producer graph output.

1. Classify the primary:
   - **Producer/graph node:** read its changed `@Produces` method and return
     type. If it directly constructs `Component`, `List<Component>`, `Section`,
     or `ViewLayout`, it is the visual assembler.
   - **Graph-output consumer/fetcher:** it may have no `@Produces` method and
     may obtain graph output indirectly through a wrapper service/fetcher
     rather than calling `graph.produce(s)` itself. Read the method that obtains
     the output (direct graph call or wrapper call) and the method that turns it
     into components or `ViewLayout`. If this file constructs the SDUI, it is
     already the assembler; do not search for a nonexistent `@Produces` or
     require the graph call to live in the same class.
2. When a Producer/graph node returns intermediate visual data (for example
   `TypeaheadSuggestionGroups`), follow usages of that return type **downstream**
   until the first fetcher/producer that converts it into SDUI components or a
   `ViewLayout` (for example `SearchSuggestionsLayoutFetcher`). Read that
   assembler and stop; do not traverse the whole graph or inspect unrelated
   upstream retrieval nodes.
3. Never execute the producer graph and never query databases, settings,
   recommendation services, search, or live traffic. Build synthetic inputs
   from method parameter names, data-class fields, enum variants, and the
   changed code. Use a realistic best guess: short query text, recognizable
   brand/product names, placeholder images, small positive counts, and enough
   list items to make the layout visible.
4. Preserve visual branches shown by the code. For search suggestions, a useful
   sample can include recent searches, suggested queries, a brand suggestion,
   and any changed card/banner type. Values need to exercise the UI shape; they
   do not need to match real recommendations.
5. Treat the downstream assembler as the field/layout authority and the changed
   producer as the data-shape authority. Write the resulting `ViewLayout`
   immediately after this bounded trace.

When the caller is `949e2591-274c-4511-8c27-8ea78d647f06` (`sdui-pr-visualization`) or the prompt contains the phrase `include adjacent`, also run **Sibling context** below before writing JSON. Otherwise skip sibling collection.

### Path C — Component name only

Run when the user provides a component name but no Figma link and no code (no file path and no pasted snippet). Proceed to Step 2.

Note: Path C frequently terminates at Step 2 if the component name is ambiguous or unknown — treat Step 2 as a required gate, not a formality, and stop cleanly if no proto match is found rather than generating JSON from memory.

---

## Sibling context (non-interactive / explicit only)

Run this section **only** when (a) the caller is Samurai /
`949e2591-274c-4511-8c27-8ea78d647f06` (`sdui-pr-visualization`), or (b) the
user's prompt contains the phrase `include adjacent`. In all other cases skip
directly to Step 3 after Path B.

### Pick the primary visual entry

From the provided files or diff (highest-level producer that still reflects the
visual change):

1. A `*SduiRecommender` `convert()` method.
2. An `@Produces` method that constructs SDUI or returns intermediate visual
   data consumed by a downstream SDUI assembler.
3. A graph consumer/fetcher method that constructs components or `ViewLayout`
   from graph output, even when the class has no `@Produces`.
4. Else a `*ComponentFactory` / `*Sdui*Builder` / `*ComponentProvider`.
5. Else a `server_driven_ui_converters` helper that constructs SDUI messages.

Prefer recommender `convert()` over a nested element factory. Skip
`LayoutElementRecommender` dual-path twins unless that is the only class that
changed and there is no `*SduiRecommender`.

If the primary entry is a shared factory used on many surfaces, visualize that
factory alone — do **not** hunt siblings.

### Collect siblings

When the primary entry is a `ComponentRecommender`:

1. Find the surface `*RecommenderSource` (or `getPageTemplate()` / `source { }`
   block) that lists the primary class. Typical locations:
   `layout/**/*RecommenderSource.kt`,
   `layout/layout-migrating/**/*RecommenderSource.kt`.
2. In that same named `source { }` group, take the previous and next
   `*SduiRecommender` (skip `*LayoutElementRecommender` twins of the same slot).
3. Always include a paired chrome neighbor when the names or comments say they
   render together — header + grid, banner + carousel, title + tiles. Example:
   `BrandPageFaireSourceMiniShopHeaderSduiRecommender` with
   `BrandPageFaireSourceMiniShopProductGridSduiRecommender`.
4. Cap at three recommenders total (primary + up to two neighbors). Do not render
   an entire homepage, category page, or feed.
5. If a sibling file cannot be read, omit it and record that in the presentation
   notes — still visualize the primary component.

When the primary entry is Producer-based:

1. Do not search for a `RecommenderSource`; Producer surfaces may have none.
2. Use Producer-based Path B to find the bounded downstream visual assembler.
3. Derive adjacent visible components and ordering from the assembler's
   `components`, `buildList`, section, or `ViewLayout` construction. Include
   only chrome needed to understand the changed output, capped at the changed
   component plus two visible neighbors.
4. Mock every producer/graph input needed by that rendered slice. Missing live
   data is never a reason to stop when representative synthetic values can
   satisfy the shape.

### Section layout (match production)

Copy surface `FlowSection` / `ResponsiveComponentLayoutConfigs` widths
(do not invent uniform density).

- Header + multi-column grid (MiniShop / search): **one combined
  `flow_layout` section**, not one section per recommender. Header at
  `component_index` 0 width 100; tiles use nested-breakpoint
  `responsive_component_layout_configs` with grid widths. Density increases
  on larger viewports (desktop often 5–6 wide). Sample tile count fills
  complete rows. Template: `json-templates.md`.
- Independent full-width siblings: one `stack_layout` section for the column.
- Header + product/brand grid is a **platform split**: write
  `.scratchpad/sdui-viewlayout-preview-app.json` and
  `sdui-viewlayout-preview-web.json`. Do not share one encoded payload.
- Step 6: label changed vs adjacent next to the preview links.

---

## Step 2: Retrieve the proto structure

> **Skip this step when arriving from Path B (code-first)** — the code source already provides the complete proto structure and field list.

If proto is not already in context:

1. With repo access: use [sdui-component-identifier](identify-component.md) to locate proto definition
2. Without repo access: ask user to paste proto message
3. If no match exists: stop and ask user to verify component name

Do not generate JSON without confirmed proto structure.

---

## Step 3: Choose ViewLayout mode

### Default mode (no explicit surface requested)

Use a **basic/simple `ViewLayout`** template.

- Wrap component content in one `layout_section`
- Choose the layout type for that section (see below)
- Set required view-level and section-level `logging_data`

> When the visual structure is a single vertical list of **full-width** components
> (e.g., a header on top followed by full-width cards), use **one** `layout_section` with `stack_layout` — do not split the header and the list
> into separate sections. When any components share a row (product/image grids,
> side-by-side cards), use `flow_layout` instead — including when a full-width
> header sits above grid tiles in the same section (see Sibling context).

#### Layout type — choose one

Refer to the **Layout types** section at the top of this skill. For side-by-side or percentage-width layouts use `flow_layout`; for full-width vertical stacks use `stack_layout`. Use nested-breakpoint `responsive_component_layout_configs` (not the deprecated `component_widths` field) when using `flow_layout`.

### Surface-specific mode (only when explicitly requested)

If the user explicitly requests a surface (for example, search suggestions):

1. Start with seed mappings for common surfaces:
   - search suggestions
   - search results
   - brand-page search suggestions
   - find similar
2. Then inspect the matching surface fetcher/producer to copy canonical:
   - `view_layout.logging_data` conventions
   - section container type/layout
   - section style values
   - producer output composition and the downstream SDUI assembler
3. If no reliable match is found, fallback to the basic/simple mode.

Surface-specific mode still uses synthetic values. Finding a producer does not
authorize running its graph or fetching live recommendations.

---

## Step 4: Generate ViewLayout JSON

Output must be a JSON object representing `ViewLayout` itself:

- ✅ `{ "id": ..., "content": [...], "logging_data": {...} }`
- ❌ `{ "viewlayout": { ... } }`
- ❌ bare component JSON or component arrays

Use realistic values from user context when available.

> As detailed in the **Critical Requirement: Factory-First Field Population** section above, you must look up the relevant factory before writing any message body. The factory is the sole field-name authority — do not guess from proto files or memory.

Use `json-templates.md` for:

- required fields and logging requirements
- factory-aligned field population rules
- ViewLayout and Section templates
- fallback StackLayout template
- surface-specific alignment rules
- platform-specific (web vs app) payloads for product/brand grids

### Error handling

- **Missing required field** → fill placeholder and add `// TODO: verify [field]`
- **Unknown enum value** → ask user to choose from valid enum list
- **Ambiguous mapping** → use default simple mode and flag assumption

---

## Step 5: Write temporary preview file

Persist the JSON by writing the file to disk **before** presenting
anything, running encode scripts, or searching for nested factories. Create
`.scratchpad/` if it does not exist. Interactive and non-interactive.

- Shared payload (no platform split): `.scratchpad/sdui-viewlayout-preview.json`
- Platform split: `.scratchpad/sdui-viewlayout-preview-web.json` **and**
  `.scratchpad/sdui-viewlayout-preview-app.json` (see **Platform-specific
  payloads**). Write both before encoding.

- A reply that _says_ the file was written is not sufficient.
- A fenced JSON code block in the reply is not sufficient.
- Missing encode/preview scripts in this workspace is not a reason to skip the write — write the JSON, then stop if the scripts cannot run.
- The next action after assembling JSON from a Path B source is this write.

If iterating with the user, keep updating the same file(s) unless they request a new filename.

---

## Step 6: Present and validate

- **Interactive:** show the generated JSON, then ask the user to validate.
- **Non-interactive:** preview links only — no JSON paste, no questions, stop
  on failure. Still write the scratchpad file(s). Include the adjacent-component
  callout when siblings were included.

Follow `preview-links.md` (`encode-payload.py` exit 1 prints the
proto field path to fix): run the Revyl pre-flight once, then
present the staging web visualizer link (not Revyl) plus Android and iOS Revyl
previews (screenshots and live session each) as markdown hyperlinks. A platform
whose script exited non-zero gets no link (iOS exits 6 when it cannot sign in,
7 when the viewer did not render); say why instead. Verify
`.scratchpad/sdui-web-url.txt` and the deep link file of each platform that
exited 0 with its `verify-preview-url.sh` recipes; Exit 1: do not publish. Verify assembled
markdown only when that file or blob exists.

Skip encode scripts and preview links only when the JSON-only exception in
Invocation modes applies.

---

## Proto locations

See `proto-locations.md` (repo access required).

---

## Related workflows and skills

- **`949e2591-274c-4511-8c27-8ea78d647f06`** (`sdui-pr-visualization`): Samurai entry point — visual-change gate and PR comment; delegates Path B (including adjacent recommenders) here
- **[identify-component.md](identify-component.md)**: find matching SDUI proto(s)
- **[build-factory.md](build-factory.md)**: build production factory classes/tests from design
- **`4b2db2fa-4c65-45e4-91da-5ba6f22ac29d`** (`producers`): Producer graph concepts; this workflow reads Producer flow but never executes a graph for a preview
