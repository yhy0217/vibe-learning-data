---
name: shipping-migrating-refactor
description: >
  Move a single class from a backend-* module to the appropriate shipping-migrating module.
  Use when the user asks to move a class, service, or helper to shipping-migrating.
paths:
  - shipping/shipping-migrating/**
  - backend/backend-shipments/**
  - backend/backend-orders-fulfillment/**
  - shipping/src/main/**
metadata:
  id: e74694cb-9eab-40a4-8805-caee35da8836
  version: 4
  product_area: SHIPPING
---

# Move a Single Class to shipping-migrating

Move `$ARGUMENTS` from its current `backend-*` module to the appropriate `shipping-migrating` module.

## Hard Rules

- **Never modify functional implementation** of the moved class, and unless absolutely necessary any file changes at all - only move it.
- **Never introduce a dependency** from a `shipping-*` module to a `backend-*` module.
- **Preserve Kotlin package names** — files move but their `package` declaration stays the same.
- **Move all co-located private members** (constants, helpers, extension functions in the same file).
- **Delete the original file** after moving — do not leave stubs or re-exports.

## Step 1: Determine the Target Module

| Source module pattern                       | Target module                                                 |
| ------------------------------------------- | ------------------------------------------------------------- |
| `backend-*-api` (interfaces, data classes)  | `:shipping:shipping-migrating:shipping-migrating-api`         |
| `backend-*-persistence` (entities, queries) | `:shipping:shipping-migrating:shipping-migrating-persistence` |
| `backend-*` (implementations, helpers)      | `:shipping:shipping-migrating`                                |

If the class is an **interface**, it goes to the API module. If it is a **`Real*` implementation**,
it goes to the main module.

## Step 2: Move the File

1. Move the file to the target module, preserving the same package-relative path.
2. If the file contains extension functions or private helpers used by other files that are **not**
   being moved, extract them into a separate file in the target module (e.g.,
   `CarrierMatchingExtensions.kt`).

## Step 3: Adjust Visibility

When a class moves to `shipping-migrating`, its visibility may need to change — and so may
the visibility of classes that previously depended on it.

**Principle**: A class should be `internal` unless it has **post-migration** cross-module callers.
Evaluate visibility based on the final state, not the starting state — references you are removing
(e.g., old Guice bindings) don't count. In particular, `Real*` classes with interfaces should
almost always stay `internal`, because cross-module callers depend on the interface, and the
Guice binding lives in the same module (`ShippingMigratingCommonModule`).

**When migrating a file**: Also check whether any class it depends on (or that depends on it) can
now have its visibility narrowed to `internal`, and make that change.

## Step 4: Move the Test

When possible we prefer to move the class's direct test to shipping-migrating alongside it. If the test has a very large number of monolith specific dependencies however, leave the test in the monolith and skip this step. Otherwise do the following:

| Source test location             | Target test location                                              |
| -------------------------------- | ----------------------------------------------------------------- |
| `backend-*/src/test/`            | `shipping-migrating/src/test/`                                    |
| `backend-*/src/componentTest/`   | `shipping-migrating/src/componentTest/`                           |
| `backend-*/src/integrationTest/` | `shipping-migrating/src/integrationTest/` or `src/componentTest/` |

When moving tests, convert test infrastructure:

- Replace `FaireBackendTestRule` / `FaireTestRule` with `@MiskTest` + `@MiskTestModule`.
- If possible, some integration tests may be converted to simple component tests with a manually configured `@MiskTestModule`.
- Otherwise, use the `TestShippingAppModule` to set up more complex dependencies like `Transactor`.
- If you are trying to write a component test but find yourself mocking out many shipping modules, then the test should likely be an integration test instead.
- Replace JUnit 4 annotations with JUnit 5 variants
- Build a minimal module — only bind what the test actually uses.

```kotlin
// Before (JUnit 4 + FaireTestRule)
@get:Rule
val rule: FaireTestRule = FaireBackendTestRule()

// After (JUnit 5 + MiskTest) - Component test
@MiskTest(startService = false)  // or false if no service needed
class MyTest {
    @MiskTestModule
    private val module = object : InstallOnceModule() {
        override fun configure() {
            bind<MyInterface>().to<RealMyImpl>()
        }
    }
}

// After (JUnit 5 + MiskTest) - Integration test
@MiskTest(startService = true)
internal class FulfillmentPushProductsJobHandlerTest {
  @MiskTestModule
  private val module = TestShippingAppModule()
  ...
```

## Step 5: Update the Guice Binding

1. **Remove** the `bind<Interface>().to<RealImpl>()` line from the source module
   (e.g., `BackendShipmentsModule`).
2. **Add** the binding to `ShippingMigratingCommonModule` (installed by both backend and shipping):

   ```kotlin
   bind<Interface>().to<RealImpl>()
   ```

## Step 6: Update Bazel Dependencies

NEVER INTRODUCE A DEPENDENCY FROM ANY `shipping-*` MODULE TO A `backend-*` MODULE!

1. **Add** any new target or `@maven//:...` dependencies to `deps` in the target `shipping-migrating`
   module's `BUILD.bazel`. Keep `deps` sorted alphabetically.
2. **Remove** dependencies from the source module's `BUILD.bazel` that are no longer needed.
3. **Add test dependencies** as needed to the test package's `BUILD.bazel` (for example
   `@maven//:org_assertj_assertj_core`).
4. Run module health checks for **all** modified build files. Bazel-owned modules: a plain
   `bazel build`/`bazel test` does NOT run dependency-health or product-area checks. Cross-service
   dependency rules are opt-in via `bazel build --config=deplint //<module>/...`, enforced only
   for services listed in `ENFORCED_SERVICES` (`tools/dependency_linter/config.bzl`); see
   [fix-bazel](../fix-bazel/SKILL.md).

## Step 7: Compile Check

Verify the move compiles:

```bash
bazel build //shipping/shipping-migrating/... //backend/backend-shipments/...
```

## Step 8: Test Check

Verify moved or updated test classes from step 4 all pass.

Fix any errors before reporting success.
