---
name: classify-ci-failure
description: >
  Classify backend CI or buildkite failures as fixable, infrastructure-related, or unrelated to PR changes.
  Use when CI checks fail on a PR and you need to determine whether to fix, comment, or skip.
  Covers Buildkite, Bazel, Datadog test results, and Slack incident detection.
paths:
  - "**"
metadata:
  id: c8bccaa5-103b-49d5-b5ec-ee040a5aca2b
  version: 5
  product_area: CI_CD
---

# Classify CI Failure Skill

## When This Skill Activates

Use this skill when:

1. CI or buildkite checks fail on a backend pull request
2. You need to determine if a failure is related to the PR changes
3. You need to distinguish infrastructure errors from code errors
4. You're triaging test failures (flaky vs real vs infra)

## Classification Output

Every CI failure should be classified into exactly one of:

| Classification | Meaning                                                                      | Action                            |
| -------------- | ---------------------------------------------------------------------------- | --------------------------------- |
| `FIX`          | Failure is caused by or directly related to PR changes                       | Fix the code                      |
| `COMMENT_ONLY` | Failure is unrelated to PR changes (flaky test, different area)              | Post PR comment, don't touch code |
| `INFRA_ERROR`  | Failure is caused by infrastructure (Docker, network, OOM, dependency fetch) | Post PR comment, don't touch code |

## Step 0: Gather CI Data

Before classifying any failure:

1. Call `get_buildkite_check_statuses` to retrieve the list of CI checks for the PR.
   Extract the Buildkite **job ID** from the failing check's URL or metadata.

2. Call `get_datadog_tests` with the Buildkite job ID to retrieve test results.
   **This step is mandatory — never skip it**, even if the failure appears obvious
   from the check name alone. Datadog provides the actual stack traces and failure
   details needed for accurate classification.

3. **Scope the test query to the failing build/commit, never to the branch or a time
   window.** Use the Buildkite job ID (above) or the failing commit
   (`@git.commit.sha:<sha> @test.status:fail`). A branch- or time-scoped query mixes in
   failures from other commits and builds — it can both hide the real failure and surface
   unrelated ones, which is the classic way a real PR failure gets mislabeled "unrelated".
   Capture **every** distinctly failing test, not just the first page of results.

4. For each failing test, decide whether it is **deterministic or flaky** from its
   retry/attempt count:

   - Failed on **every** retry/attempt (retry count > 1, all failing) → **deterministic**;
     treat as a real failure and a `FIX` candidate.
   - **Passed on a retry** (mixed pass/fail across attempts) → genuinely flaky.
   - **Failed once with no retries** → inconclusive, not evidence of flakiness. Some jobs
     (GitHub Actions, or Buildkite before retries are recorded) log only one attempt for a real
     failure, so do not infer flake from a low or absent retry count — fall through to Step 3
     (PR relevance), using the stack trace and the test-name cross-check.

## Step 1: Check for Active CI Incidents

Before analyzing the failure itself, check Slack `#dev-help` for ongoing incidents:

- Search for unresolved CI incidents in the past 24 hours
- If an active incident matches the failure pattern:
  - Classify as `COMMENT_ONLY`
  - Reference the Slack incident thread
  - Do NOT attempt fixes

## Step 2: Check for Infrastructure / Dependency Errors

Scan the CI error output for these patterns. If ANY match, classify as `INFRA_ERROR`.

### Bazel External Dependency Fetch Errors

- `"An error occurred during the fetch of repository"`, followed by the repository name (`'maven'`,
  `'sqldelight_maven'`, `'detekt_cli'`, or a canonical name such as `'rules_jvm_external++maven+maven'`)
- `"Error downloading ["`, Bazel's download error followed by the URL (application logs such as
  `Error downloading from …` or `Error downloading file:` don't match)

Exception: if the repository or artifact that failed is one whose inputs the PR changed (`MODULE.bazel`,
`MODULE.bazel.lock`, a `*maven_install.json` lock file, or a repository rule in a `.bzl` / `BUILD.bazel`
file), e.g. a checksum mismatch or a 404 for a newly pinned version, don't classify it as `INFRA_ERROR`;
continue to Step 3. An unrelated edit to those files doesn't make a fetch failure for a different
repository a code problem.

### CI Infrastructure Errors

- Docker/container: `"docker"`, `"OCI runtime"`, `"no space left on device"`
- Network: `"Connection refused"`, `"Connection timed out"`, `"UnknownHostException"`
- Database: `"Communications link failure"`, `"Connection is not available"`
- Resource exhaustion: `"OutOfMemoryError"`, `"GC overhead limit exceeded"`
- Buildkite agent: `"agent lost"`, `"job exceeded timeout"`

### Prohibited Actions for Infrastructure Errors

When infrastructure errors are detected, you MUST NOT:

- Edit maven artifact versions in `MODULE.bazel` to work around fetch failures
- Hand-edit `MODULE.bazel.lock` or any `*maven_install.json` lock file (`maven_install.json` and the
  `rules_jvm_external++maven+*_maven_install.json` files) or dependency constraints
- Add `@Suppress` or `@Ignore` annotations to hide infrastructure-caused test failures
- Change Docker or CI configuration files

### Infrastructure Error Response

1. Summarize the specific error(s) clearly
2. State: "Infrastructure errors require human intervention and are out-of-scope for automated fixes"
3. Suggest consulting `#dev-help` Slack channel
4. Do NOT propose any code or configuration changes

## Step 3: Assess PR Relevance

Compare the failure against the PR diff to determine if it's related.

### Classify as `FIX` when

- Compilation errors in files modified by the PR or directly depending on them
- Detekt or lint errors in files modified by the PR
- Test failures in directly related code (same file, importing the changed code, or imported by the changed code)
- Dependency configuration failures caused by `BUILD.bazel` changes in the PR (missing or wrong `deps`, product area)
- Bazel dependency linter failures (disallowed cross-service or api dependency; see `tools/dependency_linter/`)
- Import/export errors caused by refactoring in the PR
- Type mismatches introduced by changes in the PR
- String resource errors (ordering, comments, apostrophes) if the PR touches `.properties` files
- Proto buf lint errors if the PR adds or modifies `.proto` files

### Classify as `COMMENT_ONLY` when

- Unrelated test failures (tests in completely different areas)
- Upstream dependency issues (package vulnerabilities, version conflicts not introduced by PR)
- Flaky tests in unchanged areas (intermittent failures unrelated to PR)
- Environment or configuration issues not caused by the PR
- Global configuration problems affecting multiple unrelated areas

### Mandatory cross-reference before `COMMENT_ONLY`

For **every** failing test — regardless of retry count, including single-attempt failures with no
retries — map its name/suite/module to the changed files. An obvious name correspondence means the
failure is PR-related → `FIX` — e.g. `BrandPromotionsApiTest` failing when the PR changes
`BrandPromotionsQueries.kt` / `BrandPromoCodeService.kt`, or `FooApiTest` failing when the PR
changes `FooQueries.kt`. Retry count tells you whether a failure is deterministic, never whether it
is unrelated — a low or absent retry count never exempts a test from this name check.

Only classify `COMMENT_ONLY` after confirming **all** of:

- The Datadog data was scoped to the failing build/commit and is complete (Step 0).
- No failing test's name/suite/module corresponds to a changed file (regardless of retry count).
- The remaining failures match a flake pattern or are clearly in an unrelated area.

When in doubt, prefer `FIX` and surface the evidence rather than asserting the PR is safe to merge.

## Specialist Skill Routing

After classification, route to the appropriate fix skill:

| Failure Domain                                                                       | Skill                                                                                                   |
| ------------------------------------------------------------------------------------ | ------------------------------------------------------------------------------------------------------- |
| Code compilation errors, test failures, string resources                             | [fix-ci-failure](../fix-ci-failure/SKILL.md)                                                            |
| Detekt / lint violations                                                             | [fix-detekt](../fix-detekt/SKILL.md) (via [fix-ci-failure](../fix-ci-failure/SKILL.md) which delegates) |
| Bazel wiring (`BUILD.bazel` `deps`, proto rules, KSP, visibility, dependency linter) | [fix-bazel](../fix-bazel/SKILL.md) (via [fix-ci-failure](../fix-ci-failure/SKILL.md) which delegates)   |

## Analysis Report Format

Emit `.reviews/diagnose_build_failure.md` with:

1. **Summary of PR changes** — what files/modules the PR touches
2. **CI failures found** — which checks failed and their root causes
3. **Relevance assessment** — clear statement of whether each failure is PR-related
4. **Reasoning** — evidence for the classification (file overlap, error location vs changed files)
5. **Recommendation** — `FIX`, `COMMENT_ONLY`, or `INFRA_ERROR`
