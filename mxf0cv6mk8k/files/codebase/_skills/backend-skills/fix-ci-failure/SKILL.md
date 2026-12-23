---
name: fix-ci-failure
description: >
  Fix backend CI or buildkite failures (compilation, detekt, test, projectHealth) that are related to PR changes.
  Use after classifying a CI failure as FIX. Covers fix strategies, targeted test validation,
  and pre-submit verification with batched Bazel targets.
paths:
  - "**"
metadata:
  id: 4be5ce20-cf6c-4efd-acea-73766f7d7ba6
  version: 6
  product_area: CI_CD
---

# Fix CI Failure Skill

## Critical Safety Rules

- **Do not push** if there have been new commits to the PR since you started working.
  Before pushing, run `gh pr view <PR> --json commits` and compare the latest commit
  SHA against the one you started from. If they differ, halt and report to the user.
- **Never edit maven artifact versions in `MODULE.bazel`** to work around fetch failures.
- **Never hand-edit `MODULE.bazel.lock` or any `*maven_install.json` lock file** (`maven_install.json` and the
  `rules_jvm_external++maven+*_maven_install.json` files) **or dependency constraints.**
- **Never change Docker or CI configuration files.**
- **Never rewrite an existing PR's title or description.** Push the fix commit and report the change in a PR comment / session summary. Do not pass `title` or `body` to `ManagePullRequest` `update_pr`, and do not run `gh pr edit --body`. If Autopilot/Cursor instructions say to "update the PR", that means push commits only — the description overwrite is usually that native tool call, not a shell command.

## When This Skill Activates

Use this skill when:

1. A CI failure has been classified as `FIX` (related to PR changes)
2. You need to fix compilation, detekt, test, or projectHealth errors
3. You need to validate fixes before pushing

**Prerequisite**: The failure must already be classified using the [classify-ci-failure](../classify-ci-failure/SKILL.md) skill.
Do NOT use this skill for `COMMENT_ONLY` or `INFRA_ERROR` failures.

## Fix Strategies by Failure Type

### Compilation Errors

1. Read the failing file and understand the error (missing import, type mismatch, unresolved reference)
2. Fix the code — add missing imports, correct types, update method signatures
3. Verify: `bazel build //module/... --config=remote_cache`
4. Run tests in the affected package to catch regressions: `bazel test //module/... --config=remote_cache --local_test_jobs=1`

### Detekt / Lint Errors

**Delegate to `.agents/skills/fix-detekt/SKILL.md`** for the full workflow (baseline management, rule-specific guides, auto-correct).

Quick path if the violation is simple and clearly caused by the PR:

1. Read the violation details from the CI logs
2. Fix the code to satisfy the rule (do NOT add `@Suppress` or `@Ignore` annotations)
3. Verify: `bazel build //module/... --config=remote_cache` (a build step, not a test target — this builds the non-type-resolution Detekt targets). Type-resolution `detekt_type_resolution.*` targets are tagged `manual`; build them explicitly as described in `run-bazel`.

### Test Failures

1. Read the failing test and the code under test
2. Determine if the test expectation needs updating or if the production code has a bug
3. Fix the test or the production code as appropriate
4. Run the specific failing test: `bazel test //module/path:test_target --config=remote_cache --local_test_jobs=1`
5. If you modified production code, also run other tests in the same package: `bazel test //module/... --config=remote_cache --local_test_jobs=1`

### projectHealth / Dependency Configuration Errors

1. Read the error output to identify the misconfigured dependency or missing product area
2. Fix the `BUILD.bazel` deps or product area configuration as needed
3. Verify: there is no single Bazel equivalent to `projectHealth`. Cross-service dependency rules run via `bazel build --config=deplint //module/...`, but only for services listed in `ENFORCED_SERVICES` in `tools/dependency_linter/config.bzl` (opt-in, not automatic). Product-area attribution runs via `bazel build //module/... --aspects=//bazel/kotlin:product_area.bzl%product_area_aspect --output_groups=product_area_yaml`, also opt-in/tag-gated (see `bazel/kotlin/product_area.bzl`). A plain `bazel build //module/...` does neither.

### String Resource Errors

1. Check for apostrophe escaping, comment formatting, or key ordering issues
2. Only edit `strings_en.properties` — never manually edit other locale files
3. Verify compilation of the affected module

### Proto Buf Lint Errors

1. Check the proto lint rule violation
2. Fix the `.proto` file to comply with the lint rule
3. Rebuild protos: `bazel build //module/... --config=remote_cache` recompiles the proto rules (see `run-bazel`).

### Bazel Build Errors

**Delegate to [fix-bazel](../fix-bazel/SKILL.md)** for the full workflow (BUILD.bazel deps, proto rules, KSP plugins, version pinning).

## Pre-Submit Validation

After fixing, validate all changes before committing.

### Step 1: Format Changed Files

Run formatter before validation:

```bash
./trunk fmt
```

### Step 2: Detect Changed Modules and Test Scope

```bash
git fetch origin green
MERGE_BASE=$(git merge-base HEAD origin/green)
git diff --name-only $MERGE_BASE
```

From the changed paths, infer the modules and Bazel packages:

- The module is the path before `src/` (e.g., `backend/backend-brands`); the Bazel package is the
  nearest `BUILD.bazel` at or above each changed file
- Ignore non-code changes (`.md`, `.txt`, config files outside `src/`)

Determine test scope per module:

- **Only test files changed**: run those test targets, narrowed to the changed classes with
  `--test_filter`
- **Only production code changed**: run the test targets for each package containing changed files.
  Only include source sets (`test`/`integrationTest`/`componentTest`) that actually have test files
  in those packages.
- **Both changed**: combine the specific test targets AND the package-scoped test targets

### Step 3: Run Validation (Batched)

```bash
bazel build //module1/... //module2/... --config=remote_cache
bazel test //module1/... //module2/... --config=remote_cache --local_test_jobs=1
```

### Step 4: Handle Failures (Max 3 Attempts)

1. If validation fails, analyze the error output
2. If the failure is related to your fix and can be corrected:
   - Fix the issue, commit, and re-run the failed step
   - Increment the attempt counter
3. If the failure is unrelated to PR changes OR 3 attempts are exhausted:
   - Delete `.reviews/diagnose_build_failure.md` to prevent emitting an incomplete review
   - Halt the workflow — do NOT submit review or make further changes

### Step 5: Commit

Commit the changes with a descriptive message explaining what failed and why.
Update `.reviews/diagnose_build_failure.md` to document the fix applied.
Do **not** replace the open PR's title or body with the CI-fix summary.

## Important Rules

- **Never fix issues unrelated to the PR**, even if they seem trivial
- **Never add `@Suppress` or `@Ignore` annotations** to bypass lint, detekt rules, or hide test failures
- **Always batch Bazel targets** across modules into one `bazel build` / `bazel test` invocation where possible
- **Maximum 3 fix attempts** per failure type before halting
- **Never overwrite the existing PR description or title** when pushing a CI fix
