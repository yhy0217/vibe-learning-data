---
name: e2e-failure-triage
description: >
  On-call entry point for a red Faire E2E (Playwright) pipeline on main or smoke: decide whether
  the failure is a test run, a sandbox step or an environment problem, route it to the right
  e2e-culprit-finder context skill, and say which runbook case applies. Use when an E2E alert or
  page fires ("E2E pipelines are failing in ..."), an Urgent "E2E failing on
  main" ticket or an auto-revert PR is open, or someone asks whether an E2E failure is infra,
  application or test.
metadata:
  product_area: e2e_infrastructure
  id: "d106dc1b-f59c-4aab-99c3-02f22a867291"
  version: 3
---

# E2E failure triage

The on-call entry point for E2E failures. It does not redo the analysis the culprit-finder context
skills already do. It routes to them, adds the test token log analysis they lack and maps the result
to a case in [the runbook](references/runbook.md): who owns what and what to do next. Sandbox lease
outcomes live in the sandbox context skill, so the culprit finder uses them too.

## Route

Read the failed job name first: Buildkite `get_build_failure_summary`.

| Failed job                                                                                                 | Use                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| ---------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `:playwright: Run <project> Shard N/M` or `:fire: Smoke Run <project> Shard N/M` (a test ran)              | [`e2e-culprit-finder-test-failure-context`](../e2e-culprit-finder-test-failure-context/SKILL.md), steps 2-6 and 8. Skip steps 1, 7 and 9: they handle inbound Slack messages and the culprit finder handoff. Add [test token logs](references/test-token-logs.md) to its step 4.                                                                                                                                                                                                                    |
| `:wrench: Prepare`, or any other step before a test ran, on a main pipeline (a sandbox never became ready) | [Lease outcomes](../e2e-culprit-finder-sandbox-context/references/lease-outcomes.md) to see whether it is one sandbox or many, then [`e2e-culprit-finder-sandbox-context`](../e2e-culprit-finder-sandbox-context/SKILL.md) for a named sandbox. That skill needs the `sandbox_id`, heartbeat, `datadog_logs_url` and `trigger_from` that culprit finder intake supplies: read them from its finding in #e2e-notifications. Without a `sandbox_id`, stop at lease outcomes and report what you have. |
| A step before a test ran on a smoke pipeline (smoke pipelines do not create a sandbox)                     | [`e2e-culprit-finder-environment-context`](../e2e-culprit-finder-environment-context/SKILL.md). If it finds nothing, report `unknown` with what you checked.                                                                                                                                                                                                                                                                                                                                        |
| Deploy, settings, campaign or image state looks wrong                                                      | [`e2e-culprit-finder-environment-context`](../e2e-culprit-finder-environment-context/SKILL.md)                                                                                                                                                                                                                                                                                                                                                                                                      |

A Fairey row `Project › Intermittent failures across tests` is a lead that the project regressed:
different tests fail in different runs. Check it with
`fetch_e2e_regressions(repo, e2e_project, scope: PROJECT)`. The project is regressed only when that
returns `STILL_REGRESSED`; a `RECOVERED` row, or none, means it is not. Then treat the project as the
failure: the row gives its window (first failed run, latest failed run, last passing run). Use step 6
of the test failure context skill and the culprit finder's
[project-level check](../e2e-culprit-finder-trigger-context/references/lookups.md#project-level-check),
and look for what the failing tests share (settings, experiments, routing) before any one test.

A revert, re-jail or culprit is not this skill's job. The culprit finder
([`e2e-culprit-finder-orchestrator`](../e2e-culprit-finder-orchestrator/SKILL.md)) runs
automatically: read its findings in #e2e-notifications before repeating its work. For one
customer's logs use `datadog-logs-by-entity-token`; for logs older than about 2 days use
`datadog-search-logs`.

## Inputs and tools

One of: a Buildkite build URL (best), a pipeline name and build number, an E2E test token with its
time window, or the Linear ticket for the failure.

Tools: Buildkite MCP, Datadog MCP and E2E_Internal MCP. If a tool is not connected, say which and
stop that step. Do not guess.

## Rules

- Analyze and recommend only. Reverts and jail go through the culprit finder.
- Follow the rules of the skill you route to: a claim needs a linked source, and missing evidence
  is `unknown`, never "flaky" or "transient".
- Do not assume the test is wrong. E2E tests cover critical user journeys.
- A failing `:wrench: Prepare` is a sandbox or CI problem, not a test problem, but its cause can be
  a recent commit.
- Infra failures have no owner in these tools. Name the failing component and route it as below.
  Never guess a team.
- Do not trust `@error.domain` or `@error.subdomain` for test failures. Use `@error.message` for
  infra root causes.

Tool notes, observed 2026-11-19:

- `get_e2e_test_ownership` returned a null owner without `testGroup` and `repo`. Pass `testSuite`,
  `testMethod`, `project`, `testGroup` and `repo`.
- `fetch_e2e_results(repo, commit)`: the failing tests are its `failed` array. Ignore `flaky`: those
  passed on retry. Do not use `analyze_e2e_failure` with `allFailures=false`; it can pick a flaky
  test.
- Buildkite `search_logs` is case-insensitive unless you set `case_sensitive=true`.

## Next step by verdict

Use the verdicts from the test failure context skill. Name the runbook case and the first action,
and read [the runbook](references/runbook.md) for the full steps of a case:

- **`revert_open` (Case 3):** the author of the reverted change is responsible for recovering main.
  Confirm the revert matches the failing tests, then merge it. If it is wrong, comment with
  evidence, close it and message #e2e-testing.
- **`reverted` (Case 3):** the revert is merged, so use the deployment state the test failure
  context skill recorded. Not yet deployed to the run's environment: the failure is expected, wait
  for the deploy. Deployed: check whether later runs recovered, and treat it as `still_failing` if
  not.
- **`still_failing`, `likely_bug` or `likely_test_change` (Case 2):** the owning pod works the
  Urgent ticket. An application bug is fixed, with the release lock coordinated; a test problem or
  an accepted Sev2 gets a temporary skip with the risk acknowledged. A Sev0 or Sev1 application bug
  is never skipped.
- **A regressed project (`still_failing`):** no single pod owns it. Validation coordinates (Case 4,
  step 3), starting from what the failing tests share; each affected test's pod fixes only a
  test-specific cause.
- **`likely_infra` or `likely_environment` (Case 4):** Validation investigates. Sandbox step: follow
  the Crafting Sandboxes Runbook, and escalate to #ext-crafting-faire if `cs create` itself is
  failing. Other infra steps and Buildkite agents: Software Delivery Infra in #dev-help.
- **A flaky test ticket (Case 1):** add the `flaky-e2e-test` label to the Linear ticket to start the
  auto-fixer. If the label is already there, remove it and add it again.
- **`recovered`:** nothing to do. Say what recovered it.
- **`unknown`:** say what evidence is missing. A failure before a test ran goes to Validation
  (Case 4); a failed test goes to the owning pod (Case 2). Ask in #e2e-testing if there is no owner.

## Output

- **Verdict:** one from the test failure context skill's table. A failure before a test ran has no
  test verdict: report `likely_infra` when the lease outcomes or the sandbox investigation show a
  cause, else `unknown`.
- **Evidence:** three bullets: the build and job, the log lines or counts, the pipeline's recent
  history.
- **Owner:** pod, Slack channel and product area, for a test or application failure. A regressed
  project has no owner: name Validation (#pod-platform-validation) as coordinator.
- **Is it new:** from step 3 of the test failure context skill.
- **Next step:** the runbook case above and the first action.
- **Not verified:** anything you could not check.
