# Faire Bazel BUILD.bazel Conventions

Not all existing BUILD.bazel files follow these conventions yet. Apply the "boy scout rule" —
improve what you touch — rather than rewriting files solely for conformance.

## Rule 1: Visibility — default to the narrowest scope

Default to the narrowest visibility. Only targets consumed across services should be public.

| Target type                              | Recommended visibility                                            |
| ---------------------------------------- | ----------------------------------------------------------------- |
| Service-internal libraries               | `//service:__subpackages__`                                       |
| Compiler plugins (allopen, noarg, ksp)   | `//service:__subpackages__`                                       |
| Resource filegroups                      | `//service:__subpackages__`                                       |
| Migration filegroups                     | `//service:__subpackages__`                                       |
| `-api`, `-client`, `-settings` libraries | `//visibility:public`                                             |
| `core/` packages                         | `//visibility:public`                                             |
| Proto targets                            | `//visibility:public`                                             |
| `*-migrating` packages                   | `//visibility:public` (consumed by both monolith and new service) |
| Service binaries (`java_binary`)         | `//visibility:public` (needed for deployment tooling)             |
| Test fixtures                            | `//visibility:public` or scoped to consuming test packages        |
| Integration/component test helpers       | `//service/src/integrationTest:__subpackages__`                   |

Example (`payments/src/main/resources/BUILD.bazel`):

```python
filegroup(
    name = "payments_resources",
    srcs = glob([
        "*.yaml",
        "*.xml",
    ]),
    visibility = ["//payments:__subpackages__"],
)

filegroup(
    name = "migrations",
    srcs = glob(["db/migration/**/*.sqm"]),
    visibility = ["//payments:__subpackages__"],
)
```

## Rule 2: `kt_jvm_library` for Kotlin code, `java_library` only for resource jars

- Use `kt_jvm_library` for all Kotlin source code (main, test, testFixtures).
- Use `java_library` only for resource-only jars (the `resource_strip_prefix` + `resources` pattern).
- Never use `java_library` for `.kt` source files.

`kt_jvm_library` supports compiler plugins, `associates`, and KSP — features lost with `java_library`.

## Rule 3: Prefer `java_binary` for service binaries

Use `java_binary` with `runtime_deps` pointing to the `kt_jvm_library` for service entry points
and deploy jars. Name the target `{service}_bin`.

```python
kt_jvm_library(
    name = "my_service",
    srcs = glob(["**/*.kt"]),
    ...
)

java_binary(
    name = "my_service_bin",
    main_class = "com.faire.myservice.MyServiceAppKt",
    visibility = ["//visibility:public"],
    runtime_deps = [":my_service"],
)
```

Why `java_binary` over `kt_jvm_binary`:

- For images packaged as a single deploy jar, `*_app_push_to_ecr` via `faire_service_image`
  depends on `{service}_bin_deploy.jar`, a guaranteed implicit output of `java_binary`.
  `kt_jvm_binary` also produces it (rules_kotlin wraps `native.java_binary`), but this is an
  implementation detail, not a guaranteed contract.
- Separates compilation from packaging — the binary target has no srcs, plugins, or compile-time
  deps to maintain.
- `create_executable = False` (needed for shading fat jars) is only available on `java_binary`.

### Stage runtime dependency upgrades with service images

The shared Maven pins are the normal source of truth for JVM dependency versions. Use
`faire_service_image(runtime_jar_replacements = ...)` only as an explicit, temporary opt-in for
a staged runtime dependency upgrade. Do not use it to maintain service-specific versions.

The override swaps jars on the packaged image's runtime classpath. It does not change the
service's Java or Kotlin compile dependencies or the build-time code generator. Validate the
replacement with the image's linkage test and runtime checks for the dependency being upgraded.
Once the fleet converges on the upgraded version, move the version into the shared pins and
remove the service overrides.

## Rule 4: BUILD file placement — co-locate with source directories

Place a BUILD file in each source directory, not at the project root. Each source set
(`src/main/kotlin/`, `src/main/resources/`, etc.) gets its own BUILD file.

```text
my-service/
├── BUILD.bazel                          # sqldelight_codegen, compiler plugins (cross-directory concerns only)
├── src/main/kotlin/BUILD.bazel          # kt_jvm_library
├── src/main/resources/BUILD.bazel       # filegroups (resources, migrations)
├── src/main/sqldelight/BUILD.bazel      # filegroup (sqldelight queries)
├── src/test/kotlin/.../BUILD.bazel      # kt_jvm_test_faire (per-package)
└── src/testFixtures/kotlin/BUILD.bazel  # kt_jvm_library (testonly)
```

The top-level `BUILD.bazel` is only for cross-directory targets like `sqldelight_codegen` (which
consumes both `src/main/sqldelight/` queries and `src/main/resources/db/migration/` files).

Why co-locate:

- Globs stay simple and relative: `glob(["*.yaml", "*.xml"])` instead of
  `glob(["src/main/resources/*.yaml", "src/main/resources/*.xml"])`.
- `resource_strip_prefix` and glob paths don't redundantly encode the same directory.
- Follows Bazel's "packages are directories" idiom — each directory owns its own build definition.
- Scales naturally as the service grows.

## Rule 5: Glob usage restrictions

Globs are only allowed in `srcs` of source and filegroup targets. Never use globs in `deps`,
`runtime_deps`, `exports`, `visibility`, `resources`, or other attributes.

| Pattern                                | Allowed in                                | Notes                                      |
| -------------------------------------- | ----------------------------------------- | ------------------------------------------ |
| `glob(["**/*.kt"])`                    | `srcs` of `kt_jvm_library` / test targets | Test source restrictions below still apply |
| `glob(["*.kt"])`, `glob(["*Test.kt"])` | `srcs` of test targets                    | Preferred package-local source matching    |
| `glob(["*.yaml", "*.xml"])`            | `srcs` of resource `filegroup`            | Prefer narrow globs                        |
| `glob(["db/migration/**/*.sqm"])`      | `srcs` of migration filegroups            | Migrations only                            |
| `glob(["**/*.sq"])`                    | `srcs` of sqldelight filegroups           | SqlDelight queries                         |

Prefer narrow resource globs (e.g. `glob(["*.yaml", "*.xml"])`) over `glob(["**/*"])` to avoid
accidentally bundling migrations or other files into the general resource filegroup. Use
`glob(["**/*"])` only when the file types are too varied to enumerate concisely.

Every Kotlin source under `src/componentTest/` and `src/integrationTest/` must live in its own
Bazel package. Use `glob(["*.kt"])`, `glob(["*Test.kt"])`, or explicit package-local filenames, and
add a `BUILD.bazel` in each source directory rather than reaching into subdirectories with
`glob(["**/*.kt"])`, a parent-package glob such as `glob(["src/integrationTest/**/*.kt"])`, or a
`filegroup` of nested sources. Adding that `BUILD.bazel` immediately carves the nested files out of
the parent package: `glob(["**/*.kt"])` and parent-tree globs stop matching them, and an explicit
parent `srcs` list that still names those paths points at files that are no longer in the package.
Every remaining test that imported the extracted helpers must list the new target in `deps` (not
`exports`). Tests that need `internal`-visibility helpers must retarget `associates` to the new
public test or `testonly` library (see Rule 10). Existing violations are listed in
`bazel/checks/test_source_granularity_exclusions.txt` and must be removed as those directories are
split; do not add new labels.

**Detekt aggregates**: the backend type-resolution aggregates under `//backend/bazel` are derived
from `*_detekt_test` packages by the `@detekt_aggregates` repository rule, so adding, deleting, or
moving a package needs no generated file. The aggregate targets are checked only in the backend CI
pipeline, so a passing module-level detekt build proves nothing about them.

**Empty glob gotcha**: Bazel errors when a glob pattern matches zero files. Make sure every
pattern in a glob actually matches at least one file on disk.

The main `kt_jvm_library` should reference resource filegroups by label, not glob directly:

```python
# In src/main/resources/BUILD.bazel — narrow glob in the filegroup
filegroup(
    name = "my_resources",
    srcs = glob([
        "*.yaml",
        "*.xml",
    ]),
    visibility = ["//my-service:__subpackages__"],
)

# In src/main/kotlin/BUILD.bazel — reference by label, don't glob
kt_jvm_library(
    name = "my_service",
    srcs = glob(["**/*.kt"]),
    resource_strip_prefix = "my-service/src/main/resources",
    resources = ["//my-service/src/main/resources:my_resources"],
    ...
)
```

For resource-only jars (no Kotlin sources), use `java_library` with `resource_strip_prefix`:

```python
java_library(
    name = "my_resources_lib",
    resource_strip_prefix = "my-service/src/main/resources",
    resources = ["//my-service/src/main/resources:my_resources"],
    visibility = ["//my-service:__subpackages__"],
)
```

## Rule 6: Migration filegroups — always separate

Database migration files (`*.sqm`) must be in their own `filegroup`, separate from general
resources. The resource filegroup should use a narrow glob that excludes migration files.

The main `kt_jvm_library` must reference **both** filegroups so that configs and migrations are
on the runtime classpath (Flyway needs `db/migration/` to run schema migrations):

```python
# In src/main/resources/BUILD.bazel
filegroup(
    name = "my_service_resources",
    srcs = glob([
        "*.yaml",
        "*.xml",
    ]),
    visibility = ["//my-service:__subpackages__"],
)

filegroup(
    name = "migrations",
    srcs = glob(["db/migration/**/*.sqm"]),
    visibility = ["//my-service:__subpackages__"],
)

# In src/main/kotlin/BUILD.bazel
kt_jvm_library(
    name = "my_service",
    srcs = glob(["**/*.kt"]),
    resource_strip_prefix = "my-service/src/main/resources",
    resources = [
        "//my-service/src/main/resources:my_service_resources",
        "//my-service/src/main/resources:migrations",
    ],
    ...
)
```

Tests that depend on the main library (via `associates` or `deps`) get migrations transitively —
no need to reference the migrations filegroup directly.

Why separate: migrations are also consumed by `sqldelight_codegen` as code generation input. A
combined filegroup would either bundle migrations into the resource jar or expose non-migration
files to sqldelight.

## Rule 7: Dependencies must be sorted alphabetically

Within each attribute (`deps`, `runtime_deps`, `exports`, `plugins`, etc.), sort entries
alphabetically. In long lists, group by category (internal targets, then maven targets) with each
group sorted.

This prevents merge conflicts and makes duplicates easy to spot.

## Rule 7.5: Never depend on raw `*-settings` definitions/values from service `src/main`

For `src/main` JVM targets, do not depend directly on settings definition or settings values
targets (for example `//foo-settings/src/main/kotlin:foo_settings` or
`//foo-settings/src/settingsValues/kotlin:foo_settings_values`). Use the generated runtime
companion instead: `//foo-settings:foo_settings_runtime`.

Why:

- Mixed direct settings deps break `//bazel/checks:verify_settings_values_dependencies`.
- Runtime companions re-export setting definitions only. Values stay off the companion
  classpath so tests and libraries do not pick up FSL configuration jars.

Bad:

```python
kt_jvm_library(
    name = "my_service",
    deps = [
        "//my-service/my-service-settings/src/main/kotlin:my_service_settings",
        "//my-service/my-service-settings/src/settingsValues/kotlin:my_service_settings_values",
    ],
)
```

Good:

```python
kt_jvm_library(
    name = "my_service",
    deps = [
        "//my-service/my-service-settings:my_service_settings_runtime",
    ],
)
```

If the `*_settings_runtime` label does not exist yet, add `settings_runtime_library(...)` (or
`settings_runtime_companion(...)` where applicable) in the settings package before wiring the
service.

## Rule 7.6: Settings values visibility is FSL-only

`*_settings_values` libraries (`src/settingsValues`) are FSL configuration, not a runtime API.
Do not set `visibility = ["//visibility:public"]`. Limit visibility to the settings package
that owns the `settings_fsl_generator` (typically `//foo/foo-settings:__subpackages__`).

Service `src/main` and test targets must not depend on settings values. `*_settings_runtime`
companions export definitions only; they must not list values in `runtime_deps`. Tests read
TEST-environment defaults from setting definitions; FSL generation is the only supported
consumer of values jars.

Enforced by `//bazel/checks:verify_settings_values_visibility`. Existing extra consumers are
listed in `bazel/checks/settings_values_visibility_exclusions.txt` and must not grow.

## Rule 8: Target naming conventions

| Target type         | Naming convention                      | Example                        |
| ------------------- | -------------------------------------- | ------------------------------ |
| Library             | snake_case of module directory         | `payments`, `core_inject`      |
| Binary              | `{service}_bin`                        | `search_bin`, `ads_server_bin` |
| Unit tests          | `{module}_unit_test`                   | `payments_unit_test`           |
| Integration tests   | `{module}_integration_test`            | `payments_integration_test`    |
| Component tests     | `{module}_component_test`              | `payments_component_test`      |
| Test fixtures       | same as module, with `testonly = True` | `payments_client` (testonly)   |
| Migration filegroup | `migrations`                           | `migrations`                   |
| Resource filegroup  | `{service}_resources`                  | `payments_resources`           |

## Rule 9: Kotlin test files and Bazel test targets

### Kotlin source file naming

- If a file contains **only** abstract classes (or otherwise no concrete test classes), its name
  must end with `TestBase.kt` (not `Test.kt`).
- Files that contain **concrete, discoverable test classes** must end with `Test.kt`.
- Two different `*Test.kt` files must **not** share implementation code. Move shared helpers,
  base setup, and fixtures into `src/testFixtures/` (a `testonly` `kt_jvm_library`) instead.

### CI coverage and discoverable tests

Each `*Test.kt` file must be covered by **exactly one** Bazel test target so CI enforcement can
find it. If a target lists a `*Test.kt` file but the macro cannot resolve a testable class in that
file, the test run fails.

Macros live in [`bazel/test/kt_jvm_test_faire.bzl`](../bazel/test/kt_jvm_test_faire.bzl). Load them
with `load("//bazel/test:kt_jvm_test_faire.bzl", ...)`.

| Use case          | Macro                         | Typical source tree    | Default `size` | Default `timeout` |
| ----------------- | ----------------------------- | ---------------------- | -------------- | ----------------- |
| Unit tests        | `kt_jvm_unit_test_faire`      | `src/test/`            | `small`        | `short`           |
| Component tests   | `kt_jvm_component_test_faire` | `src/componentTest/`   | `medium`       | `moderate`        |
| Integration tests | `kt_jvm_test_faire`           | `src/integrationTest/` | `large`        | `moderate`        |

There is no separate `kt_jvm_integration_test_faire` symbol: integration tests use
`kt_jvm_test_faire` with the defaults in the table above. Prefer
`kt_jvm_unit_test_faire` and `kt_jvm_component_test_faire` for unit and component source sets so
those defaults apply automatically.

### Service-specific Bazel customizations

Check your service's `bazel/` (or other local Bazel package) for wrappers or overrides. If the
repo root macros are customized for that service, **prefer the service-local definitions** when
writing BUILD files in that service. When you need to change behavior, keep service-specific logic
under the service's Bazel files so the shared `//bazel/test/` definitions stay generic.

### Backend detekt macros: shared core, optional module wrappers

For `backend/**`, prefer **one shared detekt macro implementation** (for example,
`//backend:detekt.bzl`) and keep behavior centralized there.

Do **not** create bespoke detekt macro logic for every `backend-*` module by default. Instead:

- Keep module-specific values in thin wrappers only when useful (main `kt_jvm_library` label,
  baseline label, default test classpath constants).
- Use shared backend macros directly in module BUILD files when there are only a few callsites.
- Add a thin module wrapper when the module has many per-package detekt targets and repeated
  defaults would otherwise create noisy duplication.

Even with a shared backend macro, expect some package-level detekt test targets to pass explicit
extra `classpath_targets` when a package needs additional test fixtures or local deps.

### One target per `*Test.kt` file (avoid double runs)

By default, `kt_jvm_component_test_faire` and `kt_jvm_test_faire` can use `auto_expand` to match
`*Test.kt` files in a package and create **one target per test class**. A given `*Test.kt` must
appear in **only one** test target's effective `srcs`.

If you add a dedicated `kt_jvm_test_faire` (or other test rule) for a specific file, **exclude** that
file from any broader `kt_jvm_component_test_faire` / `kt_jvm_test_faire` glob (for example via the
macro's `exclude` argument). Otherwise the same tests run twice.

If your Test.kt has more than one concrete test classes, use a dedicated
`kt_jvm_test_faire` with multiple `--select-class=` to explicitly list them.

### Size and timeout defaults

You may override `size` / `timeout` when truly necessary, but **refactoring or splitting tests** is
usually better than raising limits.

Bazel's `size` attribute implies a default timeout, but `size` and `timeout` can be set
independently — `size` also affects local resource estimation and sandboxing, not just the
timeout. Faire's macros set both explicitly rather than relying on `size`'s implied timeout:

| Size   | Bazel's implied timeout | Faire default for                                                                                   |
| ------ | ----------------------- | --------------------------------------------------------------------------------------------------- |
| small  | 1 min                   | Unit tests (`kt_jvm_unit_test_faire`)                                                               |
| medium | 5 min                   | Component tests (`kt_jvm_component_test_faire`)                                                     |
| large  | 15 min                  | Integration tests (`kt_jvm_test_faire`, with `timeout` explicitly overridden to `moderate` / 5 min) |

```python
load("//bazel/test:kt_jvm_test_faire.bzl", "kt_jvm_unit_test_faire")

kt_jvm_unit_test_faire(
    name = "my_module_unit_test",
    ...
)
```

Use `srcs = glob(["*Test.kt"])` for `kt_jvm_unit_test_faire` and `kt_jvm_component_test_faire` when
you are not relying solely on macro defaults. Specifying it explicitly keeps BUILD files
self-documenting and consistent.

## Rule 10: Use `associates` for `internal` access in tests

Test targets must use `associates` (not just `deps`) to access `internal`-visibility Kotlin
declarations from the main source set:

```python
kt_jvm_unit_test_faire(
    name = "my_module_unit_test",
    associates = ["//path/to/main:my_module"],  # grants internal access
    deps = [
        # other test-only deps here
    ],
)
```

Test fixtures (`testFixtures`) should similarly use `associates` for the module they provide
fixtures for.

Each `kt_jvm_library` is its own Kotlin module. `associates` tells the compiler two targets share
a module, granting `internal` access. Without it, you get "cannot access: it is internal" errors.

When associating another test target for shared `internal` helpers, use the **public** test name
(e.g. `:foo_test`), never `:_foo_test_impl` / `:_foo_test_inner` / other `no-ide` plumbing.
Those labels are hidden from IntelliJ and fail
`//bazel/checks:verify_no_ide_classpath_dependencies`. The public target forwards
`JavaInfo`/`KtJvmInfo`. Better still: extract shared helpers into a `testonly`
`kt_jvm_library` and associate that.

## Rule 11: `testonly = True` for test-scoped libraries

Any `kt_jvm_library` that exists solely to support tests (test fixtures, test utilities) must
declare `testonly = True`:

```python
kt_jvm_library(
    name = "payments_client",
    testonly = True,
    srcs = glob(["**/*.kt"]),
    associates = ["//payments/payments-client/src/main/kotlin:payments_client"],
    visibility = ["//visibility:public"],
    deps = [...],
)
```

Bazel's `testonly` flag propagates transitively — a non-test target cannot depend on a `testonly`
target, preventing accidental inclusion of test code in production binaries.

## Rule 12: ABI jars — when a target needs an opt-out tag

`//bazel:kotlin_toolchain` compiles against **ABI jars**: a dependency's compile jar is stripped
down to its public surface, so a downstream target only recompiles when that surface changes. Most
targets need nothing. Three situations need attention, and in each the error surfaces somewhere
other than the target that needs the fix — so match on the symptom.

### Symptom: `unresolved reference` on Yawn-generated table defs

```text
error: unresolved reference 'eventOccurredAt'.
    if (createdAfter != null) addGe(securityLogs.eventOccurredAt, createdAfter)
```

Yawn's KSP processor reads entity base classes off the compile classpath. If the base class arrives
as an ABI jar, the generated def comes back missing its properties. Tag the module that **declares
the `@MappedSuperclass` base**, not the module that failed to compile:

```python
kt_jvm_library_with_faire_plugins(
    name = "sessions_security_logs_migrating_persistence",
    srcs = glob(["**/*.kt"]),
    tags = ["kt_abi_plugin_incompatible"],
    ...
)
```

Adding a new `@MappedSuperclass` entity base in an untagged module reproduces this.

### Symptom: `it is internal` from an `associates` target

```text
error: cannot access 'fun ProductOption.getNonSizeVariationNamesAndValues(): Map<String, String>':
it is internal in file.
```

ABI jars narrow Kotlin friend paths to each associate's **direct class jar**. An `associates` entry
pointing at a srcs-less aggregate (`srcs = []`, `exports` only) or at a target that merely re-exports
the code no longer grants `internal` access. Prefer repointing the associate at the target that
actually owns the source (see Rule 10). Only when repointing would change a target's Kotlin module
name — and other targets associate with it — fall back to
`tags = ["kt_remove_private_classes_in_abi_plugin_incompatible"]`.

### Symptom: `MISSING_METHOD` on an `$inlined$sam$i$` class in a `*_linkage_test`

```text
MISSING_METHOD com/faire/misk/backfila/PrepareBackfillAction$inlined$sam$i$java_util_function_Function$0
  .<init>(Lkotlin/jvm/functions/Function1;)V
```

A public `inline` function whose body SAM-converts a lambda to a Java functional interface (e.g.
`map.computeIfAbsent { ... }`, `future.whenComplete { ... }`) makes every caller that inlines it
synthesize a wrapper class. Inlining through another module's ABI jar can emit a wrapper whose
constructor doesn't match the call site: it compiles clean and throws `NoSuchMethodError` at
runtime. Every `faire_service_image` generates an `<image>_linkage_test` that reports this before
deploy. Fix it in the module that **owns the public inline function** by moving the SAM conversion
into a non-inline `@PublishedApi internal` helper (see `LoggingMdc.populateOperationIds`).

## Rule 13: Strict Kotlin deps

The Kotlin toolchain fails compilation when a target uses a class from a dep that only reaches it
transitively. The error names the missing deps and prints a `buildozer 'add deps ...'` command; add
those deps to the target.

`strict_kotlin_deps` (`"off"`, `"warn"` or `"error"`) on the Faire macros, or a
`kt_strict_kotlin_deps=<level>` tag on a plain `kt_jvm_library`, overrides the toolchain level for one
target through a Faire `rules_kotlin` patch. Do not lower a target's level to avoid adding deps.
