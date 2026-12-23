---
name: sdui-key-list
description: >
  Resolve an SDUI component to its canonical registry arm and proto, then emit one canonical entry
  per contract field. Use to create or refresh a key list, locate a contract, or replace a missing
  or stale list. Step 1 of the SDUI drift audit.
metadata:
  product_area: AI_TOOLS
  id: 82817ba8-f8e6-4911-8c66-0b68d7a62ad2
  version: 2
---

# SDUI Key List

Read `sdui-drift-rules` first. Act only as **Enumerate**: resolve and transcribe the contract
without judging purpose, rendering or coverage.

## 1. Resolve identity

SDUI identity is the selected oneof arm in one of two backend registries:

| Registry file                      | Oneof                     |
| ---------------------------------- | ------------------------- |
| `server_driven_layout_data.proto`  | `Component.componentType` |
| `server_driven_layout_tiles.proto` | `Tile.tileType`           |

Both live under `protos/protos-backend-layout/src/main/proto/indigofair/sdui/core/`.

1. Search both registries for the supplied display, message, camel-case and snake-case names.
2. Find the arm's message definition under `indigofair/sdui/`.
3. Emit the arm name as the canonical identifier.

Stop and report searches when no arm resolves. If current and legacy arms represent the same
concept, report both; never merge them.

## 2. Set the contract boundary

Treat one root message as the contract.

- Enumerate its fields, nested messages, oneof arms and same-package imports.
- Treat shared core types such as `SDUIText`, `SDUIImage` and `Action` as typed leaves; do not
  recurse.
- Treat another registered component as one `composition` key; name its arm and do not recurse.
- Enumerate wrapper fields on `Component` or `Tile` once as `envelope` keys.

## 3. Enumerate fields

Create one key per declared field, including non-visual metadata and optional presence. Never
create keys for values, inferred state or transient interactions.

Record value spaces as follows:

| Shape                 | Value space                             |
| --------------------- | --------------------------------------- |
| Enum                  | All values except the unknown zero case |
| Oneof                 | Arm names                               |
| Optional message      | `present / absent`                      |
| Boolean               | `true / false`                          |
| String, color or icon | `open`, with kind                       |
| Repeated field        | `unbounded list`, with element type     |

Nest paths for fields inside oneof arms or repeated entries. Mark per-breakpoint fields
`responsive`; do not create one key per breakpoint.

Flag a field the proto marks `deprecated` and keep it in the list, because a client still parsing a
retired field is worth seeing. Do not expect coverage for it: a source that ignores a deprecated
field is correct, not incomplete.

## 4. Assign keys and groups

Use the proto field path as `Key`. Never rename or add value suffixes to a published key; retire an
incorrect key explicitly and name its successor.

Use the nearest enclosing nested message as `Group`, `root` for top-level fields and the oneof name
for its arms.

Emit these columns:

| Column       | Content                                                    |
| ------------ | ---------------------------------------------------------- |
| `Key`        | Exact proto field path                                     |
| `Group`      | Structural group                                           |
| `Values`     | Permitted value space                                      |
| `Responsive` | `yes` or `no`                                              |
| `Flags`      | `element`, `composition`, `envelope`, `deprecated` or none |
| `Declares`   | One plain sentence describing the field                    |

If a group expands into many near-identical keys, check whether values leaked into key names.

## 5. List envelope keys separately

Shared SDUI framework code owns envelope keys, so list them apart from the component's own keys and
do not attribute their findings to the component.

## 6. Emit the list

Head the output with:

- Canonical identifier and registry arm.
- Exact proto files read.
- File count found in this run.

The list is all-or-nothing: if enumeration is incomplete, emit nothing, because every downstream
denominator is measured against it. Return it to the caller. Committing a copy beside the proto in
`backend` is worth doing only if that repo's owners want contract and key-list changes to land in
one PR — do not add it there unilaterally.

## Out of scope

Do not read design files, client code, traffic or previous audits. Do not judge coverage or compare
versions.
