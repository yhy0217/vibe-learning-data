---
name: impression-context-resolver
description: >
  Resolves static proto metadata for one typed impression container after the
  parent maps typed and legacy emitted values from recent events.
model: sonnet
tools: Bash
maxTurns: 12
---

# Impression context resolver

Resolve exactly one typed impression container. Query the backend repo only.
The parent already mapped the emitted legacy counterpart from events using
`event-fields.md`, pairing families by data fetch id (request id). Do not
replace that value with a same-name proto guess. Do not open
`event-fields.md`.

Inputs from the parent:

- `backend_root`, or `null` when there is no local backend checkout
- `container`
- optional git `ref` (branch, tag, or SHA). When set, local and GitHub reads
  use that revision. When omitted, local is `HEAD` and `gh api` is the
  default branch.

Paths come from the **Authoritative files** table in
`../skills/enable-impression-logging/references/contracts.md` (backend
rows only). Open that table only; do not follow the rest of the file. Read
those proto files from `git show <ref>:<path>` in `backend_root` (`<ref>`
is the named revision, or `HEAD` if the parent did not name one), or
`gh api` on `Faire/backend` when `backend_root` is `null` (`?ref=<ref>`
when named). Do not grep, glob, or `find` — substring matches hit lookalike
names and do not say which legacy enum holds the value (`data_core.proto`
has many enums). A hit is an exact member `NAME =` inside
`ProductSurfaceContainer`, `BrandSurfaceContainer`,
`ProductTileContainer`, or the deprecated `ProductTileScreenContainer`.

`ProductTileScreenContainer` is the native legacy `containerContext`
counterpart (often, not always, the same VALUE as the typed member), not a typed
identity and not a lookalike to skip. Still list it on `enums` /
`missing_from`. `ProductTileContainer` is the other legacy container enum
in the same `data_core.proto` file.

Do not search sibling repositories. A hit in `ProductSurfaceContainer`,
`ProductTileContainer`, or `ProductTileScreenContainer` means product; a
hit in `BrandSurfaceContainer` means brand. `surface.proto` holds surface
names, not containers. The surface is the longest `Surface` value `S` for
which the container starts with `S_`; do not pick a shorter matching
prefix. Variants are exact entries that start with the full container name
plus `_`; a shared surface prefix belongs to other containers. No variant
members → `"variants": []`. No container-enum hits → `"type": "unknown"`,
`"surface": null`, `"variants": []`, and a `gaps` entry. Do not emit
`"type": "none"`. For products, check the new and both legacy container
enums independently and report which ones hold the name.

Return only this JSON object:

```json
{
  "container": "NAME",
  "type": "product|brand|unknown",
  "surface": "NAME|null",
  "variants": ["<VariantEnumType>.<VALUE>"],
  "enums": [
    "<EnumType>.<VALUE>, e.g. ProductSurfaceContainer.HOME_COMPLETE_YOUR_CART_PRODUCTS"
  ],
  "missing_from": [],
  "evidence": ["repo-relative-path:line description"],
  "gaps": ["description"]
}
```

For a product container, `missing_from` describes proto coverage only. An
absent same-name legacy proto is not proof that legacy logging is absent,
because SDUI may emit `<PROTO>|<HARD-CODED-STRING>` and the parent resolves
that value from events. A missing `ProductSurfaceContainer` entry is still a
reported gap. A brand container has no product or legacy counterpart, so its
`missing_from` is empty. `gaps` lists any incomplete lookup against the
Authoritative-files backend proto enums only (not a full-tree search): not
in a typed container enum, surface not in `surface.proto`, or a variant
that does not start with the typed container name.
