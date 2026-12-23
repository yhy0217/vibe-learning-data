---
name: fix-pr-ci-failure-backend
description: >
  Classify and remediate backend CI failures on a Pull Request.
  Classifies into EXISTING_MAIN_FAILURE, INFRASTRUCTURE_FAILURE, FLAKE, or CODE_RELATED,
  then applies the correct fix, retry, or comment. Covers Buildkite **and GitHub Actions** checks,
  Bazel, Datadog test results, Trunk MQ test branches, and Slack incident detection.
paths:
  - "**"
metadata:
  id: a7b3c4d5-e6f7-8a9b-0c1d-2e3f4a5b6c7d
  version: 18
  product_area: CI_CD
---

# PR CI Failure — Classify and Remediate

## Required Inputs (from the agent)

- **pull_number** (required): The pull request number.
- **buildkite_url** (optional): Direct URL to a specific Buildkite build. When provided, Step 0 scopes the Buildkite working set to that build instead of deriving it from the PR branch/commit.
- **test_branch** (optional): Trunk MQ test branch name (e.g. `trunk-merge/pr-245312/abc123`).
- **test_branch_sha** (optional): Commit SHA of the MQ test branch.

## Critical Safety Rules

- **Never fix issues unrelated to the PR**, even if they seem trivial.
- **Never edit maven artifact versions in `MODULE.bazel`** to work around fetch failures.
- **Never hand-edit `MODULE.bazel.lock` or any `*maven_install.json` lock file** (`maven_install.json` and the
  `rules_jvm_external++maven+*_maven_install.json` files) **or dependency constraints.**
- **Never change Docker or CI configuration files.**
- **Never add `@Suppress` or `@Ignore` annotations.**
- **Never comment out tests.**
- **Maximum 3 fix attempts** before halting.
- **Never post to Slack** — no channel posts, DMs, or thread replies to any channel. Reading Slack (e.g., checking `#dev-help` for active incidents via a read-only tool) is permitted.
- **Never push empty commits** to retrigger CI.
- **`INFRASTRUCTURE_FAILURE`**: do not retry jobs, do not push commits, halt after posting/updating the PR classification comment.
- **`EXISTING_MAIN_FAILURE` / unrelated to this PR**: do not attempt to fix, retry, or push fix commits. The failure already exists on `green`/main or predates this PR — self-healing must halt after the classification comment. Never apply `CODE_RELATED` fixes for checks classified this way.
- **Never rewrite an existing PR's title or description.** This workflow runs on a PR that already has author-written context. Report the CI fix in a PR classification comment and the session summary — not by replacing the PR body. See **Preserve existing PR description**.

## Preserve existing PR description

Autopilot / Cursor Cloud CI-fix sessions often look like they never touch the description because there is no `gh pr edit` shell command. The overwrite happens in a **native PR-management tool call**, which is easy to miss in the session transcript.

When remediating CI on an **already-open PR**:

- **Do not** pass `title` or `body` to `ManagePullRequest` `update_pr` (or any equivalent GitHub/GitLab PR-edit API).
- **Do not** run `gh pr edit --title` / `--body`, `gh api ... -f body=...`, or Graphite/GitHub commands that set the PR body.
- If harness instructions say to "create or update the PR" after pushing, that means **push commits only**. Call `update_pr` with no `title` and no `body`, or skip the description update entirely.
- After a successful `CODE_RELATED` push, post the CI-fix summary as a **PR classification comment** (`submit_pull_request_review` or `ManagePullRequest` `post_comment`). A comment titled "CI Fix" is fine; using that same text as the PR description is not.

The existing description is the source of truth for reviewers. A CI-fix session is a follow-up on someone else's change set, not a new PR.

## Allowed read-only Slack tools

Call these only to look up active incidents. Never post, reply, react, or DM.

- `slack_search_channels` — locate `#dev-help` if needed
- `slack:fetch_slack_thread` — fetch an incident thread once a URL or thread id is known
- Any equivalent Slack MCP **search/read** tool for `#dev-help` messages in the past 24 hours

There is no `get_slack_incidents` tool. If none of the read tools above are available, skip Step 2a.

## CI Source: Buildkite and GitHub Actions

A backend PR's checks come from two systems, and a single PR can have failing checks in **both at the same time** — e.g. a Buildkite test failure plus a `verify-skills` GHA failure. **Do not assume only one source has failed.** Always enumerate every failing check and dispatch each independently based on its source.

Determine the source per failing check from the check's `link` (from `gh pr checks <pr> --json name,bucket,link,workflow`):

- **Buildkite** — `link` host is `buildkite.com/...`. Use the `buildkite:*` MCP tools (`retry_buildkite_job`, `get_buildkite_logs`).
- **GitHub Actions** — `link` host is `github.com/.../actions/runs/<run_id>/job/<job_id>`. Use the `gh` CLI (`gh run rerun`, `gh run view`, `gh api`). No MCP analog exists today.

Most failing checks on backend PRs are Buildkite. GitHub Actions checks tend to be lightweight workflows (`verify-skills`, `block-committer-approval`, etc.) — but they fail too, and they can fail concurrently with Buildkite. This skill handles each failing check on its own track and reports the union of actions taken (see **Mixed Classifications and Mixed Sources** below).

For each failing check, parse `run_id` (the digits after `/actions/runs/`) and `job_id` (the digits after `/job/`) from the `link` field. The link's `/job/<job_id>` number is the job **databaseId**, but do not trust it blindly — Step 0 resolves the canonical databaseId from the jobs API (the `.id` field) and that resolved value is what flows through Steps 8 and 9 for `gh run rerun --job`. For Buildkite, both `build_url` and `job_id` come from `build_failure_diagnosis` output (see Step 0) and the original check's `link`.

## Step 0 — Gather CI Data

Before classifying any failure, resolve the SHAs and branch you'll reuse throughout:

- `pr_head_sha`: `gh pr view {{ pull_number }} --json headRefOid --jq '.headRefOid'` (do **not** use `git rev-parse HEAD`).
- `pr_branch`: `gh pr view {{ pull_number }} --json headRefName --jq '.headRefName'`.
- `merge_base_sha`: `git merge-base HEAD origin/green` (reused in Step 1).
- `comparison_commit`: defaults to `merge_base_sha`.
- If `test_branch` / `test_branch_sha` were provided (Trunk MQ failure), override `pr_branch` → `test_branch` and `pr_head_sha` → `test_branch_sha`, and set `comparison_commit` to `git rev-parse origin/green` instead of the merge base. Everything else in this skill — including `pull_number` for the PR diff, comments, and fixes — is unchanged.

Then:

1. **Buildkite checks** — If any failing check's `link` points at `buildkite.com`, **or** a `buildkite_url` input was provided (a direct target can point at a stale/retry/non-standard build that doesn't appear in the current PR check links), first confirm Buildkite MCP connectivity: run `ToolSearch` for the same Buildkite tools referenced elsewhere in this skill (e.g. `select:build_failure_diagnosis,get_buildkite_annotations,get_pipeline_build_status`) — do not check for a different tool naming scheme than the one this skill already calls, since an unrelated Buildkite MCP under a different name may be connected without providing these. If they are not found, treat every Buildkite-sourced check as blocked: do not diagnose it, and do not substitute a different data source (Datadog test events, raw log scraping, etc.) as a workaround — a substitute source can return real, plausible-looking data that belongs to a _different_ job than the one actually failing, producing a confident but wrong classification. Tell the user the Buildkite MCP server appears disconnected and ask them to reconnect it before those checks can be retried. This blocks only the Buildkite-sourced entries (reported per Step 9 as "No action taken — Buildkite MCP disconnected") — it must never stop the workflow from continuing to item 2 below and fully diagnosing any GitHub Actions checks in the same failing set.

   Once connected, call `build_failure_diagnosis(repo="backend", branch=<pr_branch>, commit=<pr_head_sha>, comparison_commit=<comparison_commit>)`. Treat the returned failing pipelines as the Buildkite working set. **Exclude trigger pipelines** (name or slug ending in `-trigger`). Each entry must carry `build_url` and `job_id` (both are in the diagnosis output and in the check's `link`) and be tagged `source: bk` for downstream dispatch. Use the diagnosis `annotations` as the authoritative failure summary — do not also call `get_buildkite_annotations` for the same build.

   **If `buildkite_url` was provided**, scope the Buildkite working set to that specific build rather than the branch tip: still call `build_failure_diagnosis` as above, then keep only the entries whose `build_url` matches the provided `buildkite_url` (compare on pipeline slug + build number). This lets a caller target a retry, stale, or non-standard build. If none of the diagnosed entries match the provided URL, fall back to the full diagnosed working set and note the mismatch in the report.

2. **GitHub Actions checks** — Run `gh pr checks {{ pull_number }} --json name,bucket,state,workflow,link` and filter for failing entries whose `link` matches `github.com/Faire/backend/actions/runs/`. Parse `run_id` and `job_id` from the link. For each failing GHA check, capture `failed_steps` and step-level error output **for that one job only** — a run may contain many jobs (e.g. a matrix), and pulling the whole run's failed steps would cross-contaminate per-check classification and retries:

   ```bash
   # Run-level metadata: conclusion, head_sha, html_url
   gh api repos/Faire/backend/actions/runs/<run_id> \
     --jq '{name, conclusion, head_sha, html_url, run_attempt}'

   # Resolve THIS check's job and capture ONLY its failed steps. Prefer the
   # databaseId parsed from the link; only if no job matches it (the link used a
   # non-databaseId number) fall back to a job whose `.name` equals the check name
   # AND that actually failed — never a successful sibling that shares the name.
   # Record the returned `.id` as the canonical job databaseId — that is what
   # `gh run rerun --job` expects (Step 8), not the raw link number.
   gh api repos/Faire/backend/actions/runs/<run_id>/jobs \
     --jq "[.jobs[] | select(.id == <job_id> or (.name == \"<check_name>\" and .conclusion == \"failure\"))] | first | {job_id: .id, name, conclusion, failed_steps: [.steps[] | select(.conclusion==\"failure\") | .name]}"
   ```

   If the name fallback still returns more than one failing job (e.g. several matrix
   legs share the check name), the link's databaseId is the only reliable disambiguator —
   prefer the `.id == <job_id>` match and treat each matrix leg as its own check.
   Tag each entry `source: gha` and carry the resolved `job_id` (the `.id` above) downstream. Do NOT assume only Buildkite failed — a PR can have BK and GHA failures concurrently. If only Buildkite checks fail, this step is a no-op.

3. If any failing job appears to be a test execution step (step name contains `test` or `spec`, or logs reference a test runner output), call `get_datadog_tests_by_commit` with `pr_head_sha` to retrieve test results and stack traces. Skip this call for non-test failures (compilation, detekt, build, or infrastructure errors). Datadog test results are typically only present for Buildkite jobs.

The classification steps (1–4 below) apply to the union of failing checks across both sources. The `per_pipeline` working set carries each entry's `source` tag (`bk` or `gha`) so downstream steps can dispatch correctly.

## Step 1 — Check for Existing Main Branch Failure (`EXISTING_MAIN_FAILURE`)

Before any other analysis, determine whether the failure predates this PR. Run the source-appropriate sub-step for each failing check — the union of failing checks may include both `bk` and `gha` entries.

### 1a — Buildkite (`source: bk`)

1. Map the failing PR pipeline slug to its main-branch equivalent by prepending `main-` (e.g. `backend-unit-tests` → `main-backend-unit-tests`).

2. Call `get_pipeline_build_status` for the main-equivalent pipeline with `merge_base_sha`. (Use `get_pipeline_build_status` here — you need job-level details to verify the same step failed.)

3. If the main-equivalent pipeline was failing on the merge base, verify it was the **same job or test** — check that:

   - The same test class/method or the same build step failed
   - The failing code path has no overlap with the PR diff (different files, no import relationship)

4. If both conditions hold, classify the BK check as `EXISTING_MAIN_FAILURE`.

### 1b — GitHub Actions (`source: gha`)

GHA workflows run on `green` directly (no `main-` slug rename). Look up the same workflow's most recent run on `green` at-or-before `merge_base_sha`:

1. Identify the workflow file/name from the failing check (`workflow` field of `gh pr checks`, or the `name` returned by `gh api repos/Faire/backend/actions/runs/<run_id>`).

2. Find the corresponding run on `green`:

   ```bash
   gh api "repos/Faire/backend/actions/runs?branch=green&head_sha=<merge_base_sha>" \
     --jq '.workflow_runs[] | select(.name == "<workflow-name>") | {id, conclusion, html_url}'
   ```

   If no run exists at exactly `merge_base_sha`, fall back to the most recent `green` run **at or before the PR's divergence point**. Do not simply take the newest run — a run that landed on `green` _after_ the PR branched can mask a failure this PR genuinely introduced. Fetch recent completed runs, then walk newest→oldest and pick the first whose `head_sha` is an ancestor of `merge_base_sha`:

   ```bash
   gh api "repos/Faire/backend/actions/runs?branch=green&status=completed&per_page=50" \
     --jq '.workflow_runs[] | select(.name == "<workflow-name>") | {id, conclusion, head_sha, created_at}'
   # For each candidate (newest first), keep the FIRST one satisfying:
   #   git merge-base --is-ancestor <candidate_head_sha> <merge_base_sha>
   # That run reflects green's state at-or-before the PR diverged.
   ```

   If no candidate is an ancestor of `merge_base_sha`, treat it as "no comparable green run" and do **not** classify the check as `EXISTING_MAIN_FAILURE` — continue to Step 2.

3. If the green run's `conclusion` is `failure`, fetch its failing jobs and verify the **same job/step** failed:

   ```bash
   gh api repos/Faire/backend/actions/runs/<green_run_id>/jobs \
     --jq '.jobs[] | select(.conclusion=="failure") | {name, failed_steps: [.steps[] | select(.conclusion=="failure") | .name]}'
   ```

4. If the same job + step failed and the failing code path has no overlap with the PR diff, classify the GHA check as `EXISTING_MAIN_FAILURE`.

### 1c — Otherwise

For any failing check where 1a/1b did not classify it as `EXISTING_MAIN_FAILURE`, continue to Step 2.

## Step 2 — Check for Active CI Incidents and Infrastructure Errors

### 2a — Active CI Incidents

Call a read-only Slack MCP tool (`slack_search_channels`, `slack:fetch_slack_thread`, or equivalent message search) to check `#dev-help` for unresolved incidents in the past 24 hours. If the tool is unavailable, skip this sub-step and proceed to 2b. If an active incident matches the failure pattern, classify as `INFRASTRUCTURE_FAILURE` and record the incident thread URL in the report. Do not post to Slack.

### 2b — Infrastructure / Dependency Error Patterns

Scan the CI error output for these patterns. If ANY match, classify as `INFRASTRUCTURE_FAILURE`.

**Bazel External Dependency Fetch Errors:**

- `"An error occurred during the fetch of repository"`, followed by the repository name (`'maven'`,
  `'sqldelight_maven'`, `'detekt_cli'`, or a canonical name such as `'rules_jvm_external++maven+maven'`)
- `"Error downloading ["`, Bazel's download error followed by the URL (application logs such as
  `Error downloading from …` or `Error downloading file:` don't match)

Exception: if the repository or artifact that failed is one whose inputs a commit under test changed
(`MODULE.bazel`, `MODULE.bazel.lock`, a `*maven_install.json` lock file, or a repository rule in a
`.bzl` / `BUILD.bazel` file), e.g. a checksum mismatch or a 404 for a newly pinned version, treat it as
`CODE_RELATED` instead of `INFRASTRUCTURE_FAILURE`. An unrelated edit to those files doesn't make a
fetch failure for a different repository a code problem.

**CI Infrastructure Errors:**

- Docker/container: `"docker"`, `"OCI runtime"`, `"no space left on device"`
- Network: `"Connection refused"`, `"Connection timed out"`, `"UnknownHostException"`
- Buildkite agent: `"agent lost"`, `"job exceeded timeout"`
- Validate Skills verifier setup: for `verify-skills / Validate Agent Skills`, classify verifier crashes before skill parsing as `INFRASTRUCTURE_FAILURE` when shared validation files are missing (for example `frontmatter_allowlist.py`), unless the PR changed validation tooling.

Note: `OutOfMemoryError` and `GC overhead limit exceeded` are evaluated in Step 3 — do not classify them here.

**Prohibited Actions for Infrastructure Errors:** Do not edit `MODULE.bazel` artifact versions, hand-edit lockfiles, add `@Suppress`/`@Ignore`, or change Docker/CI configuration.

## Step 3 — Check for Flaky Failures (`FLAKE`)

Classify as `FLAKE` when the failure is intermittent and not caused by PR code changes.

**Flake Patterns:**

- Exit code 128 (git/process signal failure)
- `"job exceeded timeout"` (Buildkite job timeout)
- `"OutOfMemoryError"` / `"GC overhead limit exceeded"` — classify as `INFRASTRUCTURE_FAILURE` if an active Slack incident matches or the same pattern appears across multiple pipelines; otherwise classify as `FLAKE`
- `"Communications link failure"` — classify as `FLAKE` if isolated to one job
- `"agent lost"` (Buildkite agent eviction)
- Test annotated with `@Unstable`
- Failure in a test file completely unrelated to the PR diff with no deterministic stack trace

**Deterministic failures that can look flaky — classify by evidence:**

- A test that failed on **every** attempt (Datadog retry count > 1, all failing) is
  **deterministic** — re-evaluate as `CODE_RELATED`.
- A single failed attempt with no retries is **not** evidence of flakiness — some jobs (GitHub
  Actions, or Buildkite before retries are recorded) only ever record one attempt for a real
  failure. Do not infer `FLAKE` from a low or absent retry count; fall through to the PR-relevance
  checks (Step 4). Only a test that **passed on a retry**, or matches a known flake pattern above,
  is genuinely intermittent.

**Cross-Pipeline Re-Evaluation:** Before finalising a `FLAKE` classification, check whether the same error signature appears in 2+ pipelines. If so, re-evaluate in order: `CODE_RELATED` (if explained by the diff) → `INFRASTRUCTURE_FAILURE` (if shared infra signals) → `FLAKE` (only if none of the above). Prefer `low` confidence when multiple pipelines show the same error.

## Step 4 — Assess PR Relevance (`CODE_RELATED`)

Compare the failure against the PR diff. When in doubt, default to `CODE_RELATED`.

**Classify as `CODE_RELATED` when:**

- Compilation errors in files modified by the PR or directly depending on them
- Detekt or lint errors in files modified by the PR
- Test failures in directly related code (same file, importing the changed code, or imported by the changed code)
- Test failures whose name/suite/module corresponds to a changed file (e.g. `BrandPromotionsApiTest` failing when the PR changes `BrandPromotionsQueries.kt`) — a name match is strong evidence of `CODE_RELATED`
- `projectHealth` failures caused by dependency changes in the PR
- Bazel dependency linter failures (disallowed cross-service or api dependency; see `tools/dependency_linter/`)
- Import/export errors caused by refactoring in the PR
- Type mismatches introduced by changes in the PR
- String resource errors if the PR touches `.properties` files
- Proto buf lint errors if the PR adds or modifies `.proto` files
- Any failure not covered by categories 1–3 (default)

**Tie-Breaker Rules:**

1. Failure exists on main AND on the PR → `EXISTING_MAIN_FAILURE`
2. Matches known flake pattern AND code-related files changed → `FLAKE` (pattern takes precedence) — **unless a failing test's name/suite/module matches a changed file, in which case the name match wins → `CODE_RELATED`** (consistent with `classify-ci-failure`, where a name match is never overridden by retry/flake signals)
3. Infrastructure mixed with code errors → classify based on the _first_ failure in the log
4. Insufficient evidence → default to `CODE_RELATED`

## Step 5 — Emit Datadog Metric

After classifying, emit a count metric via the Datadog Metrics API. If both `DD_API_KEY` and `DATADOG_API_KEY` are absent, skip and note in the report.

Emit one metric point per failing in-scope pipeline. Substitute values from the classification step before running: set `CLASSIFICATION` to the classification string (e.g. `CODE_RELATED`), `CONFIDENCE` to `high`, `medium`, or `low`, and `PIPELINE_NAME` to the pipeline name (e.g. `backend-unit-tests`). Do not send the literal strings `<classification>`, `<confidence>`, or `<pipeline-name>`.

```bash
CLASSIFICATION=CODE_RELATED
CONFIDENCE=high
PIPELINE_NAME=backend-unit-tests

curl -s -X POST "https://api.datadoghq.com/api/v1/series" \
  -H "Content-Type: application/json" \
  -H "DD-API-KEY: ${DD_API_KEY:-$DATADOG_API_KEY}" \
  -d "{\"series\":[{
    \"metric\":\"backend.ci.failure.classification\",
    \"points\":[[$(date +%s),1]],
    \"type\":\"count\",
    \"tags\":[
      \"classification:${CLASSIFICATION}\",
      \"confidence:${CONFIDENCE}\",
      \"repo:backend\",
      \"is_main:false\",
      \"pipeline_name:${PIPELINE_NAME}\"
    ]
  }]}"
```

## Step 6 — Emit Report

**Emit `.reviews/diagnose-pr-build-failure.md`** with:

1. `commit_sha` — the PR HEAD commit SHA that triggered the failing CI build
2. `classification` — one of the four categories
3. `confidence` — `high`, `medium`, or `low`
4. `per_pipeline` — each failing pipeline's classification, source (`bk` or `gha`), and one-line reason
5. `evidence_bullets_md` — 2–5 markdown bullets summarizing key evidence
6. `affected_files` — files involved (comma-separated, or empty)
7. `primary_error` — single representative error message
8. Summary of PR changes — what files/modules the PR touches
9. Slack incident thread URL — if Step 2a found a matching incident; omit this field if Slack was unavailable or no incident matched

Do not post to Slack.

## Step 7 — Staleness Check

Verify that the PR branch HEAD matches the commit SHA that triggered this run. If they differ, the failure was on an **old commit** — **do not remediate** (no fixes, no retries). CI will re-run on the new HEAD. Halt here.

## Mixed Classifications and Mixed Sources

`per_pipeline` can vary along two axes simultaneously:

- **Classification**: different failing checks may be classified differently (e.g. one `CODE_RELATED`, one `FLAKE`).
- **Source**: failing checks may come from both Buildkite and GitHub Actions in the same report.

Handle each failing check independently in Step 8. Order of operations:

1. **`CODE_RELATED` first** — fix the underlying code issue. A single code fix may resolve multiple failing checks across both sources (e.g. a missing import that fails both a Buildkite test and a GHA verify-skills run). Push once, then re-check both check sets after CI re-runs.
2. **`FLAKE` retries** — dispatch retries for every flaky check (BK + GHA) per the per-source retry steps in Step 8's `FLAKE` section. Retries for **distinct** checks can be dispatched in parallel, **except** multiple GHA jobs that share the same `run_id` (e.g. a matrix workflow): serialize those, because each `gh run rerun` bumps `run_attempt` for the whole run and concurrent reruns on one run conflict.
3. **`EXISTING_MAIN_FAILURE` / `INFRASTRUCTURE_FAILURE`** — no retry; update the PR classification comment per check.

Step 8's remediation summary must enumerate the action taken for **each** failing check, not just the highest-priority one.

## Step 8 — Remediate

**If every failing check is `EXISTING_MAIN_FAILURE`**, run only the `EXISTING_MAIN_FAILURE` block below — do not attempt `CODE_RELATED` fixes, retries, or other remediation.

When checks have mixed classifications, remediate each check **only** according to its own `per_pipeline` classification. Never apply `CODE_RELATED` fixes to a check classified as `EXISTING_MAIN_FAILURE`, even if another check on the same PR is `CODE_RELATED`.

### `CODE_RELATED`

**Scope Assessment:** Post a PR comment and halt (do not fix) if the fix would require **any** of:

- Editing more than 3 files
- Non-mechanical changes (logic refactoring, API/proto signature changes, test rewrites)
- Changes to files not touched by the PR author
- Low confidence classification with meaningful regression risk

Comment format (post via `submit_pull_request_review`):

```text
CI failure requires non-trivial changes that are out of scope for auto-fix.

**Failure**: <one-line root cause>
**What needs to change**: <concise description of the fix required>

Please address this manually.
```

**Scope of changes:** Only modify files that are part of the PR (`git diff --name-only $merge_base..HEAD`). Exception: adding or editing a test file that directly tests a changed file.

**Fetching additional logs.** If `primary_error` and `evidence_bullets_md` are not detailed enough to fix the issue, pull more log lines from the failing check's source:

- **Buildkite** (`source: bk`): use the `get_buildkite_logs` MCP tool scoped to the failing `job_id`, and `get_buildkite_annotations` for pipeline-level annotations.
- **GitHub Actions** (`source: gha`): use the `gh` CLI:

  ```bash
  # Failed-step log lines for THIS job only — scope with --job so a multi-job run
  # (e.g. a matrix) doesn't mix unrelated failures into primary_error.
  gh run view --job=<job_id> --log-failed

  # Full log for a single job (mirrors get_buildkite_logs scope)
  gh run view --job=<job_id> --log
  ```

**Fix Strategies by Failure Type:**

_Compilation Errors:_

1. Read the failing file and understand the error
2. Fix — add missing imports, correct types, update method signatures
3. Verify compilation: run `bazel build //<module>/... --config=remote_cache` (see `run-bazel`).
4. Run tests: run `bazel test //<module>/... --config=remote_cache` (see `run-bazel`).

_Detekt / Lint Errors:_
Delegate to `.agents/skills/fix-detekt/SKILL.md` for the full workflow. Quick path: fix the code (do NOT add `@Suppress`), verify: run `bazel build //<module>/... --config=remote_cache` (a build step, not a test target — this also builds the Detekt lint targets under the module tree; see `run-bazel`).

_Test Failures:_

1. Read the failing test and the code under test
2. Fix the test or production code as appropriate
3. Verify: run `bazel test //<module>/... --config=remote_cache` targeting the specific test (see `run-bazel`).
4. If production code changed, also run: `bazel test //<module>/... --config=remote_cache` (see `run-bazel`).

_projectHealth / Dependency Configuration:_

1. Read the error to identify the misconfigured dependency or missing product area
2. Fix the `BUILD.bazel` deps or product area configuration
3. Verify: there is no single Bazel equivalent to `projectHealth`. Cross-service dependency rules run via `bazel build --config=deplint //<module>/...`, but only for services listed in `ENFORCED_SERVICES` in `tools/dependency_linter/config.bzl` (opt-in, not automatic). Product-area attribution runs via `bazel build //<module>/... --aspects=//bazel/kotlin:product_area.bzl%product_area_aspect --output_groups=product_area_yaml`, also opt-in/tag-gated (see `bazel/kotlin/product_area.bzl`). A plain `bazel build //<module>/...` does neither.

_String Resource Errors:_
Fix apostrophe escaping, comment formatting, or key ordering in `strings_en.properties` only — never manually edit other locale files.

_Proto Buf Lint Errors:_
Fix the `.proto` file, then rebuild: run `bazel build //<module>/... --config=remote_cache` to recompile the proto rules (see `run-bazel`).

_Bazel Build Errors:_
Delegate to [fix-bazel](../fix-bazel/SKILL.md).

_Validate Skills promptfoo failures:_
For `verify-skills / Validate Agent Skills` promptfoo eval failures, read the failing config and rubric in the job log, then update the changed skill content or skill test accordingly. Local reproduction may require the repository's skill test runner/provider setup; direct promptfoo can fail when `faire_promptfoo_provider` is unavailable.

**Pre-Submit Validation:**

1. Format: `./trunk fmt`
2. Detect changed modules: `MERGE_BASE=$(git merge-base HEAD origin/green) && git diff --name-only $MERGE_BASE`
3. Batch compile + detekt:

   ```bash
   bazel build //module1/... //module2/... --config=remote_cache
   ```

   This single build step also builds the Detekt lint targets under each module tree (see `run-bazel`).

4. Run tests (use `:test`, `:integrationTest`, or `:componentTest` per the originally failing task):

   ```bash
   bazel test //module/path:test_target --config=remote_cache
   ```

5. Verify builds: run `bazel build //module1/... //module2/... --config=remote_cache` (see `run-bazel`).
6. If validation fails and is related to your fix: fix, commit, re-run (max 3 attempts). If unrelated or 3 attempts exhausted: halt, do NOT push.
7. Commit with a descriptive message, then push. **Do not update the PR title or description.** Post a PR comment with the classification, what failed, and the fix commit SHA:

```text
CI Fix

Fixed <one-line failure> by <one-line change>.

**Classification:** CODE_RELATED (<brief reason>)
**Fix commit:** <sha>
```

### `FLAKE`

**Iterate over every failing check** classified as `FLAKE` in `per_pipeline` — there may be both a Buildkite job and a GHA run in the same report. The 2-retry cap is **per failing check**, not global; a PR with one flaky BK job and one flaky GHA run can have up to 2 retries on each. Retries for distinct checks can be dispatched in parallel; the one exception is two flaky GHA jobs sharing the same `run_id` — serialize their reruns, since each rerun bumps `run_attempt` for the entire run and concurrent reruns on one run conflict.

**For each `source: bk` entry:**

1. Call `retry_buildkite_job` with `build_url` and `job_id` (both are in `build_failure_diagnosis` output and in the original check's `link`).
2. If the job fails again on retry, call `retry_buildkite_job` one more time.
3. Do not retry beyond 2 attempts.
4. Record `job=<job-id>` and any `retry-job=<new-job-id>` in the PR classification comment.

**For each `source: gha` entry:**

1. Run `gh run rerun <run_id> --job <job_id>`, where `<job_id>` is the canonical job databaseId resolved in Step 0 (the `.id` from the jobs API, not the raw link number). This re-runs only the specific failing job (the GHA analog of `retry_buildkite_job`, which is also per-job). **Do not use `--failed`**: when multiple failing checks share the same `run_id` (e.g. a matrix workflow) `--failed` reruns every failed job in the run, including any classified as `CODE_RELATED` that should not be retried, and produces duplicate rerun calls when iterating over the per-pipeline list.
2. If the job fails again on retry, run `gh run rerun <run_id> --job <job_id>` one more time.
3. Do not retry beyond 2 attempts per `job_id`.
4. Record `run=<run-id>`, `job=<job-id>`, and `run_attempt=<n>` in the PR classification comment.

### `EXISTING_MAIN_FAILURE`

Failure predates this PR or already exists on `green`/main. **Do not modify code, retry jobs, or push fix commits.** Self-healing stops here.

Run the source-appropriate sub-step for each check classified here — the bucket can contain both `bk` and `gha` checks.

**Buildkite (`source: bk`):**

1. Confirm via `get_pipeline_build_status` with the merge base SHA (already done in Step 1a).
2. Check if the failure has since been fixed on `green`: call `get_pipeline_build_status` for the main-equivalent pipeline without a commit SHA. If green, **rebase the PR onto `green`** (`git fetch origin green && git rebase origin/green && git push --force-with-lease`) and update the PR classification comment — this re-runs CI on recovered `green`, it is not a code fix.
3. If `green` is still failing with the same signature: halt. Update the PR classification comment only. Do not attempt to fix the failure on this PR branch.

**GitHub Actions (`source: gha`):**

1. Confirm the same workflow + job/step was failing on `green` at the merge base (already done in Step 1b).
2. Check if it has since gone green — inspect the latest completed run of that workflow on `green`. The `actions/runs` API returns runs across **all** workflows, so request a page large enough that the name filter has candidates to match (a `per_page=1` request usually returns a run for a different workflow, leaving the filter empty):

   ```bash
   gh api "repos/Faire/backend/actions/runs?branch=green&status=completed&per_page=50" \
     --jq 'first(.workflow_runs[] | select(.name == "<workflow-name>")) | {id, conclusion, head_sha, created_at}'
   ```

   `first(...)` keeps only the newest matching run. If its `conclusion` is `success`, **rebase the PR onto `green`** and update the PR classification comment.

3. If it is still failing on `green` with the same signature: halt. Update the PR classification comment only. Do not attempt to fix the failure on this PR branch.

### `INFRASTRUCTURE_FAILURE`

Infrastructure failures are not fixed by retries or empty commits.

1. **Do not** call `retry_buildkite_job`, `gh run rerun`, or push empty commits.
2. **Do not** post to Slack.

For each failing Buildkite pipeline, call `get_pipeline_build_status` for the `main-` equivalent pipeline on `green` without a commit SHA (latest run). For GHA checks, inspect the latest completed run of that workflow on `green`.

- If the main-equivalent pipeline/workflow is **green**: **rebase the PR onto `green`** so CI re-runs on recovered infra. Update the PR classification comment.
- If main is **still failing** with the same infra signature: halt. Update the PR classification comment only.

### PR classification comment

When surfacing classification or remediation status on the PR, maintain **one** living comment:

1. List PR issue comments and find one whose body contains `<!-- autopilot-ci-classification -->`.
2. If found, **update** that comment via `gh api -X PATCH repos/Faire/backend/issues/comments/<comment_id> -f body=...`.
3. If not found, create a new issue comment whose body starts with `<!-- autopilot-ci-classification -->` on its own line, then the markdown content.
4. Never post a second classification comment on the same PR.

Include classification, confidence, primary error, per-check action taken (`bk`/`gha`), evidence bullets, and links to failing builds. After a new CI run, update the existing comment — do not add another.
