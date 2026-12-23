---
name: add-bazel-build-files
description: >
  Use when an existing service project or module needs BUILD.bazel files created from scratch.
  Do NOT use when BUILD.bazel files already exist and builds are failing — use fix-bazel (`.agents/skills/fix-bazel/SKILL.md`) instead.
  Do NOT use to decide project placement or scaffold a new project — use service-layout and
  create-service-project for that. Handles requests like "add Bazel build files", "create
  BUILD.bazel", "set up Bazel targets", "onboard this project to Bazel", or the Bazel step of
  create-service-project.
paths:
  - "**"
metadata:
  id: c2001316-6470-46f7-ae80-1464e50bd826
  version: 9
  product_area: CI_CD
---

## Constraints

- Read files and look up target names with the Read, Grep and Glob tools. Use Bash only for
  `bazel build` and `trunk fmt`.
- Only create or edit BUILD.bazel files and `tools/intellij/.managed.bazelproject`. Do not modify
  `.kt` or `.java` sources: this skill wires existing code into Bazel, and a source change would
  hide whether the BUILD files are right.

# Add Bazel Build Files

## Project Scope

Use this skill after the project directory already exists. For new projects, `create-service-project` owns the overall
workflow and hands off here for the Bazel step once the project directory is in place.

See `references/repo-config.md` for the directory layout used in this repo.

Follow `styleguide/bazel.md` for BUILD.bazel conventions such as visibility, rule selection, naming, glob usage, and
dependency sorting. This skill owns the onboarding workflow and templates; the styleguide owns convention details.

Use Glob to discover modules and to check whether a BUILD.bazel exists.

---

## Reading Source Files Before Writing BUILD.bazel

Read the Kotlin source files in a module before writing its BUILD.bazel.
Use Glob to find `.kt` files if needed. Look for these signals:

| Signal in source code                             | What it means for BUILD.bazel      |
| ------------------------------------------------- | ---------------------------------- |
| `@YawnEntity` annotation                          | Add `kt_ksp_plugin` yawn processor |
| `import com.faire.proto.*BlockingServer`          | Need server-role proto target      |
| `import com.faire.proto.*Client` or `Grpc*Client` | Need client-role proto target      |
| Settings classes                                  | Need settings proto dep            |
| `import com.faire.push_notifications`             | Need push-notifications proto dep  |

---

## BUILD.bazel Templates

### Standard Kotlin Library

```python
load("@rules_kotlin//kotlin:jvm.bzl", "kt_jvm_library")

kt_jvm_library(
    name = "<module_name>",  # snake_case of directory name, e.g. comms_planner_client
    srcs = glob(["**/*.kt"]),
    visibility = ["//visibility:public"],
    exports = [
        # deps that consumers of this library also need directly
    ],
    deps = [
        "//core/core-inject/src/main/kotlin:core_inject",
        "@maven//:org_jetbrains_kotlin_kotlin_stdlib",
    ],
)
```

### Service with Yawn KSP Processor

Use when source files contain `@YawnEntity` annotations.

```python
load("@rules_kotlin//kotlin:core.bzl", "kt_ksp_plugin")
load("@rules_kotlin//kotlin:jvm.bzl", "kt_jvm_library")

kt_ksp_plugin(
    name = "yawn-processor",
    processor_class = "com.faire.yawn.YawnSymbolProcessorProvider",
    deps = [
        "//core/core-ksp/src/main/kotlin:core_ksp",
        "@maven//:com_faire_yawn_yawn_api",
        "@maven//:com_faire_yawn_yawn_processor",
        "@maven//:com_squareup_kotlinpoet_jvm",
        "@maven//:com_squareup_kotlinpoet_ksp",
        "@maven//:javax_persistence_javax_persistence_api",
    ],
)

kt_jvm_library(
    name = "<module_name>",
    srcs = glob(["**/*.kt"]),
    plugins = [":yawn-processor"],
    visibility = ["//visibility:public"],
    deps = [
        # ... deps
    ],
)
```

### Settings Module

```python
load("@rules_kotlin//kotlin:jvm.bzl", "kt_jvm_library")

kt_jvm_library(
    name = "<service>_settings",
    srcs = glob(["**/*.kt"]),
    visibility = ["//visibility:public"],
    deps = [
        "//core/core-inject/src/main/kotlin:core_inject",
        "//protos/src/main/proto/indigofair:indigofair_settings_jar",
        "@maven//:org_jetbrains_kotlin_kotlin_stdlib",
    ],
)
```

### Settings Values Module

```python
load("@rules_kotlin//kotlin:jvm.bzl", "kt_jvm_library")

kt_jvm_library(
    name = "<service>_settings_values",
    srcs = glob(["**/*.kt"]),
    visibility = ["//<service>/<service>-settings:__subpackages__"],
    deps = [
        "//<service>/<service>-settings/src/main/kotlin:<service>_settings",
        "//core/core-inject/src/main/kotlin:core_inject",
        "@maven//:org_jetbrains_kotlin_kotlin_stdlib",
    ],
)
```

---

## Proto Target Naming

### Naming pattern

```text
Proto file:   faire/<package>/<name>.proto
Compile name: faire_<package>_<name>
Jar name:     faire_<package>_<name>_jar
```

Before adding any proto dependency to your BUILD.bazel, **always verify the exact target name** by using
Read the proto BUILD.bazel file. Never guess proto target names. See `references/repo-config.md`
for the proto directory path pattern.

### Common proto locations

See `references/repo-config.md` for the full import package → proto BUILD.bazel location table.

---

## gRPC Proto Targets — Server vs Client

### When you need server stubs (`*BlockingServer` interfaces)

The service **implements** a gRPC endpoint. Source files have `*BlockingServer` in action classes.

Required parameters:

- `kotlin_rpc_call_style = "blocking"` — generates blocking (non-coroutine) interfaces
- `kotlin_rpc_role = "server"` — generates server stubs
- `single_method_services` — controls the generated interface shape:

  - `True` → one interface **per RPC method** (e.g. `CommsPlannerAcceptOutgoingCommunicationBlockingServer`)
  - `False` → one **combined** interface for the whole service (e.g. `SettingsBossServiceBlockingServer`)

  **Do not default to `True`.** Check the existing proto BUILD.bazel first — if the target already
  exists, match its value. If creating a new target, look at what the Kotlin source imports:

  - Per-method name (verb + noun, e.g. `AcceptOutgoingCommunicationBlockingServer`) → `True`
  - Whole-service name (e.g. `FooServiceBlockingServer`) → `False`

```python
wire_kotlin_compile(
    name = "faire_<package>_<name>_server",
    src = "faire/<package>/<name>.proto",
    kotlin_rpc_call_style = "blocking",
    kotlin_rpc_role = "server",
    single_method_services = True,  # or False — see rule above
    visibility = ["//visibility:public"],
    deps = [
        "//protos/src/main/proto/indigofair:indigofair_data",  # add if proto imports indigofair/data.proto
        # ... other proto deps
    ],
)

kt_jvm_library(
    name = "faire_<package>_<name>_server_jar",
    srcs = [":faire_<package>_<name>_server"],
    visibility = ["//visibility:public"],
    deps = [
        "//protos/src/main/proto/indigofair:indigofair_data_jar",
        "@maven//:com_squareup_wire_wire_grpc_client_jvm",
        "@maven//:com_squareup_wire_wire_runtime_jvm",
        # ... other _jar deps
    ],
)
```

### When you need client stubs (`*Client`, `Grpc*Client`)

The service **calls** a gRPC endpoint. Source files import `*Client` or `Grpc*Client`.

```python
wire_kotlin_compile(
    name = "faire_<package>_<name>_client",
    src = "faire/<package>/<name>.proto",
    kotlin_rpc_call_style = "blocking",
    kotlin_rpc_role = "client",
    visibility = ["//visibility:public"],
    deps = [ ... ],
)

kt_jvm_library(
    name = "faire_<package>_<name>_client_jar",
    srcs = [":faire_<package>_<name>_client"],
    visibility = ["//visibility:public"],
    deps = [
        "@maven//:com_squareup_wire_wire_grpc_client_jvm",
        "@maven//:com_squareup_wire_wire_runtime_jvm",
        # ... other _jar deps
    ],
)
```

### Package-level target

Update the `com_faire_proto_<package>` target to include both server and client srcs:

```python
kt_jvm_library(
    name = "com_faire_proto_<package>",
    srcs = [
        "faire_<package>_<name>_client",
        "faire_<package>_<name>_server",
    ],
    visibility = ["//visibility:public"],
    deps = [ ... ],
)
```

---

## Dependency Resolution

### Looking up target names

Read the BUILD.bazel and copy its `name =`, which is always near the top.

```text
# Find a Kotlin class definition:
Grep for "class SomeClass" or "interface SomeClass" in *.kt files
→ note the directory
→ Read that directory's BUILD.bazel
→ copy the name = "..." value
```

### Common module path → Bazel target mapping

See `references/repo-config.md` for the full module path → Bazel target mapping table.

### Common Maven → Bazel label mapping

Replace `.` and `-` with `_`, prefix with `@maven//:`:

| Maven coordinate                         | Bazel label                                       |
| ---------------------------------------- | ------------------------------------------------- |
| `org.jetbrains.kotlin:kotlin-stdlib`     | `@maven//:org_jetbrains_kotlin_kotlin_stdlib`     |
| `org.hibernate:hibernate-core`           | `@maven//:org_hibernate_hibernate_core`           |
| `com.squareup.retrofit2:retrofit`        | `@maven//:com_squareup_retrofit2_retrofit`        |
| `com.squareup.okhttp3:okhttp`            | `@maven//:com_squareup_okhttp3_okhttp`            |
| `com.google.code.gson:gson`              | `@maven//:com_google_code_gson_gson`              |
| `org.jetbrains:annotations`              | `@maven//:org_jetbrains_annotations`              |
| `com.squareup.wire:wire-grpc-client-jvm` | `@maven//:com_squareup_wire_wire_grpc_client_jvm` |
| `com.squareup.wire:wire-runtime-jvm`     | `@maven//:com_squareup_wire_wire_runtime_jvm`     |
| `org.eclipse.jetty:jetty-http`           | `@maven//:org_eclipse_jetty_jetty_http`           |

---

## Build Error → Fix Table

| Error                                             | Fix                                                                                                                                                                                                                                          |
| ------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `no such target '//path:name'`                    | Wrong target name — read the BUILD.bazel to find the correct `name =`                                                                                                                                                                        |
| `unresolved reference 'Db*Table'`                 | Add yawn KSP processor (`kt_ksp_plugin`) to the BUILD.bazel                                                                                                                                                                                  |
| `unresolved reference '*BlockingServer'`          | Add server proto target with `kotlin_rpc_call_style = "blocking"`, `kotlin_rpc_role = "server"`. Set `single_method_services` by checking existing proto BUILD or import name shape (per-method name → `True`, whole-service name → `False`) |
| `unresolved reference 'Grpc*Client'` or `*Client` | Add client proto target with `kotlin_rpc_call_style = "blocking"`, `kotlin_rpc_role = "client"`                                                                                                                                              |
| `unresolved reference 'SomeProtoClass'`           | Find the proto file, add its `_jar` target to deps                                                                                                                                                                                           |
| `unresolved reference 'SomeKotlinClass'`          | Grep for the class, read its BUILD.bazel, add the target to deps                                                                                                                                                                             |
| `unable to find *.proto`                          | Add the proto's `wire_kotlin_compile` dep (not `_jar`) to the compile target's `deps`                                                                                                                                                        |
| `indigofair_data` missing                         | Add `//protos/src/main/proto/indigofair:indigofair_data` to `wire_kotlin_compile` deps and `//protos/src/main/proto/indigofair:indigofair_data_jar` to `kt_jvm_library` deps                                                                 |

---

## Anti-Patterns

| ❌ Wrong                                     | ✅ Right                                                                                                                      |
| -------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------- |
| Guess a target name from a grep hit          | Read the BUILD.bazel and copy `name =`                                                                                        |
| Use `com_faire_proto_foo` for BlockingServer | Use `faire_foo_service_server_jar`                                                                                            |
| Only `kotlin_rpc_role = "server"`            | Also add `kotlin_rpc_call_style = "blocking"` + `single_method_services` (check import name shape — do not default to `True`) |
| Add dep only to `wire_kotlin_compile`        | Add to both `wire_kotlin_compile` AND `kt_jvm_library` (`_jar` version)                                                       |
| Blank lines between dep entries              | No blank lines between consecutive deps                                                                                       |
| Guess proto target names                     | Always verify by reading the proto BUILD.bazel                                                                                |

---

## .managed.bazelproject

After build passes, add the service to the IntelliJ Bazel project file in alphabetical order.
See `references/repo-config.md` for the file path and format.

---

## Final Step: Format

After the build passes and `.managed.bazelproject` is updated, always run:

```bash
./trunk fmt
```

This formats all BUILD.bazel files that were created or modified during the task.
