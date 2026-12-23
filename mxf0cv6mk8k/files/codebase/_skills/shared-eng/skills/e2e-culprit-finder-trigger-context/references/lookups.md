# Intake lookups

Details for the steps in [`SKILL.md`](../SKILL.md). The decision rules stay in `SKILL.md`; this
file says where to look and what to record.

## Special requests

- **Links.** Resolve every link through the E2E and Buildkite MCPs instead of trusting its text: a
  Test Tracker run page, a Buildkite build (its `meta_data` `dd_tags.e2e_project` and
  `dd_tags.repo_under_test`; the pipeline slug is not the project), or a Datadog monitor link (its
  URL-encoded `group` holds `@e2e_project:<project>` and
  `@git.repository.id_v2:github.com/faire/<repo>`).
- **Repo-only alert:** names a repo but no project, commit, run or build (the
  `validation-e2e-pipelines` monitor groups by repo only). Not an `error`: find the failing
  pipelines first.
  - In Datadog CI or Buildkite, list the last 60 minutes of `main` runs of
    `main/<repo>/e2e-<name>` and `smoke-test/<repo>/e2e-<name>`. A pipeline is failing when more
    than half of its runs failed and at least two did.
  - From each failing pipeline's newest failed build, take `e2e_project` and `repo_under_test`
    (`meta_data` `dd_tags`; the pipeline name is not the project) and the run type.
  - Save them (name, project, run type, build URL, SHA, failed and total runs) as
    `failing_pipelines` in `intake-lookups.json`.
  - One failing project: continue as that project's unpinned alert. Several: continue with the one
    with the most failed runs (tie: earliest failing build); report the others as not investigated.
  - None failing: follow [Alert status lookups](#alert-status-lookups) on the repo's latest runs.
- `sandbox_startup`: the message names a sandbox (an id such as `sb_123`, a `faire-sandbox-<id>`
  namespace, or a name) with a startup, acquisition, heartbeat or failed-service problem, and no
  failing tests. A sandbox startup failure is not a test failure: failing tests make it `main` or
  `smoke`, even if the message mentions a sandbox. Take `sandbox_id`, the Sandman `heartbeat`,
  `failed_services`, `datadog_logs_url`, and the Buildkite build that failed to get the sandbox as
  `trigger_from`. A sandbox you can't identify is `error`: record the missing sandbox id.
- **Re-triggered alert:** a reply saying `Status changed to Triggered` in an alert's thread is a
  request. Take repo and project from the parent alert; `request` is the reply's permalink and
  `thread_ts` is the parent's `ts`. Save this bot's earlier outcome in the thread as `prior_run`:
  context, not a verdict.
- A message that reports no failure (a thread reply that is not a re-trigger, chatter, a resolved
  or passing notice, or this bot's own reply) is not a request: return `rejected`.

## Resolve the repos

For entry points without `resolved`, locate each checkout. Compute the sibling directory of this
git toplevel (shared-eng's parent, or `/workspace` when that fails), then list the five repo
names — no path placeholders:

```bash
parent="$(dirname "$(git rev-parse --show-toplevel 2>/dev/null)")"
parent="${parent:-/workspace}"
for name in shared-eng frontend backend crafting-terraform platform-configs; do
  ls -d "$parent/$name" "/workspace/$name" "$HOME/faire/$name" "$HOME/$name" 2>/dev/null
done
```

A hit is a directory that contains `.git`. First hit per name wins. Map hits to `resolved`:

| `resolved` field                      | Directory name                                |
| ------------------------------------- | --------------------------------------------- |
| `shared_eng_path`                     | `shared-eng`                                  |
| `repo_to_bisect_path`                 | `repo`, or `frontend` when `repo` is `all`    |
| `repo_test_code_path`                 | `frontend` (E2E test code for both app repos) |
| `repo_backend_path`                   | `backend`                                     |
| `infra_repo_paths.crafting_terraform` | `crafting-terraform`                          |
| `infra_repo_paths.platform_config`    | `platform-configs`                            |

Do not fetch or check out any repo in intake. CI's `resolve_repos.py` already performs bounded,
non-interactive fetches. For every other entry point, use a local ref when present; otherwise
record the gap and read commits and PRs through the runtime's GitHub integration.

Write `resolved` to `<artifacts_path>/repo-resolution.json`, including `inputs` (`repo_type`,
`commit_sha`, `branch`, `e2e_project`, `trigger_from`, `artifacts_path`, `run_id`). Set `run_id`
once, from `python3 <shared_eng_path>/faire-agentic-workflows/e2e-ops/scripts/workflow_inputs.py`;
CI's `resolve_repos.py` sets it the same way. Null an infra path that is not on disk, and leave a
missing app path empty. `repo_to_bisect_path` is only the initial investigation/default path; when
`repo` is `all`, a `backend-culprit` uses `repo_backend_path`.

When `repo` is `all`, call `e2e:fetch_test_bisect_context` for both frontend and backend and reason
over the union. For unpinned Slack requests, defer this until the status check finds current
failures. Pass `runType: SMOKE_TEST` for smoke (the default, `DEFAULT`, finds only the main run).
Never call it for `sandbox_startup`, which has no tests.

## Alert status lookups

For every unpinned alert, check the window even when the latest build passed. Experiment
assignments can produce green runs during an ongoing regression.

1. Read all matching repo/project/branch/environment/run-type results through Test Tracker,
   Buildkite or Datadog CI. Cover the alert's absolute window (default: 60 minutes before the
   trigger) through the status check, including pagination and same-commit reruns.
   Exclude unusable results under intake's "No usable results".
2. Count build outcomes, then verify final test outcomes in the newest completed failed run.
   Check exact suite/method/group and jail history. Use `fetch_latest_e2e_test_runs` with
   `e2e_project`, `branch` and `after_commit=<failing SHA>` for main; use smoke history for smoke.
3. Hard failures in two or more completed runs are recurring, even with intervening passes.
   Unless steps 4–5 apply, return `investigate`: use the newest completed failing run with
   unresolved tests as `evidence_commit`, and record the latest run separately as `latest_run`.
   Keep older signatures; build counts alone neither identify a culprit nor justify buckets.
   A regressed project (see [Project-level check](#project-level-check)) also returns `investigate`.
4. For recurring failures, return `recovered` only after every affected test/group has three clean
   consecutive completed matching runs after its last hard failure, or verified mitigation in
   this environment followed by exact-test passes. Skips, jail, missing tests and retry-only
   passes are not clean passes.
   Record mitigation time and evidence; a promise or undeployed fix is insufficient.
5. If step 4 is met, `recovered` wins. Otherwise, a jail covering every recurring test with no
   post-jail hard failure permits `no-real-failures`; report mitigation, not recovery.
   All other recurring failures stay unresolved: return `investigate`, even after one green run.
   Also use `no-real-failures` when no hard failures were observed in the checked scope.
   Flaky-only outcomes neither create hard failures nor justify reverting or re-jailing.

Unchecked history needs lookup. Follow the shared
[transient lookup retry policy](../../e2e-culprit-finder-orchestrator/references/retries.md).
After retries and alternate sources fail, return `error` only when no independently verified
current failure bucket can proceed. Otherwise retain `investigate` for those buckets and record
the missing history on the affected project bucket. Do not claim recovery or complete history.
These status rules do not change action gates or authorize live setting changes.

In `intake-lookups.json`, save `alert_window` (`from`/`to`), `recent_runs` (SHA, build URL,
completion time, state, project counts), `latest_run`, `recurring_failures` (identities/signatures),
exact-test and jail observations, recovery evidence and why `evidence_commit` was selected.
Every bucket test needs a verified completed run where all its attempts failed.

## Project-level check

A project can regress while no single test fails twice: a settings or experiment change, a service
the environment does not run, or routing makes different tests fail in different runs. Test Tracker
owns the rule and records it as a `PROJECT` regression: read that record, never recount runs. Run
this for every unpinned alert.

1. Call `e2e:fetch_e2e_regressions` with `repo`, `e2e_project`, `run_type` (`SMOKE_TEST` for smoke,
   else `DEFAULT`) and `scope: PROJECT`. The row is the reserved test: suite `Project`, method
   `Intermittent failures across tests`, no group, no owner. A Fairey post for it is a lead; this
   call is the check. If the call still fails after intake's retries, save `project_regression`
   with `regressed: null` and the error. An `investigate` from the exact-test rules still stands;
   otherwise return `error` naming the missing project-level history, never `recovered` or
   `no-real-failures`.
2. The project is **regressed** when the row is `STILL_REGRESSED`. Its window is `firstFailedRun`,
   `lastPassedRun` and `latestFailedRun` (each with `runId` and `commitSha`) and `failedRunCount`.
   A `RECOVERED` row, or no row, means it is not regressed. A regressed row with no `lastPassedRun`
   was already failing when Test Tracker's window began: read the project's earlier completed runs
   back to its newest pass, at most 20 more. With none found, the window is unanchored.
3. A regressed project is `investigate`, even when each test failed in one run only or the latest
   run is green. Use the newest completed failing run as `evidence_commit` and record the latest run
   separately. `real_failures` is the union of the unresolved hard failures of the failed runs among
   the project's newest 20 completed matching runs, back to `lastPassedRun` at most (read them as in
   step 1 of [Alert status lookups](#alert-status-lookups)); each needs a verified completed run
   where all its attempts failed.
4. It is `recovered` only when the row is `RECOVERED` and every test in `real_failures` meets step 4
   of Alert status lookups. A jail on some tests, skips or one green run never clear a regressed
   project.
5. Save `project_regression` in `intake-lookups.json`: `regressed`, the row's `status` and
   `failed_run_count`, its `first_failed_run`, `last_passed_run` (null when the window is
   unanchored) and `latest_failed_run` (each with SHA, build URL and time) and the distinct failing
   tests of each failed run read in step 3.

## Pinned-run lookups

- Run the analysis in `e2e-culprit-finder-test-failure-context` (steps 2-6) on the run: error
  grouping, new or pre-existing, cause, nearby alerts, culprit-finder reverts and re-jails, open
  and merged reverts, later runs. If that skill handed off to you, reuse what it already verified.
  A runtime with no Slack read tool (the CI workflow) skips the Slack checks and records the gap.
- Call `e2e:fetch_e2e_results` with the supplied commit (an alert's commit counts even without a
  build link), or with `branch: main` when there is none. If it fails, read any linked Buildkite
  build and fetch its exact commit.
- Read completion from MCP metadata or exact Buildkite test jobs. Count gaps can include skipped
  or jailed tests; they do not prove a run is unfinished. For smoke without a named project,
  report the exact build's completion as project-unscoped.
- After completion, check prior failing tests with `get_flaky_jail_history` (exact
  suite/method/group, matching project/time). An existing jail and ticket are mitigation, not
  recovery or a new action. Never infer jail from counts.

## Recovery cause

Only for a `recovered` verdict. Write `recovery_cause` in `intake-lookups.json`: `kind`
(`fixed`, `flaky`, `environment` or `unknown`), a one-line `summary`, `first_failing` and
`first_passing` (SHA and time), `evidence` links and `ruled_out`.

1. Take the first failing run and the first run after it where the exact tests passed. If the
   first failing run cannot be found, the kind is `unknown`.
2. List the commits merged after the first failing commit, up to and including the first passing
   commit (local checkout, else a compare of `<failing>...<passing>` through the GitHub
   integration). A revert or fix PR in that range is `fixed`: record its URL, title and merge
   time. A change merged after the first passing commit cannot explain the recovery: put it in
   `ruled_out` with both times.
   For smoke, a merged revert counts only when pre-release runs it (failure-context step 5).
3. `flaky` needs same-code retry or repeat-run evidence: the tests passed on a retry or rerun of
   the same commit. Later passes alone show recovery, not flakiness.
4. `environment` needs affirmative evidence of a deploy, settings, infra or data change in that
   window (`e2e-culprit-finder-environment-context`).
5. Otherwise `unknown`, with `ruled_out` listing the changes checked. Never name a change as the
   cause because it merged nearby.
