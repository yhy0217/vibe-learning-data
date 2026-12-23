---
name: e2e-culprit-finder-investigate
description: >
  Investigates one E2E failure bucket and recommends revert, re-jail or follow-up.
  Use when intake hands a main or smoke bucket to an investigation worker; not for
  sandbox startup failures.
user-invocable: false
metadata:
  product_area: e2e_infrastructure
  id: 6a9c3f21-7b58-4e02-9d14-2f8b6c1a4e37
  version: 7
---

# E2E Test Culprit Investigation

You are the worker for one bucket from `<artifacts_path>/failure-buckets.json` (`main` or
`smoke`): its tests, their history and their commit window. Other buckets belong to other workers;
never decide them. If you run in-process for several buckets, do them one at a time with this same
procedure. Slack posts are defined only in the orchestrator's
[notifications reference](../e2e-culprit-finder-orchestrator/references/notifications.md).

## 1. Gather evidence

For each repo and commit, call `e2e:fetch_test_bisect_context`, `e2e:fetch_e2e_results` and
`e2e:analyze_e2e_failure` (`allFailures: false`). For smoke, pass `runType: SMOKE_TEST` to
`fetch_test_bisect_context`. Keep the context `run_id`, primary error, failing step, and
console and network context. When `repo` is `all`, investigate both frontend and backend.
These E2E calls use app repos only. Read infrastructure commits with git/GitHub and deploy evidence.

If `analyze_e2e_failure` succeeds but selects a test outside this bucket, discard that test's
diagnosis. Continue with the bucket's verified Test Tracker errors, exact trace and request logs;
this selection mismatch is not a failed results lookup. Record any evidence still missing, but
do not stop code investigation solely because the helper selected another project.

A failing test can be caused by a commit in either app repo (frontend tests run against the backend
build in the sandbox). For smoke, the backend checkout is `resolved.repo_backend_path`; the
frontend checkout is `resolved.repo_test_code_path`. When the other repo has no local checkout,
read its in-window commits with `gh api` or `gh pr view`. Mark it as a skipped repo only when that
lookup fails
(`follow-up` / `investigation-incomplete`).

If an `e2e` call fails transiently, follow the shared
[transient lookup retry policy](../e2e-culprit-finder-orchestrator/references/retries.md):
10 total attempts with backoff. Do not retry through a different alias: there is one E2E MCP.
If it still fails, name the tool, the attempt count and the error in `evidence`, and continue
the other buckets. Do not describe the entire MCP as unavailable when other lookups succeeded.
A required lookup
(`fetch_test_bisect_context`, `fetch_e2e_results`, `analyze_e2e_failure`) that still fails makes
the bucket `follow-up` / `investigation-incomplete`. Do not download local artifacts to stand in
for a failed MCP. Test Tracker is the source of truth for results and errors, not S3. Use the
intake-generated buckets. Retrieve raw artifacts only when needed from
`s3://faire-us-east-1-tools2-e2e-data/<repo_type>/<commit>/<e2e_project>/` (use the `aws` CLI, or
boto3 if the CLI is missing).

## 2. Investigate

**One bucket:** record this bucket's own decision. You may reuse evidence a sibling worker already
wrote (such as `debug/<sibling_slug>/infra.json`) for a shared cause. Never let another bucket's revert, re-jail or
infra finding decide this one.

### Required test-token log check

Before choosing an action for each primary failing test, run the test-token Datadog step in
`e2e-culprit-finder-code-context` ("Request-level evidence", step 3) and record its result in the
finding's `evidence`. Do not call a failure infra, flaky or unlocalized before this check. If you
have no Datadog for it, find a pass anchor with the Buildkite MCP instead: a passing run of the
same test in recent builds of the child's pipeline on `main`.

A commit is the culprit only when its diff explains the failure. For **smoke**, first do the
smoke checks below, and inspect code only if they do not explain the failure. For **main**
(sandbox, staging setting values), go straight to code, then run the infra scan.

For mixed red/green runs, check shared errors, experiment assignments and whether the routed
service exists in that environment. Keep settings changes in scope; mixed outcomes alone do
not justify re-jailing.

The code window starts 20 commits before the latest green, not at it
(`e2e-culprit-finder-evidence-scoring`, "Look back 20 commits from the latest green").
For recurring failures, inspect from the newest pass before the first failure through
`evidence_commit` (the bad SHA), plus 20 commits before that pass. Do not anchor on a later green.

### Project bucket (`scope: project`)

The project regressed: its tests fail in different runs, so there is no single test to bisect.
Look for what the failures share, and decide for the project as well as for its tests.

1. Confirm the pattern. Call `e2e:fetch_e2e_results` for at least three failing runs in the window
   (the first failed run, a middle one and the latest). Record which tests failed in each and
   their primary error, and say whether one error or endpoint spans them. The same error across
   different tests is the finding, not noise.
2. Anchor the window at the project's first failed run and the newest pass before it
   (`project_regression` in `intake-lookups.json`), then look back 20 commits before that pass.
   Do not anchor on a later green run. With no pass on record (`last_passed_run` null), look back
   20 commits before the first failed run instead and say the window is unanchored.
3. Check shared causes first: a setting or experiment change (a ramp, override or rollout that
   routes only some test brands or users), a service the environment does not run, a flag default,
   and settings or routing config in `platform-config`. Trace a suspected setting to its commit
   with `setting-code-mapping`: a ramp merged as code is a commit and can be the culprit.
4. Score candidates as usual. Never `re-jail` a project bucket, and never revert live settings
   without a proven commit.
5. With no supported commit, return `follow-up` / `regression-unlocalized` and say the project
   regressed: the shared error, the number of distinct failing tests and failed runs, and the
   window. A project regression with no culprit is still a finding: something shared is off.

### Smoke checks (smoke only)

Smoke runs on pre-release with production setting values unless overridden
(`e2e-culprit-finder-environment-context`). Do these in order, for each repo in scope (both when
`repo` is `all`):

1. **Main check.** Call `e2e:fetch_e2e_results` with `branch: "main"`, that repo and no `commit`
   (it returns the latest main commit with results). If the same test and error signature already
   fails there, pre-release is not the cause:
   - Start the result's `action.reasoning` with `Test <title> also fails on main (<main run
link>); investigated as a main failure`.
   - Investigate it as a `main` failure at the main run's commit and project (straight to code,
     then the infra scan), classify it `main-already-failing`, and skip steps 2 to 5.
2. **Logs for context.** Read the failing test's logs and pre-release's logs in the failure window:
   the failing request and service, the error, and the version each side reports
   (`e2e-culprit-finder-code-context` "Request-level evidence" step 3;
   `e2e-culprit-finder-environment-context` "What an environment runs"). This is context, not a
   verdict. No logs prove nothing, and a failed query is a gap to report.
3. **Pre-release deltas.** Production setting values, conducted campaigns, modal or content config,
   third-party integrations, secrets and config, deploy and routing, and `platform-config` /
   `crafting-terraform` changes (`config_vars`, `secret_config_vars`, Spacelift, TrafficPolicy,
   BackendConfigPolicy, prerelease, staging2). Apply "Backend and configuration suspects" and
   "Conductor campaign state" in `e2e-culprit-finder-environment-context`, and trace a suspected
   setting with `setting-code-mapping`. Live state without a proven commit is `follow-up`.
   A proven infrastructure commit goes through the normal scoring and revert gates.
4. **Shared-sibling deployments.** Compare pre-release and `staging2` deployment times from the
   same logs, and apply "Shared pre-release infrastructure" in
   `e2e-culprit-finder-environment-context` to a correlated sibling deployment.
5. **Code.** Only if 3 and 4 do not explain it, inspect frontend and backend code up to the SHA each
   runs on pre-release. That SHA comes from the logs. If it cannot be found, report an error;
   never guess it from `main`.

Return the log evidence, the deployed SHAs and times when a step needed them, the main-run link if
any, and which step explained the failure.

### Infra scan (mandatory, main and smoke)

Scan `crafting-terraform` and `platform-config` as `e2e-culprit-finder-environment-context`
says ("Always run the scan"). Write `<artifacts_path>/debug/<bucket_slug>/infra.json` and cite it
in `evidence`. A sibling worker's `infra.json` for the same repos and window may be reused: read
it, never write to it.

### Code-level analysis

Use `e2e-culprit-finder-code-context` (mechanism, then code mapping). Then check recent jail
removals. Apply `e2e-culprit-finder-evidence-scoring` to all candidates, including infrastructure.
Run its "Cross-repo sanity" gate for **main only**.

### Recent jail removal (each selected failing test)

1. Call `e2e:get_flaky_jail_history` with the test's exact `testSuite`, `testMethod` and
   locale or device `testGroup`, and match its `project`. Jail state comes from Test Tracker, not
   from source or Slack.
2. Sort the entries by `actionAt`. A recent removal is the latest `REMOVED` entry at most 24 hours
   before this failure, with no later re-jail. An older or later removal is not a match. A failed
   lookup means unknown.
3. A match recommends `re-jail` unless code or environment evidence explains the failure instead.
   Record the exact identity, removal time, ticket, evidence and any lookup error in the bucket
   result. Without a match, carry on with normal scoring.

This is evidence only. `execute_actions` runs the re-jail.

## 3. Decide the action

Exactly one `action_type` (`contracts/verdicts.md`, "After-investigation action"): `revert`, `re-jail` (set
`re_jail_reason`; the action plan creates a re-jail entry) or `follow-up`. Apply the
gates in `e2e-culprit-finder-evidence-scoring` ("Revert gates") before choosing `revert`. The
`resolve_action_plan` gates in `e2e-culprit-finder-revert` ("Gates") run afterward.

An intentional change that left a test stale (a hidden or renamed element, a changed test id,
locator or copy) is a `revert`, not a `follow-up`: set `failure_nature="intended_change"` and
`test_update_needed` so the revert PR tells the author to update the test
(`e2e-culprit-finder-evidence-scoring`, "test-needs-update"). Use `follow-up` /
`test-needs-update` only when no commit is to blame.

Also set `failure_class` to `test` or `infra`: `infra`
when the infra scan or other affirmative evidence puts the cause in the environment, else `test`.
An `infra` result can still choose `revert` for a proven commit that passes all gates.

For every `follow-up`, set `follow_up_reason` to the closest value in `contracts/verdicts.md`
("Follow-up reason"). Use `investigation-incomplete` when a required evidence collection step
fails, including an infra scan that could not cover both repos (`repos_skipped`).

## Output

Write this bucket's `result-<bucket_slug>.json` as `contracts/bucket-result.md` describes, with its
`failure_class` and its `scope` (`project` for a project bucket). Keep the exact suite, method, project and group of each selected test, so the
action plan can run a re-jail without guessing.

Return the finding to the orchestrator as compact JSON matching
`contracts/investigation-result.schema.json`, on every path including `follow-up`. The
orchestrator writes `<artifacts_path>/investigation-result.json` from the strongest bucket's
finding. Check the JSON against the schema first and fix any error. If you can't read the schema,
write the finding from `contracts/bucket-result.md` anyway and say in `evidence` that it was not
validated; never stop for it.

Include `test_tracker_run_id`: the `run_id` from step 1's call for the repo that matches
`suspected_change.repo` (null otherwise). It feeds the revert PR's Test Tracker link
(`e2e-culprit-finder-revert`). Never build that URL yourself or substitute another link.
