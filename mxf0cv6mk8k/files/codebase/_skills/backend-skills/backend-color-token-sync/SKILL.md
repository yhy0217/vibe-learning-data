---
name: backend-color-token-sync
description: >
  Apply a Slate color token change from Figma to the backend proto. Use when given
  CREATE / UPDATE / DELETE operations from the design token sync pipeline, when asked
  to add, rename, or retire a Slate color token on the backend, or when reconciling
  `protos/protos-core-slate/color.snapshot.json` against the Slate Foundations Figma
  file. Covers the Color enum numbering rules, why primitives and color values are not
  represented here, and the release ordering with the clients.
paths:
  - protos/src/main/proto/indigofair/slate_foundations.proto
  - protos/protos-core-slate/color.snapshot.*
metadata:
  id: a1abf227-e2d4-4b86-b3ed-2000229038d8
  version: 2
  product_area: SDUI
---

# Backend color token sync

Slate colors live in Figma (the **Slate Foundations** file). The backend's only
representation of them is the `Color` enum in
`protos/src/main/proto/indigofair/slate_foundations.proto`, which
server-driven UI uses to name a token for clients to resolve.

The sync pipeline diffs Figma against a committed snapshot and hands you operations:

```json
{
  "type": "CREATE",
  "figmaId": "VariableID:5992:358",
  "path": "Action/Text/Inverse Active",
  "tokenType": "COLOR",
  "collection": "Color",
  "valuesByMode": { "Default": { … }, "On Surface": { … } }
}
```

## The backend stores names, not values

This is the thing that makes the backend different from every other platform. The
`Color` enum is a list of identifiers. There are no hex values, no primitives, and no
modes anywhere in it. Clients own all of that.

So, before doing anything, check what the operation actually asks for:

| Operation                               | Backend action                            |
| --------------------------------------- | ----------------------------------------- |
| `CREATE`, `collection: "Color"`         | Add an enum member                        |
| `CREATE`, `collection: "Color Palette"` | **No-op.** Primitives are not represented |
| `UPDATE` with only `changed.values`     | **No-op.** Values are not represented     |
| `UPDATE` with `changed.path`            | **Stop.** See UPDATE below                |
| `DELETE`, `collection: "Color"`         | Deprecate the member                      |
| `DELETE`, `collection: "Color Palette"` | **No-op**                                 |

A no-op is a real, correct outcome. Say so and change nothing rather than inventing a
place to put the information.

`valuesByMode` and `previousValuesByMode` are present on every operation because the
snapshot format is shared across platforms. Ignore them here.

## Name resolution: Figma path → enum member

Uppercase every path segment, treating a space inside a segment as a word boundary,
and join with underscores.

- `Action/Border/Default` → `ACTION_BORDER_DEFAULT`
- `Action/Text/Inverse Hover` → `ACTION_TEXT_INVERSE_HOVER`
- `Action/Border/Focus Ring` → `ACTION_BORDER_FOCUS_RING`

This reproduces every synced member currently in the enum, with no exceptions.

## CREATE

Add the member with the **next unused number**, which means the current maximum plus
one. Numbers are wire identity in protobuf, so never reuse or reorder them.

```proto
ACTION_TEXT_INVERSE_HOVER = 145;
```

Place it in the block for its group, following the ordering already used there
(members are grouped by prefix and alphabetical within a group), but let the number
follow the global maximum rather than the position. Non-contiguous numbering within a
block is expected and correct.

A block comment at the end of the enum records the next free tag, in the form
"The last tag added was `<MEMBER>`. The next tag number is `<N>`." Take the number
from there rather than reading down to the last line, and update both the member name
and the number in the same change — leaving it stale makes the next sync reuse your
number.

Do not regenerate the downstream clients. iOS, Android, and web pick the new member up
through their own proto refresh, which is not part of this change.

## UPDATE

- **Values only:** no-op.
- **Rename** (`changed.path` is true, `previousPath` set): **stop and open nothing.**

  This enum does not rename members. A member that has shipped keeps its name for as
  long as it exists. A rename is wire-compatible but source-breaking in four repos at
  once, and the name is a published contract rather than a description of the token.

  The equivalent change is a deprecation plus a new member, which is not a backend-only
  change: every client then needs a mapping for the new member, so it has to be
  sequenced like a create. Whether a given rename is worth that is a call for the Slate
  and SDUI owners, not for this skill. Raise it with them and apply nothing here.

  The clients are not blocked meanwhile. Their `Color` keys keep the old member name,
  and renaming the platform-side token is a local change they make without the backend.

## DELETE

Do not remove the member and do not renumber. Mark it deprecated so the number stays
retired:

```proto
PROGRAM_SURFACE_FAIRE_SOURCE = 115 [deprecated = true];
```

That is the existing precedent in this enum. Then remove or migrate backend usages of
the deprecated member.

## Release ordering with the clients

Every client maps this enum exhaustively, so each one stops compiling the moment its
generated code picks up a new member:

| Client  | What breaks                                                             |
| ------- | ----------------------------------------------------------------------- |
| Web     | `slateColorMap`, a total `Record<Color, …>` in `getColor.tsx`           |
| iOS     | the `switch` over `Proto.Color` in `Proto.ServerColor+SlateColor.swift` |
| Android | the `when` over `Color` in `ServerColorMapper.kt`                       |

None of them break on merge. Each picks the member up on its own refresh, and the
break happens then, which is what forces the mapping to be written.

So a backend CREATE has to land first, and each client follows on its next refresh.
Call this out in the PR description so whoever merges knows client changes are
required behind it. Never try to solve it by leaving the member out.

## Members that are not Figma tokens

Three members are not synced and must never be touched by a sync:

- `COLOR_UNKNOWN = 0` — the protobuf zero-value convention.
- `TRANSPARENT = 1` — a convenience value. Note the Figma token `Surface/Transparent`
  maps to the separate `SURFACE_TRANSPARENT = 128`, so do not confuse the two.
- `PROGRAM_SURFACE_FAIRE_SOURCE = 115 [deprecated = true]` — already retired.

None of these appear in the snapshot, so no operation should reference them.

## Verify before opening the PR

- The new member has a number that has never been used.
- No existing number changed.
- The enum's trailing comment names your member and the next free number.
- For a delete, grep the old name across the repo and confirm zero remaining hits.
- You did not edit `color.snapshot.json`.

## The baseline snapshot

`protos/protos-core-slate/color.snapshot.json` records the last Figma state the backend
was synced to. The automation rewrites and commits it **before** you run, so it already
reflects the post-change state. Leave it alone and keep it out of your commit.

It omits `Color` tokens the enum does not have, so real drift surfaces as an operation
instead of being silently absorbed. It does, however, still contain the full
`Color Palette` collection even though the backend has no primitives, so that the first
run does not emit dozens of CREATEs the backend cannot act on. The pipeline now narrows
the diff to the collections each platform models, so `Color Palette` operations should
not reach you at all; if one does, it is still a no-op.
