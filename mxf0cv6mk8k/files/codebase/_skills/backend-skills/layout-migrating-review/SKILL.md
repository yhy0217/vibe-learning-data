---
name: layout-migrating-review
description: >
  Review PRs that add or change files under `layout/layout-migrating`. Default new Layout
  work to `layout/src` instead of growing the shared cutover module. Use when a PR adds or
  updates files in `layout-migrating`, `layout-migrating-pdp`, `layout-migrating-settings`,
  or `layout-migrating-pdp-settings`. Posts a concern when the file can live in `layout/src`,
  an audit ask when it cannot, and a follow-up reminder when the file is being migrated from
  the monolith. Trigger phrases: "review this layout-migrating PR", "should this be in
  layout/src", "layout-migrating placement review".
paths:
  - layout/layout-migrating/**
metadata:
  id: 0090ce26-e770-45f3-870c-bdd2b3863490
  version: 5
  product_area: INSPIRE
file_review_triggers:
  - "layout/layout-migrating/**"
scope_filter:
  paths:
    - "layout/layout-migrating/**"
---

# Layout-migrating placement review

`layout-migrating` is a **shared staging module** used by the Layout service and the
monolith (`backend-layout` and other leftover callers) during extraction. It is not the
long-term home for Layout code. New Layout-owned work belongs in `layout/src` whenever
that compiles and is reachable without a monolith classpath.

End-state ownership is `layout/SERVICE_BOUNDARY.md`. Current cutover state is
`layout/SERVICE_EXTRACTION.md`. Remaining monolith Layout code is mostly
`backend/backend-layout` (see `layout/SERVICE_EXTRACTION.md`); leftover callers
also exist under other `backend/backend-*` packages and `search/`.

Apply this skill whenever the PR diff includes `layout/layout-migrating/**`. Do
not wait to be asked.

## Why this skill exists

`layout/src` (`//layout/src/main/kotlin:layout`) is Layout-service-only. The monolith
cannot depend on it. `layout-migrating` is `//visibility:public` and is on the monolith
classpath, so every new file there keeps extraction unfinished and charges both
deployables.

Growing `layout-migrating` is the default accidental path because that is where existing
recommenders and templates sit. This review exists to stop that default.

## Scope

Review **added and modified** files under `layout/layout-migrating/**`, including
`layout-migrating-pdp`, `layout-migrating-settings`, and `layout-migrating-pdp-settings`.

Skip the whole review (post no comments) when the PR only:

- deletes files from `layout-migrating`
- moves files **out of** `layout-migrating` into `layout/src` (or `layout-settings`)
- touches mechanical files with no new Layout logic: `BUILD.bazel`, detekt baselines,
  apostrophe/comment string baselines, lockfiles, generated sources

In a mixed PR, review only the `layout-migrating` adds and edits that remain after those
skips.

## Getting the diff

Diff against `main`, not `green`.

```bash
base="$(git merge-base main HEAD)"
git diff --name-status "$base" -- layout/layout-migrating
git diff --name-status --diff-filter=DR "$base" -- backend search
```

The first command is the in-scope set. The second is the deleted/renamed side
outside Layout: a file that is new in `layout-migrating` and deleted or renamed
from `backend/**` or `search/**` (same basename or type) is a migration, not
net-new work. Do not limit that search to `backend-layout`; other leftover
callers live under `backend/backend-*` and `search/` (see
`layout/SERVICE_EXTRACTION.md`).

## Step 1 — Classify each in-scope file

For each added or modified path, pick **one** bucket before commenting.

### A. Monolith → `layout-migrating` migration

True when **any** of these hold:

- the same type/file is deleted or renamed from `backend/**` or `search/**` in
  this PR (match basename or type against the `--diff-filter=DR` output above)
- the PR body or commits say the file is being moved out of the monolith for cutover
- the new `layout-migrating` file is a copy of a still-present monolith type that this PR
  starts sharing

Do **not** ask to put this file in `layout/src` on this PR. Both deployables still need
it during cutover.

**Post a `[RECOMMENDED]` follow-up reminder:** the author must take an action item to
move the file from `layout-migrating` to `layout/src` once the Layout-service migration
for that surface is done and nothing outside Layout still needs the type on its
classpath.

### B. Can live in `layout/src` now

True when **all** of these hold after you searched (do not infer from the PR title):

1. **No leftover caller outside Layout's Bazel visibility.** `//layout/src/main/kotlin:layout`
   is visible only to `//layout:__subpackages__` and `//web-api:__pkg__`.
   `layout_migrating` is `//visibility:public` and is already on leftover classpaths,
   including tests and testFixtures (for example
   `backend/backend-search/src/testFixtures` and `backend-recommendations`
   component tests). A remaining reference in **any source set**
   (`src/main`, `src/test`, `src/testFixtures`, `src/componentTest`,
   `src/integrationTest`) outside `layout/**` and `web-api/**` means those
   targets cannot depend on `layout/src` — do **not** `[REQUIRED]` a move.
2. **No `layout-migrating` type that still has an outside-Layout caller** (any
   source set) depends on this file in a way that would break if it moved —
   unless those dependents can move in the same change.
3. **`layout/src` can compile it.** Imports and Bazel deps are available to
   `//layout/src/main/kotlin:layout` (or the matching test source set under `layout/src`).
   Layout already depends on `layout-migrating`; the reverse is not allowed.

Settings files that are Layout-service-only belong in `layout-settings`, not
`layout-migrating-settings`. Treat that as the same finding, naming `layout-settings` as
the destination.

**Post a `[REQUIRED]` concern.** The file (or the new logic on an existing file)
should not land in `layout-migrating`.

### C. Cannot live in `layout/src` yet

True when a search shows a remaining caller outside `layout/**` and `web-api/**`
in any source set, a shared `layout-migrating` type that cannot move, or a
Bazel/visibility cycle that `layout/src` cannot take.

**Post a `[RECOMMENDED]` audit ask.** Ask the author to audit why the file must stay
shared and to consider alternatives that keep new work in `layout/src` (extract a
Layout-only type, invert the dependency, bind a service-specific impl in the Layout
service module — see [service extraction guardrails](../service-extraction/references/guardrails.md)).

## Step 2 — How to prove placement

Do not guess. For each added type and each new public/internal API on a modified file:

```bash
rg -l --glob '*.kt' '<TypeName>|<NewMemberName>'
```

Do **not** exclude `layout/layout-migrating/**` from the search — cluster
dependents live there. Drop the file under review itself from the hit list
before classifying.

Map hits:

| Hit location                                                                                 | Meaning                                                                    |
| -------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------- |
| The file under review                                                                        | Ignore — not an external caller                                            |
| `layout/src/**` only                                                                         | Can live in `layout/src`                                                   |
| `layout/layout-migrating/**` only, and those files themselves have no outside-Layout callers | Can live in `layout/src` (move the cluster)                                |
| `web-api/**`                                                                                 | Allowed Layout visibility; does not by itself block a move to `layout/src` |
| Any other path (`backend/**`, `search/**`, `carts/**`, …), including tests and testFixtures  | Shared cutover code — not `layout/src` yet. Bucket C, never Bucket B       |

Use `rg`, not `grep -r`. Treat the caller set as a lower bound when you searched
only direct references (type or member name). Indirect callers via aliases or
delegation may exist; if that uncertainty could change the bucket, post nothing.

`layout/src` visibility is `//layout:__subpackages__` plus `//web-api`. A remaining
import outside those trees, in any source set, is a hard no for a `[REQUIRED]` move.

## Updates vs adds

**Adds** — classify the new file.

**Updates** — classify the **file after this diff**, not the historical reason it was
created:

- If the file (or the behavior this PR adds) can live in `layout/src` now — no
  remaining callers outside `layout/**` and `web-api/**` in any source set —
  that is bucket B even if the file was originally a monolith → `layout-migrating`
  migration. The cutover constraint no longer applies.
- If it must stay shared, that is bucket C. Ask whether the _new_ logic can be a
  Layout-only type in `layout/src` instead of growing the shared class.
- A one-line bugfix on a type anything outside Layout still references (production
  or test) is bucket C. Do not demand a whole-file move for the bugfix; still ask
  for the audit/alternatives note.
- Cosmetic-only edits (format, import order, comments) with no behavior or API change:
  post nothing.

## Hard rules for posting

- Placement findings on **bucket B** are **`[REQUIRED]`**. The file can live in
  `layout/src` (or `layout-settings`); landing it in `layout-migrating` is the defect.
- **Bucket A and C** findings are **`[RECOMMENDED]` / non-blocking.** They must not stop
  Faire Review from approving the PR. Do not use `[REQUIRED]` for those.
- Ground every comment in a searched caller set or a named Bazel/visibility reason.
  If you cannot name why it can or cannot move, post nothing.
- One comment per in-scope file (or one clustered comment for a file + its matching
  test that share the same bucket). Do not repeat the same placement argument on every
  hunk.
- Do not review Kotlin style, tests-as-tests, or Inspire feed behavior here.
  `kotlin-review`, `kotlin-testing`, and `inspire-feed-review` own those.

## Comment templates

### Bucket B — can live in `layout/src`

```text
[REQUIRED] This file can live in `layout/src`, not `layout-migrating`.

`<path>` is only referenced from Layout-service / `web-api` code (`<hits>`). There is
no remaining caller outside `layout/**` and `web-api/**` in any source set (including
tests and testFixtures). `layout-migrating` is the shared cutover classpath; keeping
new Layout-only types there delays extraction and ships them on the monolith for no
reason.

Move `<TypeName>` to `layout/src` (matching source set) in this PR.
```

For Layout-only settings, say `layout-settings` instead of `layout/src`.

### Bucket C — cannot move yet; audit

```text
[RECOMMENDED] Audit whether this `layout-migrating` change has to stay shared.

`<path>` cannot move to `layout/src` yet because `<named caller, test/testFixture
target, or visibility cycle>`. `layout/src` is not visible to leftover modules.
That is a cutover constraint, not a reason to grow the shared module by default.

Please confirm you looked at alternatives that keep the new work in `layout/src`
(Layout-only type, dependency inversion, service-only Guice binding) and say why they
are not viable.
```

### Bucket A — monolith migration; follow-up

```text
[RECOMMENDED] Take a follow-up to move this out of `layout-migrating` after cutover.

`<path>` is a monolith → `layout-migrating` migration, so it should stay shared on this
PR. `layout-migrating` is temporary. When this surface no longer needs a monolith
classpath copy, move the file to `layout/src` and delete the shared copy.

Please add an explicit action item (ticket or tracked follow-up) for that move.
```

End every comment that this skill informed with:

```yaml
skills_referenced:
  - layout-migrating-review
```
