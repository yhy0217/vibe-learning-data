---
name: analyze-mq-failure
description: >
  Analyzes a Trunk merge-queue test run to find which PR in a batch likely broke CI: combines
  Trunk testing details, Buildkite merge-queue builds, Datadog test results, and PR diffs.
  Trigger when users say things like: "analyze the merge queue failure", "which PR broke the merge
  queue", "find the culprit PR in this MQ batch", "bisect this trunk-merge failure", or when the
  agent profile `find_culprit_for_merge_queue_errors` loads this skill. Use this skill for
  merge-queue / trunk-merge batch attribution (multiple PRs on a synthetic test branch). Prefer
  classify-ci-failure (`.agents/skills/classify-ci-failure/SKILL.md`) or fix-ci-failure (`.agents/skills/fix-ci-failure/SKILL.md`) for a single PR's CI on a normal branch; prefer
  `diagnose_build_failure` for generic Buildkite or Bazel diagnosis without merge-queue batch
  context. For main-branch CI, use fix-main-ci-failure (`.agents/skills/fix-main-ci-failure/SKILL.md`).
disable-model-invocation: true
metadata:
  id: 417c4047-06b7-40d7-b50e-004ad1b9eebe
  product_area: CI_CD
  version: 8
---

# Analyze MQ Failure Skill

## When This Skill Activates

Use this skill when:

1. An agent profile named `find_culprit_for_merge_queue_errors` is instructed to read this skill, **or**
2. The user asks to analyze a merge queue failure, identify which PR broke the batch, or explain failures for a `trunk-merge/...` test branch with multiple PR numbers.

## Expected input

- pr_numbers
- s3_key
- test_run_id
- failure_reason (optional)

## Step 0: Download data from S3

Before any analysis:

1. Use the AWS CLI to download the necessary data for later analysis from S3

   ```bash
   aws s3 cp "s3://faire-us-east-1-tools2-trunk-merge-queue-failure-data/<s3_key>" "./tmp/<s3_key>"
   ```

2. If the above command returned an error, post to the Slack channel `#f-merge-queue-agent-test` with
   details of the error message and abort the analysis.

## Step 1: Analyze the data downloaded in Step 0

Use the json file as input: ./tmp/<s3_key>

If `status` field from the json is `merged`, **SKIP** per-PR culprit analysis: mark each PR as not culprit
(with justification that the batch passed) and proceed to Step 4.

Example of a success trunk response - "status" field is "merged"

```json
{
  "action": "merged",
  "failure_reason": "string",
  "pr_numbers": [
    245312,
    245313
  ],
  "pr_numbers_in_batch": [
    245312,
    245313
  ],
  "repository": {
    "host": "github",
    "name": "backend",
    "owner": "faire"
  },
  "status": "merged",
  "target_branch": "main",
  "test_branch": "trunk-merge/pr-245312/e9ec9c4b-a321-45a0-be17-dd536bd80b28",
  "test_branch_sha": "46bf6f8",
  "test_pr_number": 245312,
  "timestamp": "2019-08-24T14:15:22Z",
  "type": "pull_request_batch.merged"
}
```

If the `status` field from the json is `canceled`, then abort.
Otherwise, proceed to the next step.

## Step 2: Classify the failure type

Before attributing the failure to any PR, classify whether the failure is caused by code changes
or is caused by PRs in front of the current batch in the merge queue, or is an infrastructure/environmental issue.

**Signals that are NOT evidence of culprit:**

Do not use any of the following as evidence that a PR is the culprit. They are common sources of
false positives.

- The test branch name contains a PR number (e.g., `trunk-merge/pr-258662/...`). Trunk always
  names the synthetic branch after the lead PR in the batch — this is a naming convention, not
  attribution.
- The test branch name contains `-bisection`. This indicates Trunk _started_ bisection for the
  batch, NOT that bisection finished and isolated a culprit. A bisection run may still be in
  progress, may itself have been canceled, or may have hit a flake. Only cite bisection if you
  can point to a completed bisection job with a concrete outcome.
- The `status` field is `failed`. The failed status is the _input_ to this analysis, never the
  conclusion. Always derive the culprit from build and test evidence, not from `status`.
- The PR happens to be in the batch. Co-occurrence is not causation.
- The `isInfraOnlyFailure` (or similar) flag in the augmented data is `false`. That flag is an
  upstream heuristic: `true` is a strong INFRA_ERROR signal, but `false` does NOT rule out infra
  and is NOT evidence for `CODE_CHANGES`. Never cite `isInfraOnlyFailure: false` as support for a
  culprit verdict.
- "These other failures are just cascading effects of the real failure." Cascade is a claim you
  must PROVE with the build graph (the downstream task/test declares a dependency on the failed
  target), not assume. Widespread failures you cannot explain are more often a shared-infra
  fingerprint (see the multi-module fingerprint check below) than a cascade.

**Check for Active CI Incidents:**

- Search Slack `#dev-help` for unresolved CI incidents in the past 24 hours. Search on the failure
  _signature_, not just generic terms: the failing job or Bazel target, the error string (e.g.
  `Remote Execution Failure`, `KSP2 execution failed`), and the affected modules/services.
- If an active incident matches the failure pattern, classify as `INFRA_ERROR` and skip to Step 4,
  marking all PRs as `is_culprit: false` with the incident thread as justification.
- Do NOT dismiss a matching incident merely because a message in the thread claims it was
  "rolled out", "fixed", or "resolved". A claimed fix only clears the current failure if you can
  confirm the fix landed on `main` (or the deploy completed) **before** the failing run's
  `test_branch_sha` / timestamp. If you cannot confirm that ordering, treat the matching incident
  as still relevant and lean `INFRA_ERROR` — a recent, same-signature incident is much stronger
  evidence than task/module overlap with a PR.

**Check for Infrastructure / Dependency Errors:**

Scan the buildkite builds and error output in the json file for these patterns. If ANY match, classify
as `INFRA_ERROR`:

- Bazel external dependency fetch errors: `"An error occurred during the fetch of repository"` (followed by the
  repository name, e.g. `'maven'`, `'sqldelight_maven'`, `'detekt_cli'`, or a canonical name such as
  `'rules_jvm_external++maven+maven'`), or Bazel's download error `"Error downloading ["` (followed by the URL;
  application logs such as `Error downloading from …` don't match). Exception: a 404 / not-found or checksum
  mismatch for an artifact coordinate or URL that a PR in the batch added or changed (in `MODULE.bazel`,
  `MODULE.bazel.lock`, a `*maven_install.json` lock file, or a repository rule in a `.bzl` / `BUILD.bazel` file) is
  direct evidence against that PR. Proceed to Step 3 with it as the leading suspect, and list any other infra
  signatures from the run in the justification. Everything else follows the `INFRA_ERROR` rule above: network errors
  during a fetch, and checksum or not-found errors for artifacts no batch PR added or changed (including ones that
  merely sit in a lock file a PR rewrote).
- Bazel remote cache or remote executor issue: `"KSP2 execution failed"`
- Remote execution / registry pull: `"Remote Execution Failure"`, `"prepare runner filesystem"`,
  `"Error pulling container"`, `"no such host"`, `"Unavailable:"`, `"ImagePullBackOff"`
- Docker/container: `"docker"`, `"OCI runtime"`, `"no space left on device"`
- Network: `"Connection refused"`, `"Connection timed out"`, `"UnknownHostException"`
- Database: `"Communications link failure"`, `"Connection is not available"`
- Resource exhaustion: `"OutOfMemoryError"`, `"GC overhead limit exceeded"`
- Buildkite agent / signal termination: `"agent lost"`, `"job exceeded timeout"`, jobs that
  terminated on a signal rather than a normal exit (`exit 255`, `exit 143`, `exit 137`,
  `"terminated"`, `"SIGKILL"`, `"SIGTERM"`, `"Killed"`). A signal-terminated job did not produce a
  code-level verdict — the process was aborted by the environment — so it is infra, not evidence
  against a PR.

**Multi-module / broad failure fingerprint:**

A single PR breaks a bounded set of files: the module(s) it edits and their direct dependents.
When the SAME failure signature (the same compile error, the same remote execution error, or the
same signal termination) fires across many _unrelated_ modules or product areas that no single PR
in the batch touches — e.g.
`backend-users`, `backend-carts`, `backend-brand-orders`, `backend-retailers`, and
`backend-payments` all failing the same way — that breadth is itself a strong infra fingerprint.
Real code errors are localized; fleet-wide symptoms come from shared infrastructure (remote
cache, remote executor, registry, agents). In this case classify as `INFRA_ERROR` unless
you can point to a concrete, localized code error that a specific PR's diff clearly explains. Do
not rescue a `CODE_CHANGES` verdict by labeling the unexplained breadth as "cascading" — see the
not-evidence list above.

**Check for check run output in the upstream PRs:**
Scan the `dependentPrData` field, which contains builds with failed jobs from the dependent PRs.
Those PRs are in front of the current batch in the merge queue.

Compare the failure patterns (failing test names, error messages, exception types) from the current
batch's build (under `buildkite` -> `builds`) against the failure patterns found in the dependent PRs' builds. If **every** failure
pattern present in the current batch also appears in at least one dependent PR's build data, classify
as `UPSTREAM_CHANGES` — the failures are inherited from upstream rather than introduced by the current
batch.

If the current batch has introduced net new failure patterns, only analyze the net new failure patterns
in the per-PR analysis in Step 3.

**Classification outcome:**

| Classification     | Meaning                                                                   | Action                                              |
| ------------------ | ------------------------------------------------------------------------- | --------------------------------------------------- |
| `CODE_CHANGES`     | Failure is caused by or directly related to PR changes                    | Proceed to Step 3 (per-PR analysis)                 |
| `COMMENT_ONLY`     | Failure is unrelated to PR changes (flaky test, environment)              | Mark all PRs as `is_culprit: false`, skip to Step 4 |
| `INFRA_ERROR`      | Failure caused by infrastructure (Docker, network, OOM, remote execution) | Mark all PRs as `is_culprit: false`, skip to Step 4 |
| `UPSTREAM_CHANGES` | Failure is caused by PRs ahead of the current batch in merge queue        | Mark all PRs as `is_culprit: false`, skip to Step 4 |

Record the classification in your analysis. For `COMMENT_ONLY`, `INFRA_ERROR` and `UPSTREAM_CHANGES`, use the
classification name and a one-sentence explanation as the `justification` in every PR's output JSON.

## Step 3: Analyze the change in each PR and correlate

**Skip this step entirely** if Step 2 classified the failure as `COMMENT_ONLY`, `INFRA_ERROR`, or
`UPSTREAM_CHANGES`. Per-PR culprit analysis runs ONLY when the classification is `CODE_CHANGES`.

### Mandatory flakiness check (per failing test)

Before attributing any test failure to a PR, you MUST rule out flakiness. Test failures in CI are
frequently flakes, and attributing a flake to a PR is the most common false positive this skill
produces.

**This check is applied per failing test, not per batch.** A batch can contain a mix of flaky
failures and real culprit failures — for example, an unrelated integration test flake plus a
genuine compile error introduced by one of the PRs. Filtering out the flakes must NOT cause you
to short-circuit the rest of the analysis. Process every failing test and every failing job
independently:

1. Enumerate every failing test and every non-test failure (compile errors, detekt, dependency
   linter, lint, proto-buf, string-resource) in the batch's build data.
2. For each failing test, run the four flakiness sub-checks below. If the test is identified as
   a flake, drop it from the attribution set and record the flake signal — but continue with the
   remaining failures.
3. Non-test failures (compile errors, detekt, dependency linter, etc.) are NEVER classified as flakes
   by this check — they are deterministic outputs of the build. Always carry them into the per-PR
   correlation step.
4. Only if ALL failing items in the batch are identified as flakes do you classify the entire
   batch as `COMMENT_ONLY` and mark every PR as `is_culprit: false`. Otherwise, proceed to the
   per-PR correlation step using the remaining non-flake failures as evidence.

Flakiness sub-checks (per failing test):

1. **Retry signal in the same build.** Inspect the buildkite job data for retry attempts on the
   failing test. If the test passed on any retry attempt within the same build, it is a flake.
2. **Historical flake rate on `main`.** Query Datadog Test Visibility for the test's failure rate
   on the `main` branch over the last 14 days. If the test has flaked on `main` in that window,
   the prior probability of a flake is high — require additional independent evidence (file
   overlap AND a stack frame inside PR-modified code) before attributing.
3. **File overlap.** If the failing test's source file and the production code it exercises have
   ZERO overlap with any PR's modified files (and no transitive import relationship to them),
   the test running in this batch is not a causal link to any PR; drop it from the attribution
   set.
4. **Known flake patterns** in the failure output: assertion timeouts, `ConditionTimeoutException`,
   `WaitException`, intermittent network or DB errors with no stack frame referencing PR-modified
   code, assertions on time-sensitive values, ordering-dependent failures.

If sub-check `(1)` holds, or `(2)` holds without strong evidence from `(3)`, or `(4)` matches,
drop that test from the attribution set with a recorded flake signal. Do not mark any PR
`is_culprit: false` solely because some failures are flakes — that determination only applies
when no non-flake failures remain.

### Per-PR correlation

Use the **filtered attribution set** from the flakiness check above — that is, every failing test
that was NOT identified as a flake, plus every non-test failure (compile errors, detekt,
dependency linter, lint, proto, strings). If the filtered set is empty (every failure was a flake),
skip directly to Step 4 and mark every PR `is_culprit: false` with the flake summary as
justification.

For each pr_number in the pr_numbers input:

1. Get the diff to understand what changes it introduces:

   ```bash
   gh pr diff <pr_number> --name-only
   gh pr diff <pr_number>
   ```

2. Analyze failures using the data from Step 0, restricted to the filtered attribution set:

   - From the json data in Step 0, identify which builds and tests failed and look for patterns
     (e.g., specific endpoints, components). Ignore any failing test that was dropped as a flake.
   - For each buildkite build in the json file, pay special attention to these fields:
     `annotations`, `state`, `failing_jobs`
   - For each job in the `failing_jobs`, pay special attention to these fields:
     `job_name`, `datadog_failed_tests`, `job_log`.
   - Use `job_log` to determine if there are any compile errors, and use `datadog_failed_tests`
     to check for any failed tests (excluding tests dropped as flakes).

3. Correlate the findings from Step 2 with the changes introduced by each PR:

   - Review the PR changes (e.g., files modified, lines changed) and see if they align with the areas implicated by the failures.

   A PR is considered a culprit when:

   - Compilation errors in files modified by the PR or directly depending on them
   - Detekt or lint errors in files modified by the PR
   - Test failures in directly related code (same file, importing the changed code, or imported by the changed code)
   - Dependency configuration failures caused by `BUILD.bazel` changes in the PR (missing or wrong `deps`, product area)
   - Bazel dependency linter failures (disallowed cross-service or api dependency; see `tools/dependency_linter/`)
   - Import/export errors caused by refactoring in the PR
   - Type mismatches introduced by changes in the PR
   - String resource errors (ordering, comments, apostrophes) if the PR touches `.properties` files
   - Proto buf lint errors if the PR adds or modifies `.proto` files

   Look for logical or semantic merge conflict between the PRs. Some examples of common causes for such conflicts:

   - Check if one PR altered a function or API signature that the other PR is attempting to call
   - Look for database schema changes (such as renamed columns or dropped tables) colliding with newly added queries
   - Check if any dependency upgrades removed features relied upon by the other PR's code
   - Check if Bazel configuration changes can cause other PRs to miss a target
   - Check if any global configurations or environment variables were modified in a way that breaks the other PR's assumptions

4. Based on your analysis, identify if this pr_number is likely responsible for the failure. Output a clear recommendation with the pr_number and a brief justification for your choice.

### Confidence rubric

Pick the LOWEST tier whose criteria you can meet. Do not promote a verdict to a higher tier
without the evidence the tier requires.

- `high`: The PR introduces a compile error, detekt violation, or dependency linter failure in a
  file the PR modified; OR a failing test's stack trace names a symbol the PR modified; OR a
  string-resource / proto-lint error in a file the PR touched.
- `medium`: The failing test's source file or a direct production dependency of it appears in the
  PR's diff, the flakiness check above passes, AND the failure pattern is consistent with the
  change (e.g., assertion message references behavior the PR altered).
- `low`: A plausible semantic link exists (e.g., the PR touched a shared config or a transitively
  imported file) but there is no direct file overlap with the failing test or its production
  dependency.

If the evidence does not meet the `medium` bar, default to `is_culprit: false`. Surfacing an
uncertain culprit is worse than surfacing none — humans triage an unknown batch easily, but they
trust and act on a `true` verdict.

### Pre-submission self-check

Before producing the output JSON for any PR, answer each question. If any answer is "no",
revise the verdict before continuing.

1. Did I infer anything from the branch name (PR number in the path, `-bisection` suffix, etc.)?
   If yes, remove that reasoning.
2. For every `is_culprit: true` verdict: do I have a concrete file-overlap or symbol-level link
   to the failure, AND did the flakiness check rule out flake?
3. For every `confidence: high` verdict: does the evidence match the `high` row of the rubric
   exactly?
4. Is each `justification` specific enough that a reviewer reading only the JSON could verify it
   against the build logs in under two minutes?
5. Did I attribute a `CODE_CHANGES` failure while the SAME signature also hit multiple unrelated
   modules/services, or while jobs were signal-terminated (exit 255/143/137), or while a
   same-signature `#dev-help` incident was open? If so, did I justify `CODE_CHANGES` with a
   concrete, localized code error rather than by calling the breadth "cascading"? If not,
   reclassify as `INFRA_ERROR`.
6. Did I cite `isInfraOnlyFailure: false` (or any "not infra" flag) as support for a culprit
   verdict? If yes, remove it — that flag is not evidence for `CODE_CHANGES`.

## Step 4: Upload analysis results to S3

> **This step is MANDATORY and ordered. Do not skip it and do not reorder it.** Even when the
> analysis is trivial (batch merged, infra error, upstream failure), you MUST write one result
> file per PR, run the upload script, and report the upload outcome in Slack. Emitting a JSON blob
> to stdout is NOT a substitute for writing the per-PR files in item 1 — the upload script reads the
> files on disk, not stdout.
>
> The required order is: **(4) write files + upload → (5) post Slack**.
> Never post the Slack summary before attempting the upload, because the Slack message must contain
> the real upload result.

1. For each pr_number, save the json analysis as a json file locally to `.tmp/mq_failure_analysis/<test_run_id>/<pr_number>.json`.
   (Note the leading dot: results go in `.tmp/`, which is a different directory from the `tmp/`
   download location used in Step 0.) Write exactly one file per pr_number in the `pr_numbers`
   input — the count of files you write MUST equal the count you pass to the upload script below.

   Example output (a PR is likely the culprit)

   ```json
   {
     "pr_number": 245311,
     "is_culprit": true,
     "justification": "Integration test FooTest fails on DbBar migration touched only in this PR; Datadog shows FooTest failing on the merge-queue Buildkite job for the batch SHA.",
     "confidence": "high"
   }
   ```

   Example output (a PR is not the culprit)

   ```json
   {
     "pr_number": 245311,
     "is_culprit": false,
     "justification": "Trunk test run SUCCEEDED and all merge-queue Buildkite builds from statusChecks passed for the batch SHA; no failing batch to attribute.",
     "confidence": "high"
   }
   ```

2. Upload the folder of json results to S3 using the AWS CLI.

   Use the bundled upload script.
   Pass the `test_run_id` and the number of PRs in the input `pr_numbers`. The script verifies that
   the local JSON file count matches the expected count, recursively uploads only `*.json` files,
   and verifies every uploaded object with `head-object`.

   ```bash
   .agents/skills/analyze-mq-failure/scripts/upload_analysis_results_to_s3.sh \
     "<test_run_id>" \
     <number of PRs in pr_numbers>
   ```

   Wait until the script finishes and collect BOTH its stdout and stderr. The script communicates
   its outcome through its exit code; branch on it explicitly:

   | Exit code | Meaning                                                  | What you must do                                                                                      |
   | --------- | -------------------------------------------------------- | ----------------------------------------------------------------------------------------------------- |
   | `0`       | `S3_UPLOAD_OK` — all files uploaded and verified         | Record success and the count. Proceed to Slack with `S3 upload result: success`.                      |
   | `3`       | `NOT_READY` — results dir missing or file count mismatch | Write any missing `<pr_number>.json` files, wait 3 seconds, and re-run the script. Do NOT give up.    |
   | `1`       | `S3_UPLOAD_FAILED` / `S3_VERIFY_FAILED` — real AWS error | Treat the upload as FAILED. Capture the script's stderr verbatim and include it in the Slack message. |
   | `2`       | Usage / argument error                                   | Fix the arguments (test_run_id and integer count) and re-run.                                         |

   The script writes every failure message to **stderr** and only the success line to stdout, so
   the failure reason is always present in the agent log. You MUST capture that stderr text — never
   report a failed upload without quoting the script's error output.

   Do not proceed to post the Slack message until the script has either returned `0` (success) or
   `1` (a genuine, captured failure). A `3` (NOT_READY) is never a terminal state — keep retrying
   until the file count matches.

## Step 5: Post summary to Slack

Post a summary to the Slack channel `#f-merge-queue-agent-test`. The `*S3 upload result*` line
is REQUIRED and must reflect the actual exit code from the upload script in Step 4 — never omit
it and never assume success. On a failed upload (exit `1`), paste the captured stderr into
`<s3_error_message>`; on success (exit `0`), set `<is_success>` to `success`.

```text
Analysis result for merge queue test run:
• *PRs:* <pr_numbers>
• *Test Branch:* <test_branch>
• *Test Branch Sha*: <test_branch_sha>
• *S3 upload result*: <is_success>, <timestamp>, <s3_error_message>

<Analysis result for each pr_number>
```

A Slack message that omits the `*S3 upload result*` line is invalid — the line exists so a human
can immediately see whether the per-PR results actually landed in S3.

Analysis result format for each pr_number in the Slack message:

Fields:

- **pr** — The GitHub PR link.
- **is_culprit** — `true` or `false`: whether this PR is likely responsible for the **failed** batch.
- **justification** — Brief evidence (e.g., failing tests, compile errors, file overlap with failures).
- **confidence** — `high`, `medium`, or `low`.

Rules:

- Use markdown formatting (angle-bracket links, backticks for code, `*bold*` for section labels).
- The `justification` field must cite concrete evidence:
  - For `is_culprit: true`: name the specific failing test or compile error AND the specific
    file or line in the PR's diff that explains it.
  - For `is_culprit: false` after a failed batch: name what you ruled out (e.g., "test X has
    12% flake rate on `main` over 14d", "no file overlap with PR diff", "same failure observed
    in `dependentPrData` build #123 ahead of this batch").
- Justifications that only restate the input (`status: failed`, branch name, `bisection ran`)
  are invalid — reject the draft and produce a new one with concrete evidence.
