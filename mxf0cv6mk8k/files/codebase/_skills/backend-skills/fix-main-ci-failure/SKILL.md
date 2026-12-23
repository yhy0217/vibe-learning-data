---
name: fix-main-ci-failure
description: >
  Classify a backend CI failure on main and remediate it: revert the commit that broke main and
  optionally stack a re-land PR with a fix, retry a flaky job, or do nothing for infrastructure
  and existing failures.
  Scope: Buildkite pipelines matching main-backend-*.
disable-model-invocation: true
metadata:
  id: b8c4d5e6-f7a8-9b0c-1d2e-3f4a5b6c7d8e
  version: 9
  product_area: CI_CD
---

# Main Branch CI Failure

## Inputs

- **commit_sha**: the failing commit on main. If missing, use the commit of the `buildkite_url` build.
- **buildkite_url**: the failing Buildkite build.

## Rules

- Open a revert PR, then optionally a re-land PR stacked on top. Never merge them.
- Never resolve revert conflicts.
- Never edit `MODULE.bazel` versions, lock files, dependency constraints, Docker files, or CI config.
- Never add `@Suppress`, `@Ignore`, or `@Disabled`.
- Never push empty commits.
- Never post to Slack. You may read `#dev-help`.

## 1. Get the failure

1. Get the parent commit: `git rev-parse "<commit_sha>~1"`.
2. Call:

   ```text
   build_failure_diagnosis(repo="backend", branch="main", commit=<commit_sha>, comparison_commit=<parent_sha>)
   ```

3. Keep only pipelines matching `main-backend-*`. Skip slugs that end in `-trigger` or contain `e2e`.
4. If no pipelines are left, go to step 6 and stop.
5. For test failures, call `get_datadog_tests_by_commit` with `<commit_sha>` to get stack traces.

## 2. Classify each failing pipeline

Use the first classification that fits.

1. **`EXISTING_MAIN_FAILURE`**: the same job fails with the same error on `<parent_sha>` (`get_pipeline_build_status`, `exact_match: true`).
2. **`INFRASTRUCTURE_FAILURE`**: `#dev-help` has an open incident from the last 24 hours that matches, or the error contains one of:
   - `An error occurred during the fetch of repository` or `Error downloading [`, unless the commit changed `MODULE.bazel`, a lock file, or a repository rule for that repository
   - `OCI runtime`, `no space left on device`, or a Docker error
   - `Connection refused`, `Connection timed out`, or `UnknownHostException`
   - `OutOfMemoryError` or `GC overhead limit exceeded` in more than one pipeline
3. **`FLAKE`**: exit code 128, `job exceeded timeout`, `agent lost`, `OutOfMemoryError` in one job, `Communications link failure` in one job, a test marked `@Unstable`, or no link to any recent commit.
4. **`CODE_RELATED`**: the failure is in code, tests, or build files that a recent commit changed. Use **`GREEN_GREEN`** instead when two PRs fail only together.

## 3. Find the breaker

Only for the first pipeline classified `CODE_RELATED` or `GREEN_GREEN`. List any others in the report.

1. Walk back `git log --first-parent --format=%H -20 "<commit_sha>~1"`. For each SHA, call `get_pipeline_build_status(<pipeline>, <sha>)`. Use only `exact_match: true` results.
2. Stop at the first build where the job passed or failed with a different error. That build is the boundary.
3. The breaker is the oldest commit after the boundary that fails with the same error. For `GREEN_GREEN`, use the later of the two PRs.
4. Go to step 6 and stop if:
   - there is no boundary within 20 commits,
   - a commit between the boundary and the breaker has no `exact_match: true` build, or
   - you are not sure which commit is the breaker.

## 4. Check for an existing PR

1. Search open and merged PRs whose head branch starts with `revert/<breaker-sha-short>`, or whose title starts with `Revert "<breaker PR title>"` and that were opened after the breaker merged. Use the GitHub MCP tools; fall back to `gh pr list --state all --search <term>`.
2. If one is open or merged, link it in the report, go to step 6, and stop.

## 5. Act

- **`EXISTING_MAIN_FAILURE`** and **`INFRASTRUCTURE_FAILURE`**: do nothing.
- **`FLAKE`**: call `retry_buildkite_job` with the job's `build_url` and `job_id`. Retry at most twice.
- **`CODE_RELATED`** and **`GREEN_GREEN`**: open a revert PR. If a fix is clear from the error, stack a re-land PR with the fix on top.

### Revert

1. Set `<revert-branch>` to `revert/<breaker-sha-short>`. If it exists on the remote, add `-2` (or the next free number).
2. Revert the breaker:

   ```bash
   git fetch origin main
   git checkout -B main origin/main
   git revert --no-commit <breaker-sha>
   ```

3. If `git revert` stops on conflicts, run `git revert --abort`, go to step 6, and stop.
4. Commit: `git checkout -b <revert-branch> && git commit -am "Revert \"<breaker PR title>\" (#<breaker PR number>)"`.

### Re-land (optional)

Only if a fix is clear from the error.

1. Set `<reland-branch>` to `reland/<breaker-sha-short>`. If it exists on the remote, add `-2` (or the next free number).
2. Re-apply the breaker on top of the revert: `git cherry-pick --no-commit <breaker-sha>`.
3. Apply the fix.
4. Run `./trunk fmt`, then `bazel build` and `bazel test` with `--config=remote_cache` for the changed modules. If they fail, run `git reset --hard`, delete any new files your fix created, and skip the re-land.
5. Stage the cherry-picked files and the files your fix changed, then commit: `git checkout -b <reland-branch> && git commit -m "Re-land <breaker PR title>"`.

### Submit

1. Repeat [Check for an existing PR](#4-check-for-an-existing-pr). If it says to stop, do not push.
2. Submit: stack the revert and re-land branches with the `gh-stack` skill, with the re-land PR based on the revert branch, and open the PRs ready for review, not as drafts.
3. In the revert PR body, include:
   - the full breaker SHA and its PR
   - the failing build link
   - the failing job and error line
   - one sentence on how the breaker causes the failure
4. Mark the revert PR urgent. Request the breaker's author as reviewer (`git log -1 --format='%ae' <breaker-sha>`). Do not assign them.
5. If there is a re-land PR, include in its body:
   - that it must not merge before the revert
   - one sentence on what the fix changes
6. Request the breaker's author as reviewer on the re-land PR. Do not assign them.
7. If there is a re-land PR, link each PR from the other's body.

## 6. Report

Always run this step, including when you stopped early.

1. Send one metric per failing pipeline. If `DD_API_KEY` and `DATADOG_API_KEY` are both missing, skip this.

   ```bash
   CLASSIFICATION=CODE_RELATED
   CONFIDENCE=high
   PIPELINE_NAME=main-backend-core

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
         \"is_main:true\",
         \"pipeline_name:${PIPELINE_NAME}\"
       ]
     }]}"
   ```

2. Write `.reviews/diagnose_main_build_failure.md` with:
   - the failing pipeline, job, and error line
   - the classification and confidence (`high`, `medium`, or `low`)
   - the breaker and boundary, if any
   - the action taken, or why you stopped, with a link to any existing revert
   - the `#dev-help` incident link, if any
