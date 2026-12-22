<!-- service-extraction-config
service-root: carts
monolith-modules:
  - backend/backend-orders/backend-carts
-->

# Carts Service Extraction — Current State

> **Target state:** [`SERVICE_BOUNDARY.md`](./SERVICE_BOUNDARY.md)

This document tracks the current state of the Carts Service extraction.
It describes what lives in the service today, what still lives in the
monolith, and the known constraints that shape when remaining features can
be moved.

For what the service _should_ own long-term, see
[`SERVICE_BOUNDARY.md`](./SERVICE_BOUNDARY.md).

## Summary

_TODO: One short paragraph (3–5 sentences) on where the extraction stands.
Optimised for an agent or human loading this doc as orientation — keep it
high-level, no class/job/entity enumerations._

## What Lives in the Service Today

### Features

<!-- BEGIN auto-generated: features -->

_(none yet — populated by the `service-extraction` status route.)_

<!-- END auto-generated: features -->

### Service Infrastructure

<!-- BEGIN auto-generated: service-infrastructure -->

_(none yet — populated by the `service-extraction` status route.)_

<!-- END auto-generated: service-infrastructure -->

## The `carts-migrating` Module

`carts/carts-migrating/` holds code that **both** the backend monolith and
the extracted carts service load during the cart-summary cutover, and that
the monolith stops needing once the old cart and checkout-summary endpoints
are deprecated.

It is temporary by construction. **The end state is that this module is
deleted**, its remaining contents collapsed into `carts/`.

### What belongs in it

Verbatim from
[`.agents/skills/service-layout/references/migrating-projects.md`](../.agents/skills/service-layout/references/migrating-projects.md):

> Do not add new files to a `-migrating` (or `-migrating-api`) project unless
> the file is genuinely required by _both_ the backend monolith and the
> extracting service.

Code only one side uses belongs in that side's own module — the monolith
module or `carts/src/main/kotlin` — not here. Putting single-consumer code
here widens the shared surface and makes the module harder to delete.

The module ships only the source sets that hold something today —
`src/main/kotlin`, `src/main/resources`, and `src/test/kotlin`. Add
`src/componentTest/kotlin`, `src/testFixtures/kotlin`, or a
`carts-migrating-settings/` sub-project in the change that first needs one,
not ahead of it. Standing them up empty means `allow_empty` globs, targets
with no `deps`, and no detekt target — a shape the next author has to undo
rather than extend.

Further rules that apply to this module:

- **No entities.** Migrating projects must not define DB entities
  (`migrating-projects.md`). Carts entities stay in `carts/`.
- **No dependency on any `backend-*` module.** The dependency direction is
  monolith → `carts-migrating`, never the reverse.
- **String keys live in exactly one bundle.** The `carts_migrating` bundle
  sits on both classpaths, so a key moved here must be **deleted** from the
  monolith bundle in the same change — every locale file, not just English.
  Keeping both copies is a runtime duplicate key and fails translation CI.
- **Guice bindings shared by both runtimes** go in
  `CartsMigratingCommonModule`, which both the monolith and the carts service
  install. One-sided bindings go in that side's own module.

### How the cut-off is enforced

Access is **not** restricted by Bazel `visibility` — the main target is
`//visibility:public`, matching `layout-migrating`. It is restricted by the
cross-service dependency linter:

- `tools/dependency_linter/aspect.bzl` treats any path segment ending in
  `-migrating` as a migrating project and denies every cross-service edge by
  default.
- Each monolith consumer is grandfathered by an entry in `EXCLUSIONS` in
  `tools/dependency_linter/config.bzl`.
- **Cutting the monolith off is done by deleting that consumer's `EXCLUSIONS`
  entry.** After that, the linter fails the build on any remaining edge.
- `//carts/carts-migrating` must **not** be added to `SHARED_PROJECTS`. That
  list bypasses the linter entirely and would leave no mechanism to force the
  cleanup.
- `//carts` is in `ENFORCED_SERVICES`, so
  `bazel build --config=deplint //carts/...` polices it. A plain
  `bazel build` does not run the linter.

## What Still Lives in the Monolith

_TODO: List in-scope features (per `SERVICE_BOUNDARY.md`) that have not yet
been moved. One bullet per feature, one line each. Don't enumerate classes,
jobs, or entities — the loading agent will Explore for those. Detailed
blocker analysis and planned resolutions belong in the design doc, not here._

## Cross-Service Interactions

_TODO: List the other services and event streams this service currently
talks to, one line each, with a brief note on what for. Present-tense only —
describe what's wired up today. Forward-looking blockers belong in the design
doc._
