---
name: monolith-package-routing
description: >
  Route leftover backend/backend-* product work to its destination service. Use when
  adding, moving, or reviewing leftover monolith packages.
paths:
  - backend/backend-*/**
metadata:
  id: ff955bfb-16db-4ef7-aa2f-aff8dee87b7f
  version: 8
  product_area: SERVICE_EXTRACTION
file_review_triggers:
  - "backend/backend-*/**"
scope_filter:
  paths:
    - "backend/backend-*/**"
---

# Monolith package routing

Nested `backend/` is the Orders service. Most `backend-*` packages under it are leftover
occupancy, not Orders ownership.

Do not add new product work to leftover packages when it can land in the destination
service. Bugfixes in leftover code are allowed. Do not grow leftover product surface. Moving monolith-only framework, helper, or test code into a `library`-destination package (for example, out of `core` when only the monolith uses it) is allowed.

The destination list is the source of truth:
`backend/references/backend-package-destinations.md`.
Do not copy it. Do not edit it from this skill.

Policy also lives in `backend/SERVICE_EXTRACTION.md`. Desired Orders ownership lives in
`backend/SERVICE_BOUNDARY.md`.

## When to use

- Adding or moving product code under `backend/backend-*`
- Choosing where leftover monolith work should live
- Creating an endpoint or RPC whose project is a leftover `backend-*` package
- Faire Review of PRs that touch leftover packages

## Lookup

1. Take the parent package (`backend-brand-referrals`, not a nested `*-api` /
   `*-persistence` / `*-settings` child).
2. Read that row's Destination column in the package map.
3. Nested `*-api` / `*-persistence` / `*-settings` follow the parent.

Use the list as it is. Do not guess a new owner.

## What each destination means

The Destination column in the package map is one of:

- **`orders (stay)`** — this package is Orders-owned. Keep new work in nested
  `backend/`. Confirm in `backend/SERVICE_BOUNDARY.md`.
- **`host (stay)`** — this package stays in nested `backend/` as host infrastructure of
  the Orders service, not leftover product code to extract. Keep new work there.
- **An existing service name** (brands, shipping, layout, salesforce-sync, and so on) —
  put **new product work** in that service. Read that service's `SERVICE_BOUNDARY.md`.
- **`library`** — helper, framework, or test code. Not a product-feature home. Read the
  notes on that row.
- **`follows entities`** — the module is not a service. Types and queries leave with
  their owning entities. Read the notes on that row for the owner mapping. Do not grow
  this leftover module as a home.
- **Anything else** — including `tbd`, `delete`, a destination ending in `(new)`, a
  missing row, or any value this skill does not list. Stop. Ask. Do not invent an owner.

A small bugfix must not turn into a migration of the whole leftover package.

## Monolith-served Jersey routes

A Jersey `*HomeResource` implementation (or another Jersey route only the monolith serves
and binds) stays in its leftover package next to its binding, such as `HomeResourceModule` in
`backend-home`, even when the destination names a service. Do not put it in a `*-migrating`
module or the destination service's tree: that adds Jersey to the destination service's
classpath without serving the route there. Moving these routes to their destination
requires porting the route definitions to misk, which has no design yet. Stop and ask
before attempting it.

## Authoring

After lookup:

1. Stay (`orders (stay)` or `host (stay)`) → implement in nested `backend/`.
2. Named existing service → put new product work in that service tree, not the leftover
   package, except monolith-served Jersey routes (see "Monolith-served Jersey routes").
3. `library` → read the row notes. Do not add a product feature.
4. `follows entities` → put new types and queries with the owning entity. Read the row
   notes for the owner. Do not add them to this leftover module. If the notes do not
   name an owner, stop and ask.
5. Anything else → stop and ask. Do not invent a home.

## Faire Review

Leftover-routing findings are always **`[RECOMMENDED]` / non-blocking**. They must not
stop Faire Review from approving the PR.

Do not use `[REQUIRED]`, "Required Changes", `BLOCKING:`, or similar for this skill.

**Skip the whole leftover-routing review** (post no comments) when the PR is a bug
ticket. Faire Review has no ticket-type frontmatter filter; use the existing PR
classification already on the PR:

- GitHub labels `type: bug`, `type:bug`, or `bugfix`
- Linked Jira or Linear issue type Bug

If any of those is present, stop. Do not infer a feature PR just because leftover
files changed.

Comment only when the PR is not a bug ticket and it adds **new product work** to a
leftover package whose map row names an existing destination service, or is
`follows entities`, and the work is not a monolith-served Jersey route.

Do not comment on:

- packages marked `orders (stay)` or `host (stay)`
- leftover code changes on a bug ticket, or leftover bugfixes on any PR
- monolith-served Jersey routes such as new `*HomeResource` implementations in
  `backend-home` (see "Monolith-served Jersey routes")
- `tbd`, `delete`, destinations ending in `(new)`, or any other case with no existing
  service and no owning-entity rule to send the work to

When commenting on a named destination service, name it and point at that service's
`SERVICE_BOUNDARY.md`.

```text
[RECOMMENDED] New product work in leftover `backend-brand-referrals` should land in
brands, not grow this leftover package. See brands/SERVICE_BOUNDARY.md and
backend/references/backend-package-destinations.md.
```

When commenting on `follows entities`, say types and queries should leave with their
owning entities. Cite the row notes in the package map. Do not invent an owner.

```text
[RECOMMENDED] New product work in leftover `backend-persistence` should leave with
the owning entities (see the row notes), not grow this leftover package. See
backend/references/backend-package-destinations.md.
```

Sanity checks:

- `backend-orders-invoices` → stay; no leftover-routing comment
- `backend-brand-referrals` → brands; recommended comment
- `backend-persistence` → follows entities; recommended comment
- `backend-brand-promos` → tbd; no leftover-routing comment
- PR labeled `type: bug` or linked Bug ticket → no leftover-routing comment
- New `Real*HomeResource` in `backend-home` → stays; no leftover-routing comment

## Not in this skill

- Rewriting destination rows
- Teaching how to migrate leftover packages
- Occupancy inversion in other services' `SERVICE_BOUNDARY.md`
