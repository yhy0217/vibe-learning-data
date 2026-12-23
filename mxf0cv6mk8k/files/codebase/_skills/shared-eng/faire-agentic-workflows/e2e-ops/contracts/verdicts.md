# Verdict Semantics

Use these names and meanings in skills, files and reports.
Each stage's skill explains how to choose them.

Store results as `contracts/bucket-result.md` and
`contracts/investigation-result.schema.json` specify.

## Intake decision

Decide whether to investigate or stop. Intake does not revert code, change jail status or file follow-up tickets.
The Action column below means the next intake step.

| Failure Class         | Verdict                                  | Action                                                                                                                                                                                                                                                                   |
| --------------------- | ---------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| App or test (`test`)  | Still failing (`investigate`)            | Investigate the failed tests and choose an action below.                                                                                                                                                                                                                 |
| Environment (`infra`) | Still failing (`investigate`)            | Investigate the environment or named sandbox. Choose the fix after investigation.                                                                                                                                                                                        |
| —                     | Recovered (`recovered`)                  | Confirm a failure-free completed run and exact-test passes; recurring failures must meet intake's recovery rule. Record why, report and stop.                                                                                                                            |
| —                     | No current failures (`no-real-failures`) | No hard failures observed; or jail covers all recurring tests with no post-jail hard failure. Intake's [recovery rule](../../../skills/e2e-culprit-finder-trigger-context/references/lookups.md#alert-status-lookups) takes precedence. Report mitigation, not recovery. |
| —                     | Investigation incomplete (`error`)       | A tool, auth or access error repeats across commits, or the history has no usable results. Name it.                                                                                                                                                                      |

Match the exact test, group and run type. For unpinned alerts, apply intake's
[window and recovery rules](../../../skills/e2e-culprit-finder-trigger-context/references/lookups.md#alert-status-lookups):
isolated green runs do not clear recurring failures. Investigate the selected failing
`evidence_commit`; report `latest_run` separately. Pinned requests keep their supplied scope.
`failure_class` records the cause found during investigation; `—` means intake stopped before that.
A results-check error is not a test failure.
Set `failure_class` to `infra` for environment problems and sandbox startup failures.
Use `test` for app code, test code, settings, campaign content or intermittent failures.
If the cause is unclear, use `test` and say so. Not finding a bad commit does not prove an environment problem.

Do not treat running, missing, unknown or all-zero results as a completed run.
Do not infer run status or jail status from test counts.
A commit without usable results sends intake to the previous commit
(`e2e-culprit-finder-trigger-context`, "No usable results"); the requested commit stays untested.
For smoke runs without a project, use the supplied `real_failures` without project filtering.

## Scope

A bucket's `scope` is `test` (the default: exact tests with their own cause) or `project`: the
project regressed, so different tests fail in different runs because of something shared, such as
a setting or experiment change, a service the environment does not run, or routing. Intake sets
`project` from its
[project-level check](../../../skills/e2e-culprit-finder-trigger-context/references/lookups.md#project-level-check).
A project bucket uses the verdicts and actions in this file, except that it is never re-jailed.
With no supported culprit it is a `follow-up` with reason `regression-unlocalized` that still says
the project regressed.

## After-investigation action

Choose this only after investigation. It is separate from the intake decision above.
Choose one action per bucket. Save it as `action.type` in the bucket and `action_type` in the run result.
Apply the review and safety gates before executing it.

| Failure Class         | Verdict                                                                           | Action                                             |
| --------------------- | --------------------------------------------------------------------------------- | -------------------------------------------------- |
| App or test (`test`)  | A commit caused the failure; confidence is High or Med and all revert gates pass. | Revert (`revert`).                                 |
| App or test (`test`)  | Jail removal explains the failures, or the test is proven intermittent.           | Put qualifying tests back in jail (`re-jail`).     |
| App or test (`test`)  | Neither a revert nor a re-jail is supported.                                      | Record the reason and next step (`follow-up`).     |
| Environment (`infra`) | A commit caused the failure; confidence is High or Med and all revert gates pass. | Open a revert PR (`revert`) in that commit's repo. |
| Environment (`infra`) | No commit is proven to have caused the failure.                                   | Record the problem and next step (`follow-up`).    |

If an intentional change broke a test, still revert it. Set `failure_nature: intended_change`
and `test_update_needed`. File paths and change types do not excuse a proven bad commit.
An unmerged fix PR does not replace the revert; link it in the revert PR.
Check every test before re-jailing. Handle a proven code or environment defect instead.
For follow-ups, file a ticket only for `test-needs-update`.
Report [culprit-unresolved](../../../skills/e2e-culprit-finder-orchestrator/references/issue-escalation.md#culprit-unresolved) without creating a triage ticket.
Do not revert live settings, campaign state or environment state without a proven offending commit.
Do not revert a commit with Low confidence.
Use the gates in `e2e-culprit-finder-evidence-scoring`.

## Confidence

Use `High`, `Med` or `Low` based on the evidence. Use `unknown` when there is no commit SHA.
Lower confidence when evidence is missing or conflicts. Only High and Med can lead to a revert.
Follow "Score the commits", step 6, in `e2e-culprit-finder-evidence-scoring`.

## Follow-up reason

Use these reasons only for an after-investigation `follow-up` action.
Save the reason in `action.reason` and `follow_up_reason`:

- `infra`: evidence confirms an environment or transport problem.
  Use "Affirmative infra evidence" in `e2e-culprit-finder-environment-context`.
- `regression-unlocalized`: a regression is suspected, but no commit was found.
  Also use this for test-harness changes or causes outside the requested repo.
- `intermittent`: the failure did not happen again when checked.
- `inconclusive`: the checks ran, but the evidence did not settle the cause. Attach the links.
  Also use this when the critique skill fails.
- `systemic-wave`: the same failure was blamed on at least two unrelated commits.
  Do not revert another commit. Follow "Systemic wave" in `e2e-culprit-finder-evidence-scoring`.
- `test-needs-update`: the test's setup or expected result is wrong, and no commit caused it.
  File or reuse one ticket for the owning pod. Follow "Follow-up ticket" in `e2e-culprit-finder-revert`.
  If a known commit broke the test, use `revert` instead.
- `critique-override`: the critique rejected the revert.
- `investigation-incomplete`: a required check failed or a required input is missing.
  Use this for blocked checks, not checks that ran but found no bad commit.

`systemic-wave` and `critique-override` force `follow-up`; keep `commit_sha`.
`test-needs-update` does not block a proven revert and has no `commit_sha`.
Use the detailed criteria in `e2e-culprit-finder-evidence-scoring`.

## Critique verdict

Critique only High/Med revert results. Store the result in `action.critique`.
Leave other actions unchanged. Follow "Critique" in `e2e-culprit-finder-evidence-scoring`.

- `confirmed`: no change.
- `downgraded`: lower confidence one level. Keep the action; this is not a revert block.
- `overridden`: use `follow-up` with reason `critique-override`. Keep `commit_sha`.
  This overrides all other decisions. Explain it in `critique.reasoning`, not a `reason` field.

Use `narrows_to` for the fresh log check: `candidate`, `elsewhere`, `inconclusive` or `token_unavailable`.
`elsewhere` is evidence against the commit. `token_unavailable` means data is missing, not that the commit is innocent.

## Cross-repo outcome

For main failures, run "Cross-repo sanity" in `e2e-culprit-finder-evidence-scoring`.
Save the result in `cross_repo_history_sanity`:

- `triggering_repo_revert`: set `revert_gate: pass` for a culprit in the triggering app repo.
- `other_repo_follow_up` or `unlocalized_regression`: set `revert_gate: block`.
  Use `follow-up` with reason `regression-unlocalized`.
- `infra_follow_up`: set `revert_gate: block`. Use `follow-up` with reason `infra`.
- `infra_commit_revert`: set `revert_gate: pass`. A proven infrastructure commit can be reverted in its own repo.

If a required input is missing, set `revert_gate: unknown`.
Use `follow-up` with reason `investigation-incomplete`; do not choose a cross-repo outcome.

## Defined elsewhere

- Run outcome metrics (`passed`, `failed`, `timed_out`): `e2e-culprit-finder-orchestrator`,
  `references/metrics.md`. They say whether the pipeline did its job, not whether it found a culprit.
- Slack reply verdicts for a human report (`reverted`, `revert_open`, `likely_infra`, ...):
  `e2e-culprit-finder-test-failure-context`, "Verdicts". That skill answers a person; these verdicts are not
  recorded in any result file.
