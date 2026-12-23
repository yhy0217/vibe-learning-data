---
name: component-api-alignment
description: This skill should be used when kicking off a Component API alignment process for a Figma component. It takes a library target ("slate" or "community") and a Figma component URL, extracts component properties via the Figma MCP, creates a new entry in the appropriate Notion database, and populates the inline prop table with inferred cross-platform prop mappings (Web, iOS, Android) based on Figma property types. Use when a designer or engineer says "component API alignment slate [url]", "component API alignment community [url]", "start API alignment for [component]", or "add [component] to API alignment".
metadata:
  product_area: SLATE_DESIGN_SYSTEM
---

# Component API Alignment

## Overview

This skill automates the API alignment process for design system components. Given a library target (`slate` or `community`) and a Figma component URL, it extracts all component properties from Figma, creates the component's entry in the appropriate Notion database, and pre-populates the inline prop table with cross-platform type mappings inferred from Figma property types.

## Argument Parsing

The skill accepts two arguments:

1. **Library target** — either `slate` or `community` (required, comes first)
2. **Figma component URL** — a `figma.com/design/...` URL (required)

**Example invocations:**

- `/component-api-alignment slate https://figma.com/design/...`
- `/component-api-alignment community https://figma.com/design/...`

Use the library target to select the correct database IDs throughout the workflow (see Database IDs section below).

## Database IDs by Library

### Slate

- **Component data_source_id:** `3202efb5-c25a-807a-8191-000b332f662f`
- **Component collection URL:** `collection://3202efb5-c25a-807a-8191-000b332f662f`
- **Template ID:** `3202efb5-c25a-80c1-8a81-fc0d188fd1ce`
- **Prop data_source_id:** `3202efb5-c25a-8018-8afa-000b58d9a2d4`
- **Prop collection URL:** `collection://3202efb5-c25a-8018-8afa-000b58d9a2d4`

### Community

- **Component data_source_id:** `e7d2efb5-c25a-83c1-8e1c-876455d426f1`
- **Component collection URL:** `collection://e7d2efb5-c25a-83c1-8e1c-876455d426f1`
- **Template ID:** `21d2efb5-c25a-82a8-80fb-01fc4fd4394b`
- **Prop data_source_id:** `6f02efb5-c25a-83c2-a7d2-872e7cf36081`
- **Prop collection URL:** `collection://6f02efb5-c25a-83c2-a7d2-872e7cf36081`

## Workflow

### Step 1: Extract Figma Component Data

Use the Figma MCP to get component details from the provided URL.

Use `get_design_context` with the Figma URL to extract:

- Component name
- All component properties (name + type: BOOLEAN, VARIANT, TEXT, INSTANCE_SWAP)
- Any nested instances (→ prefixed props)

Parse the node ID from the URL format: `figma.com/design/:fileKey/...?node-id=:nodeId` — convert `-` to `:` in the node ID.

**Branch URLs:** if the URL is of the format `figma.com/design/:fileKey/branch/:branchKey/...`, use the `branchKey` as the `fileKey` when calling the Figma MCP.

**CRITICAL: Always set `disableCodeConnect: true`** when calling `get_design_context` for prop extraction. Without this flag, the tool only returns props that are mapped in Code Connect, silently omitting all other Figma component properties. With it disabled, the full raw prop list is returned.

If `get_design_context` doesn't surface props clearly even with `disableCodeConnect: true`, use `get_metadata` to inspect the node structure.

### Step 2: Select Database IDs

Based on the library target argument (`slate` or `community`), select the appropriate set of IDs from **Database IDs by Library** above. Use these IDs for all subsequent Notion steps.

### Step 3: Check for Existing Notion Entry

Query the component database to avoid duplicates:

```sql
SELECT url, "Component" FROM "<component collection URL>"
WHERE "Component" = '<component name>'
```

If an entry already exists, confirm with the user before proceeding.

### Step 4: Create the Component Page in Notion

Use `notion-create-pages` to create a new page in the component database, then apply the template so the inline prop table view is embedded.

**4a. Create the page**

Parent: `data_source_id: <component data_source_id for the selected library>`

**Required properties to set:**

- `Component` (title): The component name (match Figma name, e.g., "Progress Bar")
- `Figma` (text): The Figma component name as it appears in Figma (e.g., "Slate Progress Bar")
- `Status` (status): Set to `"Not started"`
- `Platform` (multi_select): Default to `["All"]`; use `["Figma", "Web", "iOS"]` if Android isn't supported; use `["Figma", "Web"]` if mobile isn't relevant

**Optional properties (populate if known):**

- `Web` (text): PascalCase component name (e.g., "ProgressBar")
- `iOS` (text): Same PascalCase (e.g., "ProgressBar") or `-` if not applicable
- `Android` (text): Same PascalCase (e.g., "ProgressBar") or `-` if not applicable

**4b. Apply the default template**

After the page is created, immediately call `notion-update-page` with `apply_template`:

```
page_id: <newly created page id>
command: apply_template
template_id: <template id for the selected library>
```

This embeds the inline prop table view on the page. Template application is asynchronous — the inline view will appear shortly after the call completes.

### Step 5: Infer and Create Prop Entries

For each Figma component property, create a row in the prop database.

Parent: `data_source_id: <prop data_source_id for the selected library>`

Use the prop type mapping vocabulary in [prop-type-mappings.md](./references/prop-type-mappings.md) to infer:

- `Figma Type` → appropriate `Web Type`, `iOS Type`, `Android Type`
- Naming conventions for each platform
- Whether the prop is platform-scoped (Figma-only, Web-only, etc.)

**For each prop, create a page with these properties:**

- `Figma Name` (title): Exact prop name from Figma
- `Figma Type` (select): Mapped type — see [prop-type-mappings.md](./references/prop-type-mappings.md)
- `Web name` (text): camelCase version of the prop name
- `Web Type` (multi_select): Inferred from Figma type
- `iOS name` (text): camelCase or dot-notation for nested (e.g., `variant.success`)
- `iOS Type` (multi_select): Inferred from Figma type
- `Android name` (text): camelCase or dot-notation for nested
- `Android Type` (multi_select): Inferred from Figma type
- `Platform` (multi_select): `["All"]` unless clearly platform-scoped
- `Status` (status): `"Not started"`
- `Component` (relation): Array containing the URL of the component page just created

**Figma-only props** (internal layout toggles, visibility switches, frame-level variants) should be marked:

- `Platform`: `["Figma"]`
- Web/iOS/Android name: leave blank
- Web/iOS/Android Type: leave blank

### Step 6: Confirm and Summarize

After creating all entries, output a summary table:

```
Library:       slate | community
Component:     [Name]
Notion page:   [URL]
Props created: [N]

| Figma Name       | Figma Type | Web name   | iOS name   | Android name | Platform |
|------------------|------------|------------|------------|--------------|----------|
| variant          | Enum       | variant    | variant    | variant      | All      |
| isDisabled       | Boolean    | disabled | isDisabled | isDisabled   | All      |
| → Icon Instance  | Nested     | icon       | —          | —            | Figma/Web|
```

Flag any props where type inference was uncertain so the user can review.

## Notes

- The `Figma Name` for nested instance props conventionally uses `→` prefix (e.g., `→ Icon Instance`)
- `Variant` props that represent the component's visual variant map to `enum` across all platforms
- Figma `Boolean` props that control internal Figma state (like `Open`, `Show Icon` for Figma layout) are often Figma-only — look for hints in the prop name or values
- When a prop exists only for layout control in Figma, mark `Platform: ["Figma"]` and add a note explaining the code equivalent
- Refer to [prop-type-mappings.md](./references/prop-type-mappings.md) for the full type vocabulary and naming conventions
- Refer to [notion-schema.md](./references/notion-schema.md) for all database IDs and property schemas
