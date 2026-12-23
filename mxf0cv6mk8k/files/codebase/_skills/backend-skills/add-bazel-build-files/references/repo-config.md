# Repo-Specific Configuration

This file contains paths, directory structures, and conventions specific to this repository.
Update this file when adapting the `add-bazel-build-files` skill to a different repo.

---

## Workspace Root

The workspace root is the repository root (where the top-level `WORKSPACE` or `MODULE.bazel` file lives).
All paths below are relative to that root. Do not hardcode an absolute path — use Glob or
Read with repo-relative paths (e.g. `comms-planner/src/main/kotlin/BUILD.bazel`).

## Service Module Structure

A typical service looks like this (not all services have all modules):

```text
<service>/
├── src/main/kotlin/                    ← Main service
├── <service>-client/
│   └── src/main/kotlin/                ← Client library
├── <service>-settings/
│   ├── src/main/kotlin/                ← Settings definitions
│   └── src/settingsValues/kotlin/      ← Settings values
└── <service>-conductor/                ← Optional conductor sub-service
    ├── src/main/kotlin/
    ├── <service>-conductor-client/src/main/kotlin/
    ├── <service>-conductor-settings/src/main/kotlin/
    └── <service>-conductor-settings/src/settingsValues/kotlin/
```

## Proto Locations

| Kotlin import package                  | Proto BUILD.bazel location                        |
| -------------------------------------- | ------------------------------------------------- |
| `com.faire.proto.<service>.*`          | `protos/protos-<service>/src/main/proto`          |
| `com.faire.proto.conductor.*`          | `protos/protos-conductor/src/main/proto`          |
| `com.faire.push_notifications.proto.*` | `protos/protos-push-notifications/src/main/proto` |
| `com.faire.proto.emails.*`             | `protos/src/main/proto/indigofair`                |
| `indigofair.data.*`                    | `protos/src/main/proto`                           |
| `com.faire.users.*`                    | `protos/protos-backend-internal/src/main/proto`   |
| `com.faire.common.token.*`             | `protos/protos-backend-token/src/main/proto`      |

To look up a proto BUILD.bazel, read it with a repo-relative path:

```text
protos/protos-<name>/src/main/proto/BUILD.bazel
```

## Common Module Path → Bazel Target Mapping

| Module path                                    | Bazel target                                                                           |
| ---------------------------------------------- | -------------------------------------------------------------------------------------- |
| `core/core-inject`                             | `//core/core-inject/src/main/kotlin:core_inject`                                       |
| `core/core-ids`                                | `//core/core-ids/src/main/kotlin:core_ids`                                             |
| `core/core-http`                               | `//core/core-http/src/main/kotlin:core_http`                                           |
| `core/core-cache/core-cache-api`               | `//core/core-cache/core-cache-api/src/main/kotlin:core_cache_api`                      |
| `core/core-datetime`                           | `//core/core-datetime/src/main/kotlin:core_datetime`                                   |
| `core/core-notification/core-notification-api` | `//core/core-notification/core-notification-api/src/main/kotlin:core_notification_api` |
| `misk-core/misk-core-mysql`                    | `//misk-core/misk-core-mysql/src/main/kotlin:misk_core_mysql`                          |
| `events`                                       | `//events/src/main/kotlin:events`                                                      |

## Common Bazel Target Deps

```python
# Kotlin stdlib
"@maven//:org_jetbrains_kotlin_kotlin_stdlib"

# Core inject
"//core/core-inject/src/main/kotlin:core_inject"

# Settings proto
"//protos/src/main/proto/indigofair:indigofair_settings_jar"

# indigofair data proto (add when proto imports indigofair/data.proto)
"//protos/src/main/proto/indigofair:indigofair_data"       # wire_kotlin_compile deps
"//protos/src/main/proto/indigofair:indigofair_data_jar"   # kt_jvm_library deps

# Wire gRPC
"@maven//:com_squareup_wire_wire_grpc_client_jvm"
"@maven//:com_squareup_wire_wire_runtime_jvm"
```

## Yawn KSP Processor Deps

```python
"//core/core-ksp/src/main/kotlin:core_ksp",
"//yawn/yawn-api/src/main/kotlin:yawn_api",
"//yawn/yawn-processor/src/main/kotlin:yawn_processor",
"@maven//:com_squareup_kotlinpoet_jvm",
"@maven//:com_squareup_kotlinpoet_ksp",
"@maven//:javax_persistence_javax_persistence_api",
```

## IntelliJ Bazel Project File

Add new services to `tools/intellij/.managed.bazelproject` in alphabetical order,
in **both** the `targets:` and `directories:` blocks (the latter is what makes
newly added files in the service show up on a plain "Sync" instead of requiring
a full "Generate Sources and Resync Project"):

```yaml
targets:
  //ai-bridge/...
  //<service>/...    # ← insert alphabetically
  //core/...

directories:
  ai-bridge
  <service>          # ← insert alphabetically, no `/...` suffix
  core
```

## Build Command

```bash
bazel build //<service>/src/main/kotlin:<service_target>
```
