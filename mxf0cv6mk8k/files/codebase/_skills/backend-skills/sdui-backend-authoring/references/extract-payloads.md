# Extract payloads from existing SDUI usages

## Goal

Produce Storybook tests and Chromatic screenshots based on how the SDUI renderers are used in backend.
Useful for adding test coverage before major refactors, or for cleaning up unused SDUI properties.

## 1. Locate usages

Search factories and proto constructors (limit scope based on user request):

```bash
rg 'SDUI\w+Factory\.(buildComponent|buildTiles|buildBrandTiles|createContainer|createSDUI)' \
  --glob '*.kt' core/core-layout layout backend backend-layout retailers
```

For a **specific component**, grep the factory name, e.g. `SDUIBannerComponentFactory`,
`SDUIHeaderComponentFactory`, `SDUIAlertBannerComponentFactory` and the proto constructor
name, e.g. `BannerComponent`, `HeaderComponent`, `AlertBannerComponent`.

Do not check **integration tests**, as they often build full JSON which is not used in production.

### 2. Read the builder chain

At each call site:

- Identify the root call for the relevant component (e.g. `imageElement` may be nested inside a component).
- Note **branching** (feature flags, A/B, null vs non-null children) → each branch is a
  candidate **payload** (`Default`, `WithSubtitle`, `EmptyState`, etc.).
- Note nested types. For example the component may contain `imageElement`, but may not use
  the `overlay` property. Excluding unused attributes will make it easier for clients to identify unused
  attributes, and prevent false positives in regression tests.

### 3. Produce JSON in plan document

- Prefer **structure taken from code** (real strings, enums, URLs from literals).
- Use snake_case for JSON fields, Faire's wire JSON format, to match what clients expect to receive.
- Emit multiple formatted JSON payloads in a single document.
- Give each payload a name to identify the test.
- The document should be formatted like a plan so it can be sent to a separate agent to generate tests in client repos.

## Quality bar

- **Realistic data** from usages — not generic `foo` / `lorem` unless the code uses placeholders.

## Related skills

- **[sdui-component-identifier](identify-component.md)**: resolve proto when the component type is unclear.
- **[sdui-component-visualizer](visualize-component.md)**: generate synthetic JSON when **no** Kotlin usage exists yet.

## Limits

- Dynamic values (DB, user-specific, time-dependent) → substitute static **representative**
  values and note the source field.
- Deeply nested builders → focus on the **component under test**; stub siblings with minimal
  valid JSON if the renderer requires a parent.
