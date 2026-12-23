---
name: sdui-client-spec
description: >
  Describe one SDUI component in one client repository: registration, rendered outcomes and key
  coverage. Use to create or refresh an iOS, Android or web rendering spec. Step 2 of the SDUI
  drift audit.
metadata:
  product_area: AI_TOOLS
  id: 2eceaf58-d336-461f-a604-af718add13c7
  version: 2
---

# SDUI Client Spec

Read `sdui-drift-rules` first. Act only as **Describe**: report current behavior without judging
correctness.

**Input:** Canonical key list, one client repository and a pinned SHA.

## 1. Validate scope

1. Pin and return the repository SHA.
2. Read the key list; stop if it is missing or stale. Never derive keys here.
3. Read repository spec conventions when available.
4. Check registration before evaluating keys.

The spec's first line must be `Registered: yes / no / legacy-arm-only`.

- `no`: return that line plus the registry query and hit count. Treat every key as
  `n/a — not registered`.
- `legacy-arm-only`: name the implemented arm and stop.
- Web: report the registered surface set.

## 2. Find the implementation

| Platform | Registration                                                                   | Primary evidence                                         |
| -------- | ------------------------------------------------------------------------------ | -------------------------------------------------------- |
| iOS      | `SDUIRegistry.registerComponent` / `registerTile`; lower-camel enum case       | SwiftUI view branches, snapshot tests and fixtures       |
| Android  | Hilt set binding for `SDUIComponentPlugin` / `SDUITilePlugin`; wire camel case | ViewState branches and screenshot tests                  |
| Web      | Per-surface `ComponentRenderMap` or tile renderer map; snake case              | Renderer branches, colocated tests and Storybook stories |

Snapshot and screenshot tests carry a committed reference image — the recorded baseline each run is
compared against, sometimes called a golden. Read those images as rendering evidence; the assertion
code alone only proves a test exists. On web the equivalent is a Storybook story and its Chromatic
visual snapshot. SDUI components may not have web visual coverage yet, so treat its absence as
missing evidence rather than absent rendering, and say which of the three kinds you actually read.

Trace thin SDUI adapters into delegated UI modules. Record dead registrations,
feature-package-only registrations and per-screen exclusions.

## 3. Describe key coverage

Apply the shared Describe contract. Skip `composition`; include and tag `envelope`.

For each key, record:

- Whether the client handles the field.
- Which closed values or open variations it handles.
- The platform-neutral rendered or observable outcome.
- For responsive keys, breakpoint and unset-value behavior.

A DTO or mapper proves parsing only: mark it `model only` unless a view consumes it. For non-visual
keys, describe observable logging, token or settings behavior.

Prefer evidence in this order: executed rendering tests, exhaustive view branches, consumed
enumerated types, read reference images and fixtures, source inference, model only.

For every `no`, run and record the literal query that should have found coverage and its hit count.
Search by field, value or domain term—not filename. Missing tests are missing evidence, not
absence.

## 4. Write the spec

Use the same `{component}-rendering` name across clients. Include:

1. **Registration:** status, arm, web surfaces and registry evidence.
2. **States:** key, group, covered, outcome.

Append the shared Describe footer with the pinned SHA and file count. Flag inferred rows. Do not
treat the spec as trusted until a client expert reviews it.

## Out of scope

Do not compare sources, recommend fixes, change rendering code or read design.

Client state the contract does not explain is out of scope. Do not hunt for it and do not report
it; a spec that covers only the key list is complete.
