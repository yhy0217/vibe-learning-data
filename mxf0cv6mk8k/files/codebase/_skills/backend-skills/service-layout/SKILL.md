---
name: service-layout
description: >-
  Use when deciding where a new service, feature group, or sub-project belongs in the
  Faire backend repo — including which sub-project type to use (persistence,
  persistence-references, migrating, client, settings, api) and whether existing layout
  needs restructuring. Always use this skill before `create-service-project`; layout
  decisions must come first. Trigger on: 'where should I put', 'which project owns',
  'should this be persistence or persistence-references', 'restructure service layout',
  'review project structure'.
paths:
  - .bazel/*/BUILD.bazel
  - addresses/BUILD.bazel
  - ads-server/BUILD.bazel
  - ads-server/*/BUILD.bazel
  - agent-dojo/BUILD.bazel
  - agent-dojo/*/BUILD.bazel
  - ai-bridge/BUILD.bazel
  - ai-bridge/*/BUILD.bazel
  - ai-tools/BUILD.bazel
  - ai-tools/*/BUILD.bazel
  - api-dumper/BUILD.bazel
  - api-dumper/*/BUILD.bazel
  - appdash/BUILD.bazel
  - appdash/*/BUILD.bazel
  - backend/BUILD.bazel
  - backend/*/BUILD.bazel
  - backfila/BUILD.bazel
  - backfila/*/BUILD.bazel
  - bazel/BUILD.bazel
  - bazel/*/BUILD.bazel
  - brand-mcp/BUILD.bazel
  - brand-mcp/*/BUILD.bazel
  - brands/*/BUILD.bazel
  - carts/BUILD.bazel
  - carts/*/BUILD.bazel
  - catalogs/BUILD.bazel
  - catalogs/*/BUILD.bazel
  - category-tree/BUILD.bazel
  - comms-planner/BUILD.bazel
  - comms-planner/*/BUILD.bazel
  - core/BUILD.bazel
  - core/*/BUILD.bazel
  - crdb-reverse/BUILD.bazel
  - crm/BUILD.bazel
  - crm/*/BUILD.bazel
  - delayer/BUILD.bazel
  - delayer/*/BUILD.bazel
  - detekt-rules/BUILD.bazel
  - developers/BUILD.bazel
  - docker/BUILD.bazel
  - email-sender/BUILD.bazel
  - email-sender/*/BUILD.bazel
  - es-plugins/BUILD.bazel
  - es-plugins/*/BUILD.bazel
  - events/BUILD.bazel
  - events/*/BUILD.bazel
  - experiments/BUILD.bazel
  - experiments/*/BUILD.bazel
  - external-api/BUILD.bazel
  - external-api/*/BUILD.bazel
  - facts/BUILD.bazel
  - flare-host/BUILD.bazel
  - flare-host/*/BUILD.bazel
  - inalytics/BUILD.bazel
  - inalytics/*/BUILD.bazel
  - inference/BUILD.bazel
  - inference/*/BUILD.bazel
  - infra-checker/BUILD.bazel
  - internal-tools/BUILD.bazel
  - internal-tools/*/BUILD.bazel
  - knowledge-graph/BUILD.bazel
  - knowledge-graph/*/BUILD.bazel
  - laika/BUILD.bazel
  - layout/BUILD.bazel
  - layout/*/BUILD.bazel
  - messenger/BUILD.bazel
  - messenger/*/BUILD.bazel
  - misk-core/BUILD.bazel
  - misk-core/*/BUILD.bazel
  - ml-feature-dsl/BUILD.bazel
  - ml-feature-dsl/*/BUILD.bazel
  - onboarding-proj/BUILD.bazel
  - orders/BUILD.bazel
  - payments/BUILD.bazel
  - payments/*/BUILD.bazel
  - prerelease-data-wiper/BUILD.bazel
  - prerelease-data-wiper/*/BUILD.bazel
  - prerelease-k8s-scaler/BUILD.bazel
  - protos/BUILD.bazel
  - protos/*/BUILD.bazel
  - release-tool/BUILD.bazel
  - release-tool/*/BUILD.bazel
  - retailers/BUILD.bazel
  - retailers/*/BUILD.bazel
  - risk/BUILD.bazel
  - risk/*/BUILD.bazel
  - salesforce-sync/BUILD.bazel
  - salesforce-sync/*/BUILD.bazel
  - samurai-sandman/BUILD.bazel
  - sandbox-settings-seeder/BUILD.bazel
  - scripts/*/BUILD.bazel
  - search/BUILD.bazel
  - search/*/BUILD.bazel
  - sessions/BUILD.bazel
  - sessions/*/BUILD.bazel
  - settings/BUILD.bazel
  - settings/*/BUILD.bazel
  - settings-boss/BUILD.bazel
  - settings-boss/*/BUILD.bazel
  - shipping/BUILD.bazel
  - shipping/*/BUILD.bazel
  - shop-integration/BUILD.bazel
  - shop-integration/*/BUILD.bazel
  - support/BUILD.bazel
  - switchboard/BUILD.bazel
  - switchboard/*/BUILD.bazel
  - test-tracker/BUILD.bazel
  - test-tracker/*/BUILD.bazel
  - tools/*/BUILD.bazel
  - translator/BUILD.bazel
  - translator/*/BUILD.bazel
  - web-api/BUILD.bazel
  - web-proxy/BUILD.bazel
  - web-proxy/*/BUILD.bazel
  - "**/SERVICE_BOUNDARY.md"
metadata:
  id: 4f4a2aae-b387-482f-adef-5e2657914943
  version: 8
  product_area: INFRA
---

# Service Layout

## Critical Usage Guidelines

Use this skill when:

- Deciding where service files, feature modules, or sub-projects belong
- Adding sub-projects (persistence, persistence-references, migrating, client, settings, api) to a service
- Reviewing or restructuring existing service project layouts
- Moving code between projects within a service

If the path is under nested `backend/`, look up
`backend/references/backend-package-destinations.md` (`monolith-package-routing`)
before placing new product work there.

This skill should be used even when:

- Working with small projects — layout consistency matters at every scale
- Planning to restructure later — wrong layouts create coupling that's expensive to undo
- Existing services don't follow this pattern — new work should follow the standard; consider fixing the layout if needed

## Overview

Backend services follow a consistent hierarchical project layout that provides build isolation,
clear ownership, and predictable structure. Each service is organized into **feature groups**, and
each feature group may contain several **sub-projects** with well-defined roles.

The `catalogs/` service is the canonical reference implementation of this layout.

## Service-Level Structure

```text
<service>/                                                   # Root service application
├── <service>-<feature>/                                     # Feature group
│   ├── <service>-<feature>-api/                             # Feature API contracts (optional)
│   ├── <service>-<feature>-persistence/                     # Feature persistence (optional)
│   ├── <service>-<feature>-persistence-references/          # Read-only reference projections (optional)
│   ├── <service>-<feature>-migrating/                       # Migrating from monolith (optional)
│   │   └── <service>-<feature>-migrating-api/               # Migration API contracts (optional)
│   ├── <service>-<feature>-client/                          # Feature client (optional)
│   ├── <service>-<feature>-settings/                        # Feature settings (optional)
│   ├── <service>-<feature>-<sub-feature>/                   # Related sub-feature (optional)
│   │   └── <service>-<feature>-<sub-feature>-api/           # Sub-feature API (optional)
│   └── ...
├── <service>-client/                                        # Service-level client (optional)
│   └── <service>-client-events/                             # Client event definitions (optional)
├── <service>-database/                                      # Shared database project (optional)
├── <service>-events-api/                                    # Service-level event definitions (optional)
├── <service>-settings/                                      # Service-level settings (optional)
├── <service>-testing/                                       # Shared test utilities (optional)
└── src/                                                     # Root service application source
```

### Key Rules

1. **Feature groups are direct children of the service root.** Related sub-features may nest
   under a parent feature when they belong to the same domain (e.g., `catalogs-products-taxonomy/`
   under `catalogs-products/`). Unrelated features should not be nested.
2. **Sub-projects are nested under their feature group.** Persistence, persistence-references,
   migrating, settings, api, client, and sub-feature projects all live inside their parent
   feature directory.
3. **Service-level projects are direct children of the service root.** Shared concerns like client,
   database, events-api, settings, and testing sit alongside feature groups.
4. **No umbrella/aggregator projects.** Do not create a single project that aggregates all
   migrating, persistence, or settings sub-projects. Each feature owns its own sub-projects.
5. **Every project must have `BUILD.bazel` files.** Do not create project directories
   manually. After deciding layout with this skill, invoke the `create-service-project`
   skill to scaffold the directory and BUILD.bazel files using `scripts/new_project.py`.
   Sub-project directories follow feature nesting
   (e.g., `catalogs/catalogs-products/catalogs-products-persistence`).

## Sub-Project Types

### `<feature>/` — Feature Module

The main project for a feature domain. Contains the feature's core logic, actions, services,
and Guice module. This is the entry point that the root service application depends on.

### `<feature>-api/` — API Contracts

Interfaces, data classes, and proto-generated types that define the feature's public contract.
Other features and external services may depend on this project without pulling in the
implementation.

### `<feature>-persistence/` — Persistence Layer

Hibernate entities, Yawn table definitions, query objects, and entity modules for the feature.
Only the feature's own entities belong here — shared entities belong in a shared feature's
persistence project.

### `<feature>-persistence-references/` — Read-Only Reference Projections

Lightweight read-only entities mapped to existing source-of-truth tables. Use
`-persistence-references/` when: (1) the entities are read-only with no planned mutation,
(2) the feature does not own the source table (it belongs to another service or the
monolith), and (3) the projection is used by one feature. If the feature needs to write to
the table, or if multiple features need the same projection, use a dedicated shared feature
group with `-persistence-references/` instead. See the Entity Placement Decision table
below. These models must stay read-only (for example, with `ReadOnlyEntity` protections and
no mutation behavior) and should remain separate from mutable feature persistence models.
Typical contents include `Db*Reference`, `Db*ReferenceById`, query objects, and
`*EntitiesModule`.

### `<feature>-migrating/` — Migration Code

Code being extracted from the backend monolith into the service. See the
[Migrating Projects Reference](references/migrating-projects.md) for detailed conventions.

### `<feature>-client/` — Feature Client

HTTP or gRPC client for calling this feature's endpoints from other services. May contain a
`<feature>-client-events/` sub-project for event payloads.

### `<feature>-settings/` — Feature Settings

Feature flags, experiments, and configuration settings specific to this feature.

## Naming Conventions

| Element                | Convention                                    | Example                                    |
| ---------------------- | --------------------------------------------- | ------------------------------------------ |
| Feature directory      | `<service>-<feature>/`                        | `catalogs-products/`                       |
| Persistence            | `<service>-<feature>-persistence/`            | `catalogs-products-persistence/`           |
| Persistence references | `<service>-<feature>-persistence-references/` | `backend-products-persistence-references/` |
| Settings               | `<service>-<feature>-settings/`               | `catalogs-inventory-settings/`             |
| Client                 | `<service>-<feature>-client/`                 | `catalogs-inventory-client/`               |
| API                    | `<service>-<feature>-api/`                    | `catalogs-products-api/`                   |

For migrating project naming conventions, see the
[Migrating Projects Reference](references/migrating-projects.md).

## Module Organization

Each feature defines its own Guice module in its main project directory. The root service
application has a single common module that installs feature modules individually.

```kotlin
// ✅ CORRECT — install feature modules individually
class ServiceCommonModule : KAbstractModule() {
    override fun configure() {
        install(ProductsModule)
        install(InventoryModule)
        install(ListingQualityModule)
    }
}
```

```kotlin
// ❌ WRONG — do not create an umbrella module that aggregates everything
object ServiceMigratingModule : KAbstractModule() {
    override fun configure() {
        install(ProductsMigratingModule)
        install(InventoryMigratingModule)
        install(ListingQualityMigratingModule)
    }
}
```

Umbrella modules defeat the purpose of the layout by re-coupling features at the module level.
Each feature's module should be installed directly where it's needed.

## Entity Placement Decision

| Use case                                                                  | Place it in                                                    |
| ------------------------------------------------------------------------- | -------------------------------------------------------------- |
| Mutable feature-owned DB models and write queries                         | `<feature>-persistence/`                                       |
| Read-only projection of existing table(s), light join, or reference model | `<feature>-persistence-references/`                            |
| Shared read-only projections used by many features                        | Dedicated shared feature group with `-persistence-references/` |

Do not create `-persistence-views/` unless there is an explicit repo-wide naming decision.

## Minimal Parent Projects

Some feature groups exist only as containers for their sub-projects and have no source code of
their own. These are valid — scaffold them with `scripts/new_project.py` so they have
`BUILD.bazel` files.

The `catalogs-brand-bulk-products/` project in catalogs is an example of this pattern.

## Reference Example

The `catalogs/` service is the canonical reference for this layout:

```text
catalogs/
├── catalogs-brands/
│   └── catalogs-brands-api/
├── catalogs-category-tree/
├── catalogs-client/
│   ├── catalogs-client-events/
│   └── catalogs-events-client/
├── catalogs-database/
├── catalogs-inventory/
│   ├── catalogs-inventory-api/
│   ├── catalogs-inventory-client/
│   │   └── catalogs-inventory-client-events/
│   └── catalogs-inventory-migrating/
│       └── catalogs-inventory-migrating-api/
├── catalogs-listing-quality/
│   ├── catalogs-listing-quality-api/
│   ├── catalogs-listing-quality-persistence/
│   └── catalogs-listing-quality-migrating/
│       ├── catalogs-listing-quality-migrating-api/
│       └── catalogs-listing-quality-migrating-settings/
├── catalogs-products/
│   ├── catalogs-products-api/
│   ├── catalogs-products-persistence/
│   ├── catalogs-products-bulk-migrating/
│   │   └── catalogs-products-bulk-migrating-api/
│   ├── catalogs-products-purchasability/
│   └── catalogs-products-taxonomy/
│       └── catalogs-products-taxonomy-api/
├── catalogs-product-change-history/
│   └── catalogs-product-change-history-api/
├── catalogs-testing/
└── catalogs-web-bridge/
    └── catalogs-web-bridge-migrating/
        └── catalogs-web-bridge-migrating-api/
```

The catalogs service is being consolidated into its root `catalogs/src` tree, as retailers was (SFS-70). The persistence of
category-tree, product-3d-models and brand-bulk-products, and the non-migrating settings projects (the `*-migrating-settings` projects are not), are already folded in as feature packages
(for example `category_tree/persistence/{entities,queries}` and `products/settings`) instead of separate `-persistence` sub-projects, so the tree above no longer lists
them. The other sub-projects shown are planned to fold in the same way.

### Reference Projection Examples

Canonical `-persistence-references/` examples in the backend monolith:

- `backend-brands/backend-brands-persistence-references/` with `DbBrandReference` and `DbBrandReferenceById`
- `backend-products/backend-products-persistence-references/` with `DbProductReference` and `DbProductReferenceById`

## Common Anti-Patterns

### ❌ Umbrella aggregator projects

Do not create a single project (e.g., `<service>-migrating/`) that groups all feature-level
migrating projects. This defeats build isolation — changing one feature recompiles the umbrella
and everything that depends on it.

### ❌ Flat sub-projects at the service root

Do not place sub-projects like `-migrating`, `-persistence`, or `-settings` directly under the
service root. They must be nested under their feature group:

```text
# ❌ WRONG
catalogs/
├── catalogs-inventory-migrating/      # should be under catalogs-inventory/
├── catalogs-inventory-settings/       # should be under catalogs-inventory/

# ✅ CORRECT
catalogs/
├── catalogs-inventory/
│   ├── catalogs-inventory-migrating/
│   └── catalogs-inventory-settings/
```

### ❌ Shared persistence with entities from multiple features

Each feature should own its persistence entities. Do not create a single shared persistence
project containing entities for loyalty, onboarding, payouts, etc. Split entities into
feature-specific persistence projects. Shared infrastructure entities (e.g., core brand views
used by all features) can live in a dedicated shared feature group.

### Restructuring rule: extract by ownership first

When decomposing an umbrella persistence project, split by ownership first. Do not mechanically
rename a mixed persistence project to a feature-specific name if it still contains entities from
multiple domains. Extract read-only shared projections into shared `-persistence-references/`
projects early so mutable ownership boundaries stay clear.
