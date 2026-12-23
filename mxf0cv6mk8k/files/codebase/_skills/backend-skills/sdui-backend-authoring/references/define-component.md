# SDUI Component Definition

Land the **proto contract** for a new SDUI Component or Tile. This skill stops at
registration. Factory code, recommenders, and client renderers belong to the
skills below. Do not visualize a newly defined type — clients have to merge
renderers for the proto first.

## Pipeline

```text
sdui-component-identifier
  reuse existing  → sdui-component-visualizer, then
                    sdui-component-factory and/or create-sdui-recommender
  extend          → THIS SKILL (add fields) → sdui-component-factory
                    (existing renderer may already support visualization)
  create new      → THIS SKILL (proto)
                      → sdui-component-factory
                      → create-sdui-recommender (layout surfaces only)
                    (no visualizer until clients handle the new proto)
```

Do not search Jira or git history. Ask the user when ownership, surface, or
component kind is unclear.

---

## Classify first

If the invoker has not already said which of these this is, **ask and wait**.
Do not draft fields until classified.

| Kind                   | How to tell                                                                       | Also load               |
| ---------------------- | --------------------------------------------------------------------------------- | ----------------------- |
| **Community wrapper**  | Maps to an existing Slate/Community library component                             | `community-wrappers.md` |
| **Conductor-specific** | Conductor campaign, modal, or banner; eligibility/hydration/Conductor-only fields | `conductor.md`          |
| **Net-new SDUI**       | Neither of the above                                                              | `proto-design.md` only  |

A Conductor type that wraps a Community component is **both** — load both
references. The Community contract still caps the SDUI fields; Conductor adds
its own config types on top. Campaign copy/images use `ConductorTextElement`
/ `ConductorImageElement` (not `SDUIText`); campaign messages register on
`SerializableConductorComponent`.

**Invoker must provide:**

- Community wrapper: the Community/Slate component name **and** its contract
  (props, required vs optional, what clients may style vs what the library
  hardcodes).
- Conductor-specific: surface, whether this is campaign config vs
  client-rendered SDUI, and whether it wraps a Community component.

Always also read `proto-design.md`.

---

## Step 1 — Confirm a new type is needed

If the user has not already confirmed **Create New** or **Extend** from
[identify-component.md](identify-component.md), follow that workflow first and stop here if the
recommendation is reuse or compose.

Then decide:

| Question                              | How to choose                                                                                                                                                                                                                                                   |
| ------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Component, Tile, or Section?          | **Tile** if it repeats inside a carousel/grid as a tappable card. **Component** if it is a full-width (or flow) block in a section. **Section** is layout chrome (`stack_layout` / `flow_layout`) — do not invent a new section type here.                      |
| Core, Community, or surface-specific? | **Core** only if it should be available on every SDUI surface and owned by the SDUI team. **Community** if it maps to a reusable Slate/Community component. Otherwise put it under the owning surface (`home/`, `search/`, `digest/`, `conductor/`, `orders/`). |
| New message vs extend vs variant?     | Same fields, different layout → `Variant` enum on the existing type. Additive optional fields that fit the existing meaning → **Extend**. Different structure, interactions, or domain → **Create New**.                                                        |

**Extend path:** skip new-message creation. Add optional fields on the existing
message, update the last-tag comment, avoid deprecated element types, then go
to Step 3.

Docs (supplementary; this skill is self-contained if the links are inaccessible):
[SDUI Component Development](https://www.notion.so/faire/1ad2efb5c25a807aa6cbd3b8d649f4c1),
[Workflows & Best Practices](https://www.notion.so/faire/2702efb5c25a80dab06ff0ad833cc4e4).

---

## Step 2 — Design the proto

Draft the message **before** touching BUILD files.

Classify every visible piece of the design:

1. **Dynamic (proto field)** — instance data, retailer-specific values, or
   behavior the backend should control via settings.
2. **Client-owned (omit)** — layout, spacing, typography, radius, and other
   design-system styling. Same fields + different arrangement is a `Variant`.
3. **Hardcoded on the client (omit or simplify)** — styling/functionality that
   will never vary.

For Community wrappers, the library contract — not generic SDUI elements —
decides how much of (1) vs (3) is on the wire. For Conductor types, do not
expose common SDUI knobs (`Component.style`, full `SDUIText`) that Conductor
will ignore.

Present the draft proto (message + field list + Component vs Tile + folder) as
a numbered summary and wait for confirmation. Do not register files until the
user accepts the shape.

---

## Step 3 — Register the proto

Before starting Step 3, load `registration.md` in full — it
has the file paths, BUILD target shapes, and oneof tag rules for every
sub-step below. Then apply them in this order:

1. New `.proto` file in the folder from Step 1 — do not append to
   `server_driven_layout_core_components.proto`.
2. Add the message to `Component.componentType` **or** `Tile.tileType`
   (Conductor campaign types also register on
   `SerializableConductorComponent` — see `conductor.md`).
3. Update that oneof's last-tag comment.
4. Add `wire_kotlin_compile` + `kt_jvm_library` targets and wire the parent
   oneof proto's `deps`.
5. Set `option (faire.protobuf.requireFactory)` to the conventional factory
   name for this message: `SDUI<MessageName>Factory` for Components or
   `SDUI<TileName>Factory` for Tiles (e.g. `SDUIPromoBannerComponentFactory`).
   Set this in the proto-only PR; the Kotlin class does not exist yet. Detekt
   enforces it once the factory PR lands.

Prefer a **proto-only PR first** so clients can generate DTOs/renderers against
a stable contract while the factory is built.

---

## Step 4 — Hand off to the factory

Do not write Kotlin factory/test code in this workflow. Read
**[build-factory.md](build-factory.md)** next, with the new proto path, message name, and
Figma link. If the user asked only for the proto, stop after Step 3.

Do not follow [visualize-component.md](visualize-component.md) for a newly added proto. It has no client
renderer yet, so a preview is not possible until those client changes merge.

When the type must appear on a layout surface (home, brand, category, cart,
PDP, …), read **[create-recommender.md](create-recommender.md)** after the factory exists. Client
renderers are out of scope — iOS `sdui-component-creator-ios` and Android
`sdui-component-creator` take the proto from here.

If the invoker has not already posted in Slack `#sdui-proposals`, prompt them
in the final message to share the proposed proto path there.

---

## Related workflows

- **[identify-component.md](identify-component.md)**: reuse / extend / compose / create-new gate
- **[build-factory.md](build-factory.md)**: Kotlin factory + tests for a known proto
- **[create-recommender.md](create-recommender.md)**: wire a `ComponentRecommender` onto a surface
- **[visualize-component.md](visualize-component.md)**: existing types only; not for a proto that
  clients have not landed yet
