# E2E runbook for agents

What each person should do when E2E is red, by case. It mirrors the
[E2E runbook in Notion](https://app.notion.com/p/faire/E2E-runbook-41d2efb5c25a800187fbd41d077d19ec),
the human version. This copy is what the skill reads, so keep the two in step.

E2E incidents are low urgency: they do not wake anyone. Smoke failures block releases.

## What automation already did

Check these before recommending anything by hand. Most red pipelines already have a post, a revert or
a ticket.

| Automation                | What it does                                                                                                                                 | Where to find it                                                                                                                                                          |
| ------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| E2EMainHealth             | Posts the incident with failing tests grouped by owning pod                                                                                  | #e2e-notifications                                                                                                                                                        |
| Culprit finder            | Bisects to the commit that broke main, replies in the incident thread and posts findings                                                     | The incident thread in #e2e-notifications                                                                                                                                 |
| Auto-revert               | Opens a revert PR when it finds a safe culprit and requests review from the change's author. The owning service's on-call is also a reviewer | Revert announcements in #e2e-testing, or open PRs titled "Revert" in Faire/backend and Faire/frontend                                                                     |
| No-culprit handoff        | Files an Urgent Linear ticket for the owning pod. The SLA is 2 business hours                                                                | A "No culprit identified" post in #e2e-testing and a Linear ticket titled "E2E failing on main, no culprit identified: ...". Routing gaps are also posted in #e2e-testing |
| Flaky Jail and auto-fixer | Files a Linear ticket for a flaky test in the owning pod's team. Adding the `flaky-e2e-test` label starts an automated fix PR                | Linear (the pod's team), and PRs labelled `e2e-auto-fixer`                                                                                                                |
| Temporary skip            | Takes a known-broken test out of the run, with the pod's risk acknowledgement                                                                | [Flaky Jail](https://dev.faire.team/tests/flaky-jail/tests)                                                                                                               |

## Who is responsible

| Who                                       | Responsible for                                                                                                   |
| ----------------------------------------- | ----------------------------------------------------------------------------------------------------------------- |
| Owning pod (from the test's product area) | Test and application failures: the ticket, deciding fix or skip, flaky tests assigned to it                       |
| Service on-call of the owning pod         | Reviewing and merging the revert while releases are blocked                                                       |
| Culprit author                            | Recovering main: merging the revert or fixing forward, then re-landing the change                                 |
| Validation                                | E2E pipelines, test runner, test-tracker, Flaky Jail, the E2E alert, and CI or infra issues behind a red pipeline |
| Software Delivery Infra                   | Buildkite agents and CI infrastructure (#dev-help)                                                                |

## Case 1: A flaky test was assigned to a pod

Flaky Jail filed a Linear ticket for a flaky E2E test in the pod's Linear team. The E2E auto-fixer
can try to fix it.

1. Add the `flaky-e2e-test` label to the Linear ticket. This starts the auto-fixer.
2. If the label is already there, remove it and add it again. The auto-fixer only starts when the
   label is added.
3. Review the fix PR. It carries the `e2e-auto-fixer` label, and `auto-merge` and `fsr` are added for
   the pod. Review it and merge it.
4. No PR appears, or the fix is wrong: fix the test by hand, or ask in #e2e-testing. Skipped flaky
   tests are listed in [Flaky Jail](https://dev.faire.team/tests/flaky-jail/tests).

## Case 2: An urgent ticket is open, E2E is red

The pod has an Urgent Linear ticket titled "E2E failing on main, no culprit identified: ...". Main or
smoke is red and the pod needs to unblock it. The SLA is 2 business hours: either acknowledge the
failure as a non-application or low-risk failure (a temporary skip with the risk acknowledged) or fix
it. A ticket titled "Main is red:
merge or replace the revert of ..." means a revert PR is waiting: follow Case 3.

1. Open the failing run from the ticket and read the failure in the
   [test-tracker](https://dev.faire.team/tests). Read the ticket's "Findings" and "Evidence gaps"
   first.
2. Decide: application issue or test issue. E2E tests cover critical user journeys, so a failure may
   be a real customer bug. Do not assume the test is wrong.
3. Application issue: fix it, and coordinate with the release shepherd to lock releases. Close the
   ticket when the test is green. A Sev0 or Sev1 application bug is never skipped: leave the pipeline
   red and fix it.
4. Not an application issue (the test needs updating, or a Sev2 the pod accepts the risk on):
   temporarily skip the test, which unblocks releases. In
   [Test Regressions](https://dev.faire.team/tests/regressions), find the test, choose Temporarily
   skip, enter the risk reason and tick the confirmation to acknowledge the risk.
5. Infra or sandbox problem, not the test: hand it to Validation in #pod-platform-validation.
6. Stuck: ask in #e2e-testing.

## Case 3: A PR was reverted

The culprit finder traced a red main (or a red smoke pipeline) to the author's change and opened a
revert PR titled `Revert "..."` with the `e2e-auto-revert` label. The author is the requested
reviewer and is responsible for recovering main. Releases stay blocked until main is green. A revert
is not a verdict on the change.

Why it was reverted: the culprit finder narrowed the failing E2E tests down to the commit with high
or medium confidence, and reverting is the fastest way to get main green. The revert PR body says
what failed and why the commit is the suspect, links the test report and the run, and says whether
the failure looks like a bug or an intended change that left a test stale. The culprit finder opens
the revert but does not merge it.

1. Check the revert PR: the reason, the test report and the "Bug or intended change?" line. Revert
   announcements ("Revert PR opened for ...") are posted in #e2e-testing.
2. The revert is right, or cannot quickly be shown to be wrong: approve and merge it now. Main
   recovers when the next E2E runs go green. Do not wait for the escalation.
3. Re-land the change: fix the problem, then land the change again in a new PR with the `sandbox` and
   `run-e2e` labels. If the revert PR says "The E2E test needs an update", update the test first and
   merge that. The revert PR's "Next steps" section has a prompt to paste into an agent.
4. The revert is incorrect (the change did not cause the failure): comment on the revert PR with
   evidence and close it, then message #e2e-testing with the revert PR link.
5. If nothing happens: once the revert PR has been open for 2 business hours with main still red, the
   PR gets a reminder comment, a Linear ticket goes to the owning pod (Case 2), and Validation
   on-call follows up with the author in #e2e-testing.

Good to know:

- Closing a revert PR blocks new auto-reverts for the same project and tests for 48 hours, so closing
  without a fix leaves main red.
- If a revert merged and the same tests still fail, no further auto-revert opens for them. People
  decide between another revert and fixing forward in #e2e-testing.
- If main recovers without the revert, the bot closes it with "Main recovered without this revert;
  closing."

## Case 4: Validation was paged

The alert fired because E2E main or smoke pipelines failed in more than 50% of their runs in the last
hour. It is low urgency.

1. Open the failing pipelines. The alert links the failed runs and the failed infra jobs in Datadog.
   Sort the failures into CI or infra problems and test problems. If a step such as `Prepare` is
   failing, it is an infra problem, usually across many pipelines: start with step 2.
2. CI or infra issues: Validation is responsible for investigating.
   - The failure is in the sandbox step (`Prepare`, sandbox creation): follow the
     [Crafting Sandboxes Runbook](https://app.notion.com/p/faire/Crafting-Sandboxes-Runbook-3f8185cf39fb416e8b4d8f71de38810c)
     and the
     [lease outcomes](../../e2e-culprit-finder-sandbox-context/references/lease-outcomes.md). If
     `cs create` itself is failing, escalate to Agentic Foundations in #ext-crafting-faire. Also check
     whether a breaking commit hit main: findings are in #e2e-notifications and revert PRs in
     #e2e-testing.
   - Another infra step (waiting for images, wrap-up, triggering smoke) or Buildkite agents:
     Software Delivery Infra, in #dev-help.
3. Test issues: check they were assigned to the owning pods. Find the incident in #e2e-notifications
   and confirm a revert PR or an Urgent ticket exists and its owner is engaged. Follow up with the
   owning pods (Case 2), and ping the service on-call if there is neither. If no pod owns the test (a
   routing gap), fix ownership in [Test Lookup](https://dev.faire.team/tests/lookup) or take the
   ticket.
   - A regressed project (`Project › Intermittent failures across tests` in #e2e-notifications, on
     the dev portal's Test Regressions or E2E health page) has no owning pod, because different tests
     fail in different runs. Validation coordinates: take what the failing tests share (a setting or
     experiment ramp, a service the sandbox does not run, routing) from the culprit finder's finding,
     confirm a revert PR or an Urgent ticket exists for that cause, and leave a test-specific cause
     to that test's pod (Case 2).
4. A revert PR is open but not moving: follow up with the PR author (Case 3).
5. Releases blocked for a long time: declare an incident under the
   [E2E incident criteria](https://app.notion.com/p/c882c180959b4f6faa66ec0b5f724f10).

The Notion runbook lists the current escalation contacts for infra issues.

## Policies

- A temporary skip needs the owning pod's risk acknowledgement and never applies to a Sev0 or Sev1
  bug.
- The owning pod has the ticket assigned. Nothing forces them to act on it: ignoring it is their
  risk.
- E2E incidents are low urgency. Overnight failures are picked up the next business morning and the
  automation keeps running.
- Do not change tests, skip them or revert by hand without checking what the automation already did.

## Where to get support

- #e2e-testing: test failures, E2E questions, reverted PRs
- #pod-platform-validation: the Validation pod
- #dev-help: Buildkite, agents, CI infrastructure
- #ext-crafting-faire: the Crafting vendor (sandbox creation)
- #e2e-notifications: incidents, culprit finder findings and reverts
- Dev portal: [Test Regressions](https://dev.faire.team/tests/regressions),
  [Flaky Jail](https://dev.faire.team/tests/flaky-jail/tests),
  [Test Lookup](https://dev.faire.team/tests/lookup)
