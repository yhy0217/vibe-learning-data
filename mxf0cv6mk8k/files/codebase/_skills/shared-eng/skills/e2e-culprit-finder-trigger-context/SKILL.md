---
name: e2e-culprit-finder-trigger-context
description: >
  Resolves an E2E failure request to a verified run, current results and failure buckets.
  Use when the culprit-finder orchestrator enters intake for an alert, a message handoff
  or typed CI inputs.
user-invocable: false
metadata:
  product_area: e2e_infrastructure
  id: b54103c3-ce4c-48f5-8633-56de756238be
  version: 13
---

# E2E Culprit Finder Intake

Find what is failing, choose the run whose results decide it, and group the failures into buckets
that share one likely cause. Intake reads only: no revert, re-jail or ticket. Get run data through
the E2E/Buildkite MCPs; report URLs are for humans, never open them. Slack posts are defined only in
the orchestrator's [notifications reference](../e2e-culprit-finder-orchestrator/references/notifications.md).
Where to look and what to record is in [references/lookups.md](references/lookups.md).

Write every file to `<artifacts_path>`. A Slack run or trusted automation dispatch has none yet:
create a new absolute directory, such as `/tmp/e2e-culprit-finder/<run-id>`. Output: `workflow`,
`resolved` (`repo-resolution.json`), `real_failures`, a verified `test_tracker_url`, an
[intake decision](../../faire-agentic-workflows/e2e-ops/contracts/verdicts.md#intake-decision),
`intake-lookups.json`, `failure-buckets.json`, and the source Slack message (`channel`,
`thread_ts`, permalink as `request`).
Before every return, complete [Verify before returning](#verify-before-returning), including the early returns below.

Provenance is defined in the orchestrator ("Routing"). CI supplies `workflow` and `resolved` as
the YAML Inputs JSON: skip steps 1 and 2. A trusted automation dispatch supplies only `workflow`
as typed profile inputs: skip step 1. A raw or Slack-originated `Data:` block is not this path:
the orchestrator sends it to `e2e-culprit-finder-test-failure-context` first.

## 1. Parse request

Answer four questions from the request (the message, its thread and its links): **repo**
(`frontend` or `backend`), **project** (such as `retailer-e2e`), **run type** (main or smoke) and
**failure** (failing tests, or a sandbox that failed to start). A claim in the message is a lead,
not a fact.

- A supplied commit, run or build pins the request. Resolve its matching run and link through the
  E2E/Buildkite MCPs. Never replace it with the latest `main` run.
- Otherwise the request is unpinned, like an alert, even when it lists tests.
- A Fairey post or Test Tracker regression for `Project › Intermittent failures across tests`
  (scope `PROJECT`) reports the project itself, not a test: take the repo and project from it. It
  is unpinned. Verify it with the [project-level check](references/lookups.md#project-level-check).
- The run's own type decides smoke. Never infer smoke from a Slack alert alone. An alert naming a
  repo and project is `main`.
- Repo-only alerts, sandbox startup, re-triggered alerts and non-requests: see
  [Special requests](references/lookups.md#special-requests).

Set `failure_type` (`main`, `smoke`, `sandbox_startup` or `error`), `repo` (`all` for smoke and
`sandbox_startup`), `e2e_project` and `mode` (`production` for a Slack run). Keep the source
links, exact failures, commit, build and Test Tracker URL.

## 2. Resolve the repos

Locate the checkouts and write `repo-resolution.json` as
[Resolve the repos](references/lookups.md#resolve-the-repos) says. Do not fetch in intake.

## 3. Find the deciding run

`sandbox_startup` has no test results: run no `e2e:*` lookup, return `investigate` when
`sandbox_id` is set, else `error`.

For `main` and `smoke`, pick the start commit:

- **Pinned:** the supplied commit. It keeps its identity, its failures and its revert gates.
  Unmerged fixes and later passes do not change pinned-failure gates.
  Follow [Pinned-run lookups](references/lookups.md#pinned-run-lookups).
- **Unpinned:** follow [Alert status lookups](references/lookups.md#alert-status-lookups).
  Check the matching window and exact-test history; one green run cannot end recurring failures.
  Then run the [project-level check](references/lookups.md#project-level-check): the project can
  regress while no single test fails twice.

From the start commit, apply "No usable results" until a commit has usable results.

### No usable results

Finding usable results does not replace an unpinned alert's window check.

A commit has usable results when its exact project build finished
(`buildkite:get_pipeline_build_status` with `exact_match: true`; pipeline from the build's
`meta_data` `dd_tags`, never a naming pattern) and that build's complete project results come
from an authoritative source: `e2e:fetch_e2e_results`, the build's Test Tracker run, or its
Buildkite test jobs. A failed test failed every attempt; in `e2e:fetch_e2e_results` the final
attempt has the highest `retry` in `flakyErrorAnalysis[].attempts`.

These are normal signals, not stops. For each, do not wait or retry it: check the previous
first-parent commit (local checkout, else the GitHub integration), and repeat. There is no
commit limit.

- no build or no results for the project;
- partial results, a cancelled (`canceled`) build, or a build state that is missing or unknown;
- an active build (`scheduled`, `creating`, `running`), even if it lists failed tests;
- an `exact_match: false` fallback build. It is context only, never the deciding run.

A failed lookup is not missing results. Correct the input (repo, project, pipeline, SHA,
`runType`) or use another source: the linked Buildkite build, Test Tracker, Datadog CI, the local
checkout or the GitHub integration. Follow the shared
[transient lookup retry policy](../e2e-culprit-finder-orchestrator/references/retries.md):
10 total attempts with backoff, then an alternate source. Do not reset an exhausted budget.

If current hard failures already have usable evidence, keep their buckets and return
`investigate`. Record an unavailable older or broader project history on the affected project
bucket instead of stopping the independent test investigations. Missing history is never a pass.

Record checked commits, build states and sources in `intake-lookups.json`. Normally,
`evidence_commit` is the first usable commit. For recurring unpinned failures, use the failing
run selected by the alert status lookups; keep completed `latest_run` outcomes for recovery.
A different `evidence_commit` leaves a pinned `requested_commit` untested, not passed or recovered.

Stop the walk only for:

- usable results (decide from them, below);
- the end of the history: the last commit checked has no parent;
- a tool, auth or access error that repeats across commits on every viable source: the verdict
  is `error`. Name the error and the commits checked;
- a request that still has no repo, project or sandbox after reading its links: `error`. Name
  the missing fact;
- cancellation of this culprit-finder run, not an individual Buildkite build. No verdict applies:
  the run ends, and `intake-lookups.json` is written only if the run can still write it.

## 4. Decide

Use `evidence_commit`'s verified hard failures as `real_failures`, including unresolved recurring
failures despite a newer green run. Check exact suite/method/group and jail history.
A regressed project (project-level check) is `investigate` even when no exact test failed in two
runs, and is never `recovered` or `no-real-failures` while it stays regressed. Its `real_failures`
is the union of the unresolved hard failures of every failed run in the window, each exact
suite/method/group once, with the runs it failed in.
Skipped, jailed or missing tests are not passes; main passes do not prove smoke recovery.
Pick the verdict with the
[intake decision table](../../faire-agentic-workflows/e2e-ops/contracts/verdicts.md#intake-decision).
For `recovered`, write `recovery_cause` ([Recovery cause](references/lookups.md#recovery-cause)).

Before bucketing, run [failure-context analysis](../e2e-culprit-finder-test-failure-context/SKILL.md):
steps 2-6 for pinned runs and steps 3-5 for unpinned current hard failures.
Reuse checks already verified by a failure-context handoff or the lookups above.

Set `test_tracker_url` only to a verified Test Tracker HTTPS run URL for this project and commit.
For an unpinned request, set `resolved.inputs.commit_sha` and `branch` from the deciding run and
rewrite `repo-resolution.json`.

## 5. Group the failures

Skip when the verdict is not `investigate`, and for `sandbox_startup`. Group `real_failures` into
buckets whose primary error, failing step and failing endpoint or component point at one likely
cause. Start from the error grouping and the buckets `e2e:fetch_test_bisect_context` returns
(`runType: SMOKE_TEST` for smoke). Never merge tests from different projects or repos. Give each
bucket a stable `bucket_slug`, a short `label`, and its tests with the exact suite, method,
project and group. Write `failure-buckets.json`.

When the project is regressed, put the tests that failed in different runs with one shared primary
error, failing step or endpoint into one **project bucket**: `scope: "project"`, `bucket_slug`
`project-<e2e_project>`, and `tests` the union across the window with the run IDs each failed in.
A test with its own distinct cause stays in a normal bucket (`scope: "test"`, the default).

## Verify before returning

Before every return, including `sandbox_startup`, `error` and `rejected`:
Write `intake-lookups.json` for every verdict: lookup arguments, results and errors, the commits
checked, verified counts, jail entries and tickets, and each missing fact by name.
A run that skips test lookup still records missing inputs.
Browser login requirements and optional metrics failures do not invalidate successful MCP results.

- `intake-lookups.json` records the run identity, completion evidence, the commits checked and
  exact-test observations, and explicitly marks any missing facts.
- A pinned request still names its run; `evidence_commit` names the run that supplied the results.
- No commit without usable results decided the verdict, and no `error` came from missing
  results, an active build, a fallback build or one failed call.
- The decision matches the [intake decision table](../../faire-agentic-workflows/e2e-ops/contracts/verdicts.md#intake-decision).
- An unpinned alert records its checked window, completed-run counts and exact-test histories.
  A green run alone did not establish recovery or `no-real-failures`.
- An unpinned alert records `project_regression`. A regressed project has a project bucket, or the
  file says why not.
- Every bucket holds verified failing tests from one repo and project. No revert, re-jail or ticket
  was executed during intake.
