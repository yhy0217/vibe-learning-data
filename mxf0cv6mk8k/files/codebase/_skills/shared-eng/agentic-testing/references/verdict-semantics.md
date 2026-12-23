# Agentic testing statuses

The one place every agentic-testing status is defined. Other docs link here rather
than restating these sets. There are four vocabularies, and they never stand in
for each other:

| Vocabulary      | Values                                                     | Describes                                       |
| --------------- | ---------------------------------------------------------- | ----------------------------------------------- |
| Check verdict   | `pass`, `fail`, `blocked`, `inconclusive`, `invalid_check` | one check in a scenario                         |
| Scenario status | `passed`, `failed`, `inconclusive`, `blocked`              | one scenario's result in the report             |
| Stage result    | `passed`, `errored`, `blocked`, `timeout`, `skipped`       | what a stage or child returns to the pipeline   |
| Outcome         | `passed`, `failed`, `timed_out`                            | how a completed stage or run finished (metrics) |

## Failure terms

Each of these words has one meaning across the agentic-testing docs and scripts. A failure is a
check whose verdict is `fail`; a blocked scenario is not a failure. A fault in the product is a
defect, never a bug.

| Term   | Meaning                                                                                                                                | In the data                                                                                       |
| ------ | -------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------- |
| defect | A fault in the product under test. One defect can cause several failures                                                               | `confirmed_defect` in `failure_reviews` and a product group's `defect`                            |
| issue  | Any cause of a failure or a block other than a defect, such as the test data, the test automation, the environment or an unsound check | `invalid_check`, `fixture_issue`, `automation_issue` and `environment_issue` in `failure_reviews` |

## Check verdicts

Shared across every agentic-testing scenario worker: whichever one judges
`scenario.checks` does so against this same evidentiary standard, regardless of how
it gathers evidence — live device inspection, a completed cloud-run report, or
whatever a future executor adds. Evidence-gathering mechanics are executor-specific
and stay documented locally in each worker's own doc.

| Verdict         | Meaning                                                                                      |
| --------------- | -------------------------------------------------------------------------------------------- |
| `pass`          | observed true, with evidence                                                                 |
| `fail`          | observed false on the intended screen, with its test data present — a defect claim           |
| `blocked`       | could not run: required test data or setup was missing; say what is missing                  |
| `inconclusive`  | could not be judged: unclear evidence (too transient, obscured, off-screen) or not evaluated |
| `invalid_check` | observed clearly, and the check itself is provably unsound — see below                       |

A check you did not evaluate is `inconclusive`, never a silent pass. Treating silence
as success is the failure this rule exists to prevent.

**`invalid_check` needs proof from this run, not a judgment.** Use it only when one of
these holds, and record which in `unsound_proof`:

- `{"kind": "contradicts_passed_check", "check_index": <n>}` — the check at that
  0-based index in this scenario's `checks` passed, and its passing rules this one out.
  Two checks that cannot both pass mean the plan encoded one of them wrong.
- `{"kind": "pre_existing", "scenario_id": "<this scenario>", "artifacts": [...], "outside_change": "<...>"}` —
  the element the check flags was already on screen before the step that exercises the
  change, so its presence says nothing about the change. Both must hold:
  - **Same component.** An earlier frame shows the same element drawn by the same
    component — the same resource id or test tag where the hierarchy shows one, and the
    same content — not a look-alike. It may sit on another screen, such as a shared
    card on a list the change does not touch.
  - **Outside the change.** The change, as `plan_summary` states its intent, does not
    add, remove, or alter that element where the check looks. When it does, the
    element's presence is exactly what the check tests: one the change should have
    removed but is still there is a defect, and the check stays `fail`.

  `artifacts` names those earlier frames, never a frame the check itself cites.
  `outside_change` says what the change does and why this element is not part of it,
  specific enough to disagree with.

**When the proof would be in another scenario**, you cannot see it: you only ever see
your own. Only an element outside the change, as above, can become a candidate. Record
the `fail`, and add a candidate for the executor to resolve once every scenario has run:

```json
"unsound_candidate": { "element": "<the specific element that trips the check>", "reason": "<why it looks pre-existing>" }
```

The executor's reconciliation pass compares that
element against the other scenarios' frames. If it is confirmed, the row becomes
`invalid_check` with a `pre_existing` proof naming the other scenario, and gets
`"reconciled": "confirmed"`. Otherwise it stays `fail`, with `"reconciled": "rejected"`.
Never write a cross-scenario `unsound_proof` yourself.

Anything weaker stays `fail`. A check you only believe is wrong is a `fail` with that
belief in `evidence`, for a human to weigh. `invalid_check` exists so a check that is
provably unsound does not read on the PR as the feature being broken; the report
shows it apart from failures, for whoever owns the plan.

**Every `pass`, `fail`, and `invalid_check` cites at least one frame** in the row's
`artifacts`, by bare filename, and may cite several. A before/after or motion claim
cannot be carried by a single image — cite the frames the claim actually rests on, not
just the most recent one. A check judged from the hierarchy still cites the frame
captured alongside that inspect. If you have no frame, the honest verdict is
`inconclusive`, even when the tool's own badge reported green.

**Every verdict carries `evidence`**, specific enough for a reviewer to disagree, naming
its channel. "Looks correct" is not evidence. For `inconclusive`, the evidence says why
the check could not be judged — an empty reason is as unauditable as an empty pass.

**A `source` of `critique`** marks a `pass` that a cut video frame proved:
Critique set it, in a relabel or in a carried pass after a rerun. The row's
`artifacts` names the frame's uploaded `.frame.png` URI, and the report reads
its file name. Its `evidence` gives the frame's `t=<seconds>s`. A row Execute
judged has no `source`. The field is data only: no report or comment shows it.

## Scenario statuses

A scenario is **ready to test** when the screen, test data, and control its tested
step uses are there. A broad `entry_state`, such as the Orders list, is not enough. A
control the change adds, removes, or disables, or that a check is about, does not
count: judge it. `entry_state_reached` means ready to test.

A scenario that was ready to test derives its `status` from its checks, and nothing
else: any `fail` → `failed`; else any `blocked` → `blocked`; else any `inconclusive`
or `invalid_check` → `inconclusive`; else `passed`. After that point an error or
crash in the app is judged; a dead device or runner is still `blocked`.

Setup problems never reach this derivation. A scenario is `blocked` when it never
got to judge its checks: seeding did not create its data, it never became ready to
test (even if seeding said the data exists), overrides could not be applied, the
device or build was unusable, or its worker returned no result or timed out. A `blocked` scenario carries a non-empty
`message`, and every check it lists is `blocked` or `inconclusive`. When a
timeout stopped its work, its report row stays `blocked` with reason `timeout`, and its
scenario metric's `status` tag is `timed_out`. A missing-data block starts with a `fixture_<missing state>`
tag and says what was missing where, such as
`fixture_payout_tax_gate: Edit on Shipping details is disabled until payout and tax info are added`.
Never get past a product gate with an override or an extra write.

A link that a link-only `entry_route` opens is under test, not setup. When it lands on
the wrong screen, or the app closes or never takes it, the check on where it lands is
`fail`, and the checks on the screen it should have opened are `inconclusive`, since
their premise did not hold. The scenario is `blocked` only when the link could not be
sent at all, such as a device command that errored.

An `inconclusive` scenario also carries a `message`: one line, at most
120 characters, naming the cause and what could not be judged, for example
`the saved toast closed before a frame caught it; 3 of 4 checks judged`.
The per-check `evidence` still explains each check; the message is the one line a
reader sees first.

### Blocked reasons

Write the `message` of a blocked scenario as one plain sentence under 200 characters: the blocked step and the observed error or reason.
Use attempt counts only from coordinator records.
Do not guess causes or claim no data was created without checking.
`data-requester` is a skill, not another agent; name the data-seeding step instead.

Example: `Data seeding was blocked because shell commands stopped responding on both attempts.`

### Reasons

A scenario that did not pass has a **reason** from this table, never free text, and a
`message`: one sentence of free text for people. A blocked one also has `blocked_by`.
The others have one fixed reason; only `blocked` chooses, as `blocked_by` and `reason`.
A row is `status`, `reason`, `blocked_by`, and `message`.

| Status         | `blocked_by`  | Reason                 | Meaning                                                                                                                                      |
| -------------- | ------------- | ---------------------- | -------------------------------------------------------------------------------------------------------------------------------------------- |
| `failed`       |               | `criteria_not_met`     | a check failed: the test did not match the expected criteria                                                                                 |
| `inconclusive` |               | `inconclusive`         | no check failed, one or more could not be judged                                                                                             |
| `blocked`      | `infra`       | `setup`                | the run broke outside the scenario: checkout, credentials, sandbox, runner, handoff, a stop, or no result                                    |
| `blocked`      | `infra`       | `startup`              | its dev server, browser, or device would not start, or stopped                                                                               |
| `blocked`      | `infra`       | `build_failed`         | the Build for its app failed or is missing; the PR itself can cause it                                                                       |
| `blocked`      | `infra`       | `timeout`              | a timeout stopped its Seed or Execute, including the overall deadline                                                                        |
| `blocked`      | `data_seeder` | `missing_capability`   | the data-seeder lacks a capability its data needs (`capability_follow_up` names it)                                                          |
| `blocked`      | `data_seeder` | `seed_failed`          | Seed did not create its data, and no capability is missing                                                                                   |
| `blocked`      | `data_seeder` | `data_incorrect`       | a check could not run: the data or state it needs (`fixture_…`) was not there                                                                |
| `blocked`      | `scenario`    | `unreachable`          | out of reach: Plan found a device limit, a second app, or `Needs a person:`; or Execute could not reach its setting overrides or entry state |
| `blocked`      | `scenario`    | `missing_localization` | it needs a translated build the run does not serve                                                                                           |

A check blocked by missing data is `data_incorrect`, by missing setup
`unreachable`, by a dead device or runner `startup` or `setup`; one that cannot be
judged is `inconclusive`. A timeout is a `blocked` row with reason `timeout`: its metric
`status` is `timed_out`, with no `blocked_by`. The blocking stage sets the pair; the
coordinator sets it for a Plan block, a failed Build, or a stop. Keep `BLOCKED_REASONS`
in `scripts/check_report.py` in step.

## Outcomes

`--event completed` means the work finished. `--outcome` says how, and it is the
same vocabulary for stages and runs: `passed`, `failed`, or `timed_out`. A stage result maps onto it: `errored` and `blocked` are
`failed`, `skipped` is `passed`, and `timeout` is `timed_out`.

| Outcome     | Emit when                                                                                    |
| ----------- | -------------------------------------------------------------------------------------------- |
| `passed`    | The work finished successfully, or was intentionally unnecessary.                            |
| `failed`    | The work finished unsuccessfully: crash, missing output, missing input, or a judged failure. |
| `timed_out` | The work stopped before finishing.                                                           |

Use the first matching outcome:

1. `timed_out` if the time budget was exceeded.
2. `failed` if required output was not produced, a command crashed, a prerequisite was
   missing, or a judged scenario failed.
3. `passed` otherwise.

A stage adds `--reason` and `--message` on `failed` or `timed_out`. A scenario
completion carries no outcome: it adds its `status` tag and, when it is `failed`,
`blocked`, `timed_out`, or `inconclusive`, `--reason` with its `failure_classifications` key and
`--message` with the row's `message` (a failed row's first failed check).

Use `invalid_context` for a missing prerequisite, `output_missing` when required output
was absent, and `execution_error` for an unexpected command or tool failure, or when the
sandbox stops the stage before it finishes.

**An Execute stage uses its scenario's outcome**, so a broken product counts as
`failed` on every tile that shares this vocabulary:

| Scenario status                              | Execute stage outcome |
| -------------------------------------------- | --------------------- |
| `passed`                                     | `passed`              |
| `failed`                                     | `failed`              |
| `inconclusive`                               | `failed`              |
| `blocked`                                    | `failed`              |
| `blocked` because a timeout stopped its work | `timed_out`           |

An Execute that produced no valid result has no judged checks, so its scenario is
`blocked`. A seed-blocked scenario is `blocked` the same way.

The run outcome is `passed` when the pipeline finished its job, whether or not every
scenario passed. It is `failed` when a stage that stops the run was blocked, errored,
or timed out, and `timed_out` when the overall deadline expired.

## Feature runs

A `feature` run uses the four vocabularies and every rule above unchanged: scenarios are judged
and reported as a PR's are, the run outcome is `passed` when the pipeline finished its job, and a
`skipped` Plan counts as `passed`. Only these differ:

- A test spec row that is a `likely_bug` carries its spec's "Expected" result as a check, so
  its `fail` is the product defect it was written to catch.
- A feature that is not testable (Research's `testable` is `false`), or whose plan has no web
  scenario left, makes Plan `skipped`. A native client bundle is never executed, so it has no
  scenario, status, or metric.

Metrics tags for a feature run are in `skills/agentic-testing-orchestrator/references/metrics.md`.

## Propagation

A scenario's status is decided once, where its checks are judged, and copied
unchanged everywhere after:

- **Execute result**: `status`, `reason`, `blocked_by`, and `message`, derived as
  above.
- **`test_run.json`**: exactly one row per planned scenario, with that same status,
  `reason`, `blocked_by`, and `message`; a scenario with no Execute result is
  `blocked`.
- **Scenario metric**: one `agentic_testing.scenario.completed` for the run it belongs
  to, emitted by `scripts/emit_results.py` in Teardown. Its `status` tag is the scenario status (`timed_out` when a timeout stopped its
  work). It carries no `--outcome`. A failed, blocked, timed-out, or inconclusive
  one adds `--reason` and `--message`; a blocked one that did not time out also adds
  `--tag blocked_by`.
- **Report card**: that status as the card's badge, and an inconclusive scenario's
  reason shown on the card.
- **Invalid test**: the card, the comment, and the totals show a `failed` row as
  `invalid_test`, a test to correct and not a product failure, when every failed check
  has `failure_reviews` and all of them are `invalid_check` (`render_report.report_status`).
  The row stays `failed`.
- **PR comment**: every planned scenario once, named by its report card's title,
  with that status and, when blocked or inconclusive, its reason on one line.
- **Totals**: counts of those statuses, adding up to the number of planned scenarios.
- **`failure_classifications`** in `pipeline_result_v3.json`: each scenario that did
  not pass, as `"<scenario_id> (<status>)"`, under its reason from Reasons above:
  the row's `reason` for a block (`missing_localization` for that block),
  `inconclusive`, or `criteria_not_met` for a failure.

A missing scenario metric is a gap to report; a metric, card, comment, or total that
disagrees with `test_run.json` is a defect.
