---
name: create-service-project
description: >-
  Use when creating a new service project or sub-project in the Faire backend repo from scratch,
  including requests like "create a new service project", "add a subproject", "new persistence
  project", "new settings project", or "scaffold a project". This skill handles the complete
  end-to-end creation workflow — use it instead of service-layout alone when you need to actually
  create files, not just decide placement. New projects are Bazel-only; use add-bazel-build-files
  when an existing project only needs additional BUILD.bazel files beyond the scaffold.
paths:
  - scripts/new_project.py
  - tools/intellij/.managed.bazelproject
metadata:
  id: 5a044e33-7bcb-476c-9649-b8df22f5daf9
  version: 7
  product_area: INFRA
---

# Create Service Project

This skill coordinates placement, scaffolding, extension, and validation — delegating each
phase to the appropriate focused skill.

## When This Skill Activates

Use this skill when the task is to create a new project, feature project, or sub-project under a service. Examples:

- Create a new service project
- Add a persistence, persistence-references, migrating, client, settings, or api sub-project
- Scaffold a project for a new feature
- Create a settings-only project

If the user only asks where code should live, use [service-layout](../service-layout/SKILL.md). If the project already exists and only lacks
BUILD.bazel files, use [add-bazel-build-files](../add-bazel-build-files/SKILL.md).

## Mandatory Workflow

### Phase 1: Decide placement with `service-layout`

Before creating files, determine:

1. The owning service and feature group.
2. The sub-project type (`api`, `persistence`, `persistence-references`, `migrating`, `client`, `settings`, or feature module).
3. The final directory name and Bazel package path.
4. Whether an API subproject should be created or suppressed.

Create specific functional sub-projects (`api`, `persistence`, `client`, `settings`) rather than generic container
projects. Place sub-projects under their feature group directory unless `service-layout` specifically recommends
service-level placement for cross-cutting concerns like shared authentication or logging.

### Phase 2: Scaffold with `new_project.py`

Run `scripts/new_project.py` from the repository root. The script creates source directories and minimal Bazel
`BUILD.bazel` stubs (`kt_jvm_library_with_faire_plugins` + stdlib + `product_area_default = "TODO"`). Non-API
libraries use service-root visibility (`//{first-path-segment}:__subpackages__`).

Path shape selects the mode:

- **Service** (top-level path): no `-api` by default; registers in `tools/intellij/.managed.bazelproject`.
- **Project** (nested path): creates a sibling `-api` by default; does not widen managed.bazelproject.
- **Settings** (`--only_settings`): generators + `settingsValues` + root `ALL_SETTINGS_FSL_TARGETS` registration.

Use `--with_api` / `--no_api` to override the default. New projects are Bazel-only.

```bash
# New top-level service (no -api)
./scripts/new_project.py my-new-service

# New feature project under an existing service (base + -api)
./scripts/new_project.py catalogs/catalogs-widgets

# Nested library without -api
./scripts/new_project.py catalogs/catalogs-widgets --no_api

# Settings-only project
./scripts/new_project.py catalogs/catalogs-widgets-settings --only_settings
```

After the script runs:

1. Create at least one placeholder Kotlin file (for example a package-declaration-only `.kt`
   file) so the Bazel glob is non-empty. Example:

   ```bash
   echo "package com.faire.${module}" > src/main/kotlin/com/faire/${module}/Placeholder.kt
   ```

   Remove or replace this file once real sources are added.

2. Replace `product_area_default = "TODO"` with the correct product area. Look up valid
   values in `protos/src/main/proto/faire/logging/core/product_area.proto`.
   Choose the entry matching the owning team. If uncertain, ask the user before proceeding —
   an incorrect product_area is harder to fix after the fact than a brief clarification.
3. Add project-specific Bazel deps only if you know the required dependencies from the
   user's request or from reading existing sibling projects. If uncertain, leave the stub
   deps from `new_project.py` and note in your response that deps should be added once
   sources are written. Keep deps sorted alphabetically.
4. Add testFixtures / detekt BUILD files only when you have real fixture or lint wiring to add.

### Phase 3: Extend BUILD files as needed

Use [add-bazel-build-files](../add-bazel-build-files/SKILL.md) when the scaffold is insufficient (extra source sets, proto stubs, Yawn KSP, richer
deps). Read the new source files before writing additional Bazel rules.

### Phase 4: Validate with Bazel

1. Use `run-bazel` to build or test the new Bazel target(s).
2. If Bazel validation fails because of BUILD deps, proto rules, KSP setup, visibility, or version mismatches, use
   [fix-bazel](../fix-bazel/SKILL.md) for the repair step.

Prefer targeted validation over broad repo-wide commands.

## Completion Checklist

- [ ] Placement and naming were chosen using `service-layout` rules.
- [ ] `scripts/new_project.py` created source dirs and Bazel BUILD stubs.
- [ ] `product_area_default` TODO was replaced.
- [ ] Kotlin sources were added before Bazel sync/build.
- [ ] Bazel validation passed or the remaining failure was handed to [fix-bazel](../fix-bazel/SKILL.md).
