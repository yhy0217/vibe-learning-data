# Issue escalation

## culprit-unresolved

Use only when investigation completed, the exact test/group still fails after retries in the latest matching completed run,
and no High/Med culprit is sufficiently supported. Unknown cause is not the same as unknown results.
Skip incomplete investigations, skipped/missing/running results, recovery and existing mitigations.
A known culprit with a blocked revert is not an unresolved culprit.

For each such test, call `e2e:report_unresolved_e2e_failure` once. For a project bucket
(`scope: project`) call it once for the project regression instead, never for each of its tests;
see [Project regression](#project-regression). It takes:

- `investigation_id`: this run's investigation id, as defined under [investigation-record](#investigation-record).
- `test`: `repo`, `project`, `run_type`, `suite`, `method` and `group` from the failing run, `group` null when it has none.
- `failing_run`: URL and SHA of the latest matching completed run you checked.
- `first_failure`, `last_pass`: URL and SHA only when verified, else null.
- `findings`, `evidence_links`, `remaining_uncertainty`: what you checked, the links you opened and what you could not establish.
- `proposed_handoff_text`: what fails, since when, what was ruled out and a first step for the owning pod.

Do not create triage tickets, pick who is told, post the handoff, start timers or waive release gates. The tool
rechecks the test, finds the owning pod, files or reuses the ticket, notifies the pod and tracks the deadline.
Its answer is `filed`, `reused`, `skipped` or `error`. Report `filed`, `reused` and `skipped`; never retry them.
`error` means test-tracker could not be read and nothing was recorded: call the tool again, up to three times, then note the failure in the run notes.

Also include this conclusion in the final source-thread report, with the run link and a short finding:

```text
No culprit identified. "<test>" (<project>, <group>) still fails.
<run URL> · <investigation findings and remaining uncertainty>
```

Keep the existing action and follow-up reason; this is report wording, not a new result enum.
Use the normal notification modes, destinations and duplicate check; do not post a second final reply.

## investigation-record

Production only, and only for `main` and `smoke` failures. In mode `test`, or for `sandbox_startup` (no failing tests,
so no regression to update), do not call it. It saves what the run found on the regression of each failing test,
so PR Bot can follow up when nobody merges a revert PR. It posts nothing and creates nothing.

For each failing test of a bucket you investigated, call `e2e:report_e2e_investigation`. For a project
bucket (`scope: project`) call it for the project regression instead of each of its tests
([Project regression](#project-regression)):

- once the action plan is resolved and before any PR is opened, whatever the action (revert, re-jail, follow-up or no culprit), with `outcome`;
- again, with `revert_pr_url`, once a revert PR is opened or reused for it.

It takes:

- `investigation_id`: one stable id for this run, the same on every call and the same one you send to
  `e2e:report_unresolved_e2e_failure`. Use `resolved.inputs.run_id`. The tool then updates the same investigation and
  changes only the fields you send.
- `test`: `repo`, `project`, `run_type`, `suite`, `method` and `group` from the failing run, `group` null when it has none.
- `source_url`: where this investigation lives. Use the `request` permalink when the run came from Slack, else the link to
  this run's Warp or Cursor session when the runtime gives you one. Leave it out when you have neither; never build a link.
- `outcome`: one sentence with the action and why. No secrets or customer data.
- `revert_pr_url`: the revert PR's URL. The tool saves it on every still-failing test that started at the same commit.

Its answer is `recorded` or `skipped` (the test no longer fails). Note it in the run notes; never retry it and never stop
the run for it.

## Project regression

A project bucket (`scope: project`) stands for the project regression Test Tracker raises when
different tests fail in different runs. Its identity for `e2e:report_e2e_investigation` and
`e2e:report_unresolved_e2e_failure` is the reserved test: the failing run's `repo`, `project` and
`run_type`, `suite` `Project`, `method` `Intermittent failures across tests` and `group` null.

- `report_e2e_investigation`: call it with that identity instead of calling it for each test of the
  bucket, with the same `investigation_id`, and again with `revert_pr_url` once a revert PR is
  opened or reused. `skipped` means the project regression has already recovered.
- `report_unresolved_e2e_failure`: call it once with that identity when the bucket is
  culprit-unresolved and the project is still regressed in the latest runs. `failing_run` is the
  latest completed failed run; `first_failure` and `last_pass` are the project's first failed run
  and the pass before it, when verified. Put the failing tests and their runs in `findings`.
- Name the project in the report line: `No culprit identified. Project <project> regressed:
<shared error>, <N> tests across <M> failed runs.`
