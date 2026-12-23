---
name: remove-backfill
description: Remove a backfill class, its tests, and Guice registration. Use when the user asks to remove or clean up a backfill.
paths:
  - "**/*Backfill.kt"
  - "**/*BackfillTest.kt"
  - "**/Backfill*.kt"
metadata:
  id: 0cc4c9aa-3ca2-4bc5-b542-722ec0896693
  version: 3
  product_area: INFRA
---

Remove the backfill `$ARGUMENTS`:

1. Locate the backfill source file and test file
2. Find all Guice modules where the backfill is registered
3. Delete the source and test files
4. Remove the `install(...)` registration and its import from each module
5. Grep for any remaining references to `$ARGUMENTS` and remove them
6. Run `bazel build //<affected-module>/...` and the affected test targets to verify (see
   `run-bazel`), plus the type-resolution detekt targets (see `fix-detekt`)
