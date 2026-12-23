# Migrating Projects Reference

This document describes the layout and conventions for `-migrating` projects within backend
services. Migrating projects contain code being extracted from the backend monolith into a
dedicated service.

## Purpose

During service extraction, code that was previously in the monolith needs to be shared between
the monolith and the new service for a transitional period. Migrating projects hold this shared
code. Once the migration is complete and the monolith no longer depends on the code, the
migrating project can be collapsed into its parent feature project.

**Do not add new files to a `-migrating` (or `-migrating-api`) project unless the file is
genuinely required by _both_ the backend monolith and the extracting service.** Code that is only
used by one side belongs in that side's own project — either the backend module or the service
feature module — not in the shared migrating project. Putting single-consumer code in a migrating
project unnecessarily widens the shared surface and makes it harder to eventually delete the
migrating project once the extraction is complete.

## Naming Conventions

| Element       | Convention                           | Example                             |
| ------------- | ------------------------------------ | ----------------------------------- |
| Migrating     | `<service>-<feature>-migrating/`     | `catalogs-inventory-migrating/`     |
| Migrating API | `<service>-<feature>-migrating-api/` | `catalogs-inventory-migrating-api/` |
| Guice module  | `<Service><Feature>MigratingModule`  | `CatalogsInventoryMigratingModule`  |

Module class names should reflect the feature, not the migration mechanism.
Use `BrandsLoyaltyMigratingModule`, not `BrandsMigratingLoyaltyModule`.

## Directory Structure

Migrating projects are nested under their feature group:

```text
<service>/<service>-<feature>/
├── <service>-<feature>-migrating/          # shared implementations live here
│   ├── src/main/kotlin/
│   ├── src/test/kotlin/
│   ├── src/testFixtures/kotlin/
│   ├── BUILD.bazel
│   ├── <service>-<feature>-migrating-api/  # sub-project: shared contracts
│   └── <service>-<feature>-migrating-settings/  # sub-project: migration flags (rare)
```

## Sub-Project Roles

### `-migrating/` — Shared Implementations

Contains the actual service logic being migrated. Both the monolith and the new service depend
on this project.

Typical contents:

- Service implementations (e.g., `RealInventoryService`)
- Guice modules that bind implementations to interfaces
- Source checkers that determine whether to read from the monolith or the new service
- Event listeners and publishers shared between monolith and service

### `-migrating-api/` — Shared Contracts

Contains interfaces, data types, and proto-generated classes that define the contract between
the monolith and the service. This project should have minimal dependencies.

Typical contents:

- Service interfaces (e.g., `InventoryService`)
- Source checker interfaces
- Shared enums and data classes
- Proto-generated request/response types

### `-migrating-settings/` — Migration Settings

Contains feature flags and configuration settings that control the migration (e.g., traffic
shifting between monolith and service). This is relatively rare — most settings live in the
feature's main `-settings/` project.

## Dependency Direction

```text
                    ┌──────────────────────┐
                    │   migrating-api      │
                    │ (interfaces/protos)  │
                    └──────────┬───────────┘
                               │
                 ┌─────────────┴─────────────┐
                 ▼                           ▼
    ┌────────────────────┐     ┌────────────────────┐
    │     migrating      │     │    backend module   │
    │ (implementations)  │     │   (monolith side)   │
    └────────────────────┘     └────────────────────┘
                 │
                 ▼
    ┌────────────────────┐
    │   feature module   │
    │  (service side)    │
    └────────────────────┘
```

- The **`-migrating-api`** project is depended on by both the monolith and the service.
- The **`-migrating`** project is depended on by both the monolith and the service (for shared
  implementations during the transition).
- The **feature module** in the service installs the migrating module and adds service-specific
  logic (actions, endpoints, etc.).
- The **backend module** in the monolith installs the migrating module's shared components.

## Module Organization

Each migrating project defines its own Guice module. These modules are installed individually
by the consumers — never aggregated into a single umbrella module.

```kotlin
// In the service's feature module
class BrandsLoyaltyModule : KAbstractModule() {
    override fun configure() {
        install(BrandsLoyaltyMigratingModule)
        // ... service-specific bindings
    }
}

// In the backend monolith's module
class BackendBrandLoyaltyModule : KAbstractModule() {
    override fun configure() {
        install(BrandsLoyaltyMigratingModule)
        // ... monolith-specific bindings
    }
}
```

Each feature's migrating project should define a single module. Module names should reflect the
feature, not the migration mechanism: `BrandsLoyaltyMigratingModule`, not
`BrandsMigratingLoyaltyModule`.

## Persistence in Migrating Projects

Migrating projects may depend on persistence projects for entity access, but they should not
define their own entities. Entities belong in the feature's `-persistence/` project:

```text
<service>-<feature>/
├── <service>-<feature>-persistence/     # Entities live here
├── <service>-<feature>-migrating/       # Depends on persistence, contains services/logic
```

If the migrating code needs entities that span multiple features, those shared entities should
live in a dedicated shared feature's persistence project (e.g., a core brand views project),
not in a single monolithic persistence project.

## Reference Example

### `catalogs-inventory` (full feature with migrating)

```text
catalogs/catalogs-inventory/
├── catalogs-inventory-api/
├── catalogs-inventory-client/
│   └── catalogs-inventory-client-events/
├── catalogs-inventory-migrating/
│   └── catalogs-inventory-migrating-api/
├── src/main/kotlin/
└── BUILD.bazel
```
