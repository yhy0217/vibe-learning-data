# Agent guidance for the catalogs service

The folder layout of the root package, the feature folders, and the service-wide coding rules are in
`src/main/kotlin/com/faire/catalogs/AGENTS.md`.

## Where code lives

`catalogs/` is the root module (`catalogs/src`, the deployable app and its wiring) plus the `catalogs-*`
subprojects that hold the domain code. Each subproject is its own Bazel module with its own source sets:

- `catalogs-<feature>` holds the feature's services, endpoints, and jobs, and `catalogs-<feature>-persistence`
  holds its entities and queries.
- `catalogs-<feature>-api`, `-client`, and `-client-events` hold what other services may depend on.
- `catalogs-<feature>-migrating` holds code shared with the backend monolith during extraction.
- `catalogs-<feature>-settings` holds that feature's setting definitions.

New product code goes in the subproject that owns the feature, not in the root module. Several subprojects
share the `com.faire.catalogs` package root, so the same top-level folder name can exist in more than one
module; check the Bazel target before moving or importing.

## Folder layout adoption

New and moved root-module code follows the layered layout in `src/main/kotlin/com/faire/catalogs/AGENTS.md`. The
subprojects have not been reorganized into it yet. When you add code to a subproject, prefer the same folder
names (`endpoint/`, `persistence/{entities,queries,cache}/`, `backfill/`, `jobs/handlers/`, `events/`,
`service/`, `task/`) for new files, but do not move existing files in an unrelated change.

## Detekt and Bazel

- Every `BUILD.bazel` calls `catalogs_detekt_main` or `catalogs_detekt_test` from `//catalogs:detekt.bzl`. The
  `organize-folders` skill (`.agents/skills/organize-folders/SKILL.md` from the repo root) has the detekt-target check
  to run after adding or moving a `BUILD.bazel`.
- Prefer one `BUILD.bazel` per folder that owns its own target, and keep target visibility at
  `//catalogs:__subpackages__` unless another service needs it.
