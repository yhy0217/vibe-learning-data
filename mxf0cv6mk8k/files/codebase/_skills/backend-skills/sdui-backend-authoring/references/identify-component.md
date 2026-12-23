# SDUI Component Identifier

Identify existing SDUI components or tiles that match user requirements. Use this before creating or modifying SDUI components.

## Prerequisites

**Required:**

1. Component description (what it displays and interactions)
2. Figma link (optional)

If a Figma link is provided, extract layout structure, content elements, spacing, and actions.

## Step 1: Analyze Requirements

- Identify placement/surface first (home, search, conductor/site-wide, digest, etc.).
- If the user says “banner,” clarify **above vs. below** site navigation.
- Categorize by visual structure (banner/tile/carousel/list/hero/etc.).
- Is the provided view a composition of multiple components/tiles?
  For example, a carousel containing several tiles, or a layout containing multiple components.

## Step 2: Search for Matching Components

- Search by placement, then by structure:
  - Surface / Community first:
    - `grep -rn "KEYWORD" protos/src/main/proto/indigofair/sdui/components/ --include="*.proto"`
    - If placement is known, narrow to a subfolder like:
      - `components/home/`, `components/community/`, `components/conductor/`,
        `components/search/`, `components/digest/`
  - Then core components (Carousel, Grid, Header, …):
    - `grep -rn "KEYWORD" protos/src/main/proto/indigofair/sdui/components/core/ --include="*.proto"`
  - Then tiles + elements:
    - `grep -rn "KEYWORD" protos/src/main/proto/indigofair/sdui/core/ --include="*.proto"`
  - Then all SDUI protos as last resort:
    - `grep -rn "KEYWORD" protos/src/main/proto/indigofair/sdui/ --include="*.proto"`
  - Read proto comments to confirm purpose. Substitute the candidate
    message name and file path from the search above — do not grep the
    literal strings `MESSAGE_NAME` or `FILE_PATH`:
    `grep -B 5 -A 30 "^message MESSAGE_NAME" FILE_PATH`
- Decision: single best match vs. top 2–3 candidates vs. no match.

## Step 3: Handle No Match / Partial Match

Use the gap analysis and decision framework below to choose **Extend**, **Compose**, or **Create New**.
If there are no close matches, skip directly to suggesting creating a new component.

### Gap analysis

Identify what’s missing from the closest candidate:

- **Missing Fields**: Required data not in proto (e.g., need `featureCards`, component only has `title`)
- **Missing Variant**: Layout variation not supported (e.g., need horizontal layout, only vertical exists)
- **Missing Styling**: Visual treatment not configurable (e.g., need gradient background, only solid colors)
- **Structural Mismatch**: Fundamentally different structure (e.g., need nested sections, component is flat)

### Decision framework

- If there are multiple variant values, find the most likely match.
  If none seem likely or the choices are ambiguous, and a confirmed
  existing proto has been identified, help the user visualize
  recommended options using [sdui-component-visualizer](visualize-component.md). Do not invoke
  the visualizer if no confirmed proto exists yet.
- If styling values are missing but variant values are present, assist the user in evaluating variant values.
- Otherwise, if styling requires dynamic/configurable values, note that styling configuration may need to be added.
- If new fields are required as the information is dynamic/backend controlled,
  ensure there are no conflicting field configurations options.
  For example, we should only add a configurable background image if all component variants support it.

### Criteria

- **Extend (preferred for surface-specific components)**:
  - Not a CORE component
  - Backwards compatible (new fields optional)
  - Semantic fit for all variants
  - Low combinatorial complexity
  - Same domain
- **Compose**:
  - Distinct sections with clear boundaries
  - Independent interaction areas
  - No shared background spanning sections
- **Create new**:
  - New fields required but extension does not make sense following the above criteria
  - Unique user interactions specific to a particular domain, such as firing a specific network request
  - Composition leveraging FlowLayout is not possible

## Step 4: Present Candidates

Provide the user your recommendation, including the proto references for the selected candidate.

- **Reuse** — a matching proto exists. Prompt the user to visualize with
  [visualize-component.md](visualize-component.md). If they need a new factory for that existing
  type, read [build-factory.md](build-factory.md). If the component also needs to be
  wired onto a layout surface, continue with [create-recommender.md](create-recommender.md) after
  the factory.
- **Extend** — a matching proto exists but needs new fields. Read
  [define-component.md](define-component.md) to add those fields. The existing type may
  already have a client renderer; do not skip visualization solely because
  the proto is changing. Once the proto lands, [build-factory.md](build-factory.md) can
  be used against the updated type. Then [create-recommender.md](create-recommender.md) only if
  wiring a layout surface.
- **Create New** — no matching proto. Read [define-component.md](define-component.md) to
  define it. Do not visualize or generate a factory until the proto exists;
  there is no client renderer for a type that is not defined yet. After the
  proto, read [build-factory.md](build-factory.md), then [create-recommender.md](create-recommender.md) only
  if wiring a layout surface. Client renderers are out of scope here
  (`sdui-component-creator-ios`, `sdui-component-creator`).
- If the type wraps a Community/Slate component, include the library
  contract in the handoff: the Slate/Community component name and which
  props are required vs optional vs client-owned. If it is
  Conductor-specific, include the campaign contract: the surface, which
  fields are campaign-configured vs client-rendered SDUI, and whether it
  wraps Community. Do not draft a new proto in this workflow.

## Related Resources

### Proto locations (use these paths directly)

- **All SDUI protos**: `protos/src/main/proto/indigofair/sdui/`
- **Core components**: `protos/src/main/proto/indigofair/sdui/components/core/`
- **Surface / Community components**: `protos/src/main/proto/indigofair/sdui/components/`
- **Tiles**: `protos/src/main/proto/indigofair/sdui/core/server_driven_layout_tiles.proto`
- **Core elements**: `protos/src/main/proto/indigofair/sdui/core/server_driven_layout_core_elements.proto`

### Related workflows

- **[define-component.md](define-component.md)**: new or extended proto when this workflow recommends
  Create New or Extend
- **[build-factory.md](build-factory.md)**: Kotlin factory for a confirmed existing proto
- **[create-recommender.md](create-recommender.md)**: wire a type onto a layout surface
- **[visualize-component.md](visualize-component.md)**: existing types only. Provide **component name**,
  **use case context** (title/images/actions),
  and **proto definition** (message block)
