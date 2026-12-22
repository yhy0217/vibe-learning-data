# Agent guidance for protos/

New and moved `.proto` files go under `protos/src/main/proto/`. The remaining `protos-*` directories are
being collapsed into it; do not add files there. Field naming, validation, enums and compatibility rules are in
`styleguide/kotlin/protos.md` and `styleguide/grpc-generated-code.md`; follow them instead of repeating them here.

## Layout

- The directory is the feature area, e.g. `faire/crm/` or `faire/badges/`. Reuse an existing directory when the
  feature has one; a new directory needs its own `BUILD.bazel`.
- File names are `snake_case.proto`. The file name describes its contents (`crm_customer_lookup.proto`), not the
  team or the caller.
- Keep `package` and `option java_package` consistent with sibling files in the same directory.

## One Bazel target per proto file

Every `.proto` file has its own targets in the `BUILD.bazel` of its directory. Never add a target that compiles
several `.proto` files together.

- The target name is the path under `src/main/proto` with `/` and `-` turned into `_` and no extension:
  `faire/badges/badges.proto` is `faire_badges_badges`.
- Declare `wire_kotlin_compile` (`//bazel:wire_kotlin_library.bzl`) with `srcs = ["<file>.proto"]`, then a
  `kt_jvm_library` named `<name>_jar` with `srcs = [":<name>"]`. Copy a neighbouring pair, e.g. `faire/badges/BUILD.bazel`.
- Proto imports go in `deps` of `wire_kotlin_compile` (`:<name>` labels). The matching `_jar` labels go in
  `deps` of `kt_jvm_library`, plus the Wire and Okio maven deps the neighbours use.
- Consumers in Kotlin depend on the `_jar` target. Visibility is `//visibility:public`.
- End each `BUILD.bazel` with `proto_sources()` (`//bazel:proto_sources.bzl`); it collects the directory and
  its subpackages for the mobile source set and iOS export.
- Do not depend on the fat per-package `protos_*` aggregates; see `package_group` in `protos/BUILD.bazel`.

## What goes in a file

- Group messages that change together: one request/response pair per RPC, with the data messages and enums
  only they use.
- Put an RPC service in its own file (`crm_service.proto`) that imports the request/response files. Large
  services may be split across several files by RPC group.
- Split a message out when other files or services import it independently, so they do not pull in unrelated
  messages. Do not keep unrelated messages in one large catch-all file.
- Enums used by several messages get their own file; an enum used by one message stays beside it.
- To move declarations out of an existing large file, use `//tools/proto_extract` (see its README) and
  verify with `//tools/pure-refactor-check`.

## Sharing with clients

- Web: add the file's path relative to `src/main/proto` (e.g. `faire/badges/badges.proto`) to
  `protos/web_api_proto.list`, one line per file.
- Mobile: `protos/mobile_proto.list` lists whole directories (e.g. `src/main/proto/faire/crm`). Add the
  directory only if it is not listed, then run `tools/gen_mobile_proto_set.sh` to regenerate
  `bazel/mobile_proto_set.bzl`.
- iOS transpilation (`ios_protos` in `protos/BUILD.bazel`) picks up every file through `proto_sources()`.
- Client exposure details: `.cursor/rules/generated/frameworks/exposing_protos_to_clients.mdc`.

## Lint

- `buf.yaml` lints with buf (`STANDARD` minus the listed exceptions). `protos/src/main/proto` is already a
  module root. After adding a new `src/main/proto` root elsewhere, run
  `python3 bazel/checks/verify-buf-linter-root-paths.py --write`.
- Do not add a file to `ignore_only` in `buf.yaml` to silence a rule on new code; fix the proto.
- Build the file's targets with Bazel, e.g. `bazel build //protos/src/main/proto/faire/badges/...`.
