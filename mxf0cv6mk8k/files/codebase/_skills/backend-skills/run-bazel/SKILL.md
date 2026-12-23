---
name: run-bazel
description: >
  Run Bazel build, test, query, and validation commands for Faire backend modules that already
  have BUILD.bazel files. Use when users say "run bazel", "build with bazel", "bazel test",
  "bazel build", mention BUILD.bazel files, or ask to build/test/validate a backend module,
  including after rebasing or restacking a branch.
  Also trigger for unit/integration/component tests when the target directory contains
  BUILD.bazel files, even if the user does not explicitly mention Bazel. Chooses
  remote-cache vs remote-executor flags for local and cloud test execution. For fixing Bazel
  failures, use fix-bazel (`.agents/skills/fix-bazel/SKILL.md`); for adding BUILD.bazel files from scratch, use add-bazel-build-files.
paths:
  - "**"
metadata:
  id: 3317320d-8ff7-438a-831c-09810b969e3c
  version: 13
  product_area: CI_CD
---

# Run Bazel Skill

## When This Skill Activates

Use this skill when:

1. Running Bazel validation in the backend repository
2. Building or testing a module with existing `BUILD.bazel` files
3. Querying Bazel targets to find the right build or test label
4. Choosing local vs cloud flags for integration or component tests

To repair BUILD files after a failure, use [fix-bazel](../fix-bazel/SKILL.md). To create BUILD files for a module that has none, use
`add-bazel-build-files`.

## Mandatory Process

### Phase 0: Confirm the Module Has BUILD.bazel Files

If you're not sure, run `find <module-path> -name BUILD.bazel`. If it returns nothing, the module needs Bazel files
first: stop and use `add-bazel-build-files` instead.

### Phase 0.5: Verify Remote Cache Auth Before Executing

Before running any `--config=remote_cache` or `--config=faire_remote_executor` command, confirm BuildBuddy auth is
already configured rather than discovering it mid-build:

1. Run `scripts/bazel/authenticate-buildbuddy.sh --check` (exits 0 when auth is configured, 1 otherwise).
2. If it exits 1, or `.local.buildbuddy.bazelrc` is missing from the repository root, run
   `scripts/bazel/authenticate-buildbuddy.sh` (no `--check`) to authenticate before proceeding.
3. Do not work around missing/expired auth by dropping `--config=remote_cache` or lowering `--jobs` — either masks
   the real problem and makes the build slow instead of fast; fix the auth instead.

### Phase 1: Choose the Smallest Useful Target Scope

Prefer the narrowest command that validates the changed behavior:

1. Use an exact Bazel label when one is known, such as `//module/path:target`.
2. Use a package wildcard like `//module/path/...` when the exact target is unknown but the module scope is clear.
3. Use `bazel query //module/path/...` when target discovery is needed before running validation.
4. Batch multiple targets into one Bazel invocation when they can be validated together.

Avoid broad commands like `bazel test //...` unless the user explicitly requests full-repo validation.

#### Auto-expanded integration/component test shards

When a `kt_jvm_backend_integration_test_faire` (or similar) rule uses `auto_expand = True` /
`auto_expand_groups`, the parent name in `BUILD.bazel` is often **not** a runnable Bazel label —
only `*_shard_N` targets exist. `bazel test //pkg:backend_foo_integration_test` fails with
"no such target".

To run a single test class in an auto-expanded package:

1. Discover which shard owns the class: query
   `bazel query 'labels(srcs, //path/to/pkg:backend_foo_integration_test_shard_N)'` until the
   test file appears.
2. Run only that shard with `--test_filter='fully.qualified.TestClassName'` (plus
   `--config=faire_remote_executor` on Linux/cloud).

Do not run every shard just to apply a test filter when you can locate the owning shard first.

#### Rebases and restacks

When rebasing onto `origin/main` or restacking onto an updated parent branch after local validation already passed on
the PR's diff:

1. Do not re-run broad local builds or test suites if the rebase applied cleanly.
2. Validate only targets touched by conflict resolution (or targets surfaced by a quick
   `git diff <old-base>..<new-base>` check for upstream signature changes in dependencies you call), plus
   `./trunk check` on touched files.
3. Push immediately and let Buildkite CI and Trunk Merge run broader validation.

### Phase 2: Select the Validation Command

Use the command type that matches the task:

- Build: `bazel build //module/path:target --config=remote_cache`
- Unit test: `bazel test //module/path:test_target --config=remote_cache`
- Detekt/lint validation labels discovered by Bazel, including `detekt.*` and `detekt_type_resolution.*`, are build
  targets, not test targets: run them with `bazel build`, not `bazel test`.
- Type-resolution Detekt: `detekt_type_resolution.*` targets are tagged `manual`, so `bazel build //module/path/...`
  runs only the non-type-resolution `detekt.*` targets. Build the type-resolution targets explicitly, the same way CI
  selects them:

  ```bash
  bazel build $(bazel query "attr(tags, 'detekt-type-resolution', kind(detekt, //module/path/...))") --config=remote_cache
  ```

  Monolith (`backend/backend-*`) and `search/` test-side sources are covered by aggregate targets in
  `//backend/bazel` and `//search/bazel`, not under the module tree; build the aggregate for the module's baseline
  too, e.g. `//backend/bazel:detekt_type_resolution.backend_backend_address` for `backend/backend-address`.

  On wide mechanical cross-module changes (e.g. migrating bindings, imports, or call sites across many downstream
  modules), only build `detekt_type_resolution.*` locally for the core module(s) where types or signatures changed and
  leave the downstream sweep to CI.

- Target discovery: `bazel query //module/path/...`
- Dependency or ownership exploration: use `bazel query //module/path/...` to discover available targets, or
  `bazel query "deps(//module/path:target)"` to explore dependencies before running build/test

For integration and component tests, choose the execution mode based on the environment:

- Linux/cloud agents: `bazel test //module/path:test_target --config=faire_remote_executor`
- macOS or non-cloud local dev: `bazel test //module/path:test_target --config=remote_cache --local_test_jobs=1`

Use `--local_test_jobs=1` for local integration/component test runs on macOS or other non-cloud
local development environments. This flag alone serializes local test _execution_, preventing conflicts when
multiple tests use the same local database or service instances. Remote executors provide isolated sidecars per
test, so do not add local serialization flags on Linux/cloud agents.

**Never add a low `--jobs` (e.g. `--jobs=1`) to serialize tests.** `--jobs` caps total in-flight Bazel actions —
including remote-cache fetches and remote-executor dispatch — not just test scheduling. A `--jobs=1` build fetches
and executes every action one at a time, so even a `--config=remote_cache` run that should pull thousands of
cached targets in parallel crawls instead. `--local_test_jobs` is the narrowly-scoped flag for local test
serialization; leave `--jobs` at its default (see the warning comment in `.bazelrc`).

### Phase 3: Execute and Summarize

1. Run the selected Bazel command from the repository root.
2. Report the exact command, exit code, and concise success/failure summary.
3. If the command fails because of BUILD deps, proto rules, KSP setup, visibility, or version mismatches, stop this
   workflow and use [fix-bazel](../fix-bazel/SKILL.md).
4. If a local run fails with auth errors despite Phase 0.5 completing successfully, credentials may have expired
   mid-session: re-run `scripts/bazel/authenticate-buildbuddy.sh` and retry the command.
5. If a cloud run is missing `.local.buildbuddy.bazelrc` or BuildBuddy config, report the cloud setup issue rather than
   changing Bazel flags.
6. If a Bazel command — or a detekt/lint git hook that shells out to Bazel — fails with "Bazel output base lock is busy", "bazel info failed", or "tool failed to run", a concurrent Bazel command holds the single output-base lock. This is an infra/concurrency failure, not a code or lint error: run `bazel shutdown` (or wait for the other command to finish) and retry. Do not treat it as a real failure or start editing code or deps to "fix" it.

## Usage Examples

### Build a Bazel-owned module

```bash
bazel build //backend/backend-payments/... --config=remote_cache
```

### Run a unit test target

```bash
bazel test //backend/backend-payments/src/test/kotlin/com/faire/payments:backend_payments_test --config=remote_cache
```

### Run an integration test target on a Linux/cloud agent

`backend_payments_integration_test` sets `auto_expand_groups = 3`, so it is not runnable itself; its shards are
`backend_payments_integration_test_shard_1` to `_shard_3`.

```bash
bazel test //backend/backend-payments/src/integrationTest/kotlin/com/faire/payments:backend_payments_integration_test_shard_1 --config=faire_remote_executor
```

### Run an integration test target on macOS/local dev

```bash
bazel test //backend/backend-payments/src/integrationTest/kotlin/com/faire/payments:backend_payments_integration_test_shard_1 --config=remote_cache --local_test_jobs=1
```

### Discover targets before choosing one

```bash
bazel query //backend/backend-payments/...
```

## Handoff Rules

- Use [fix-bazel](../fix-bazel/SKILL.md) when an existing Bazel command fails and BUILD/dependency repair is needed.
- Use `add-bazel-build-files` when onboarding a module that has no Bazel files.
- Use `styleguide/bazel.md` for BUILD.bazel conventions such as visibility, rule selection, naming, glob usage, and
  dependency sorting.
- Use task-specific skills, such as [create-component-test](../create-component-test/SKILL.md) or `kotlin-testing`, for deciding what behavior should be covered; return here only for the Bazel execution path.

## Completion Checklist

- [ ] Confirmed the target is Bazel-owned
- [ ] Verified BuildBuddy remote cache auth is configured before running
- [ ] Chose the smallest useful target scope
- [ ] Selected `remote_cache` vs `faire_remote_executor` based on test type and environment
- [ ] Avoided full-repo validation unless explicitly requested
- [ ] Summarized command result and handed off to [fix-bazel](../fix-bazel/SKILL.md) if repair is needed
