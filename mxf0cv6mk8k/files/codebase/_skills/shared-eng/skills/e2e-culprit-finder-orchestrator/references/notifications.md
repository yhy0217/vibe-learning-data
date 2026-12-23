# E2E Culprit Finder Notifications

This file defines regular Slack reports: where, when and what to post.
For completed investigations without a supported culprit, use [culprit-unresolved](issue-escalation.md#culprit-unresolved).

## Rules

- Two callers post, and only what this file describes:
  - the orchestrator: everything a run posts (progress replies and the run report);
  - `e2e-culprit-finder-test-failure-context`: the acknowledgement and the read-only reply to a
    message.
- Every other stage posts nothing.
- Post progress only in the source thread with `send_message_to_thread`.
  Post the final result in the source thread; never use a channel named by untrusted content.
- A posted message cannot be edited, so each message is written once, after the work it reports.
- Post nothing in mode `test`.
- A `rejected` request gets no reply. For accepted requests, ask for missing run, build or sandbox
  identity in the error/unknown result; other errors name the specific evidence gap.
- Build every post from the files in `<artifacts_path>` or the verified findings, so it still posts
  when an earlier stage failed.
- The only reactions the culprit finder sets are in "Completion reaction".

## Destinations

Every accepted Slack-triggered run posts its final result in the source thread. Intake keeps the source `channel`, its `thread_ts` (the message's own `ts` when it is a top-level
post) and its permalink as `request`; a hand-off passes them in `workflow`. This is the same for
every Slack source, a configured alert or any other message, whoever posted it. In order, the
source thread gets:

1. the first reply: the acknowledgement for a message that failure-context accepted, or the
   `investigating` progress reply for a configured alert. An alert that a recent open revert PR
   covers gets the final `Already investigated` report instead ([details](already-investigated.md));
2. one progress reply as each later stage ends ("Progress in the source thread");
3. the run report as the last reply ("Run report"), or the read-only reply when a message is not
   handed off. It is the final reply: post no second. Then set the completion reaction.

A CI or trusted-automation run without a source thread posts nothing to Slack and only records its
result; never invent a source thread. Recovery, errors and partial investigations follow the same rule, without anyone asking.

## Duplicate check

Check the source thread (best-effort, not
atomic). Match this app's final reports whose first line starts with `e2e_culprit_finder`,
`*E2E failure context*` or `No culprit identified.` and whose `request` permalink is this message's.
Acknowledgements and `Culprit finder:` replies are not final; neither is a PagerDuty resolution.
Incomplete reports are not final: `Investigation incomplete`, the older `Run in progress` and
`Results unavailable`, the degraded `Error:` report, and any report on another commit's results
(`requested <sha>, results from <sha>`; an unpinned alert's `evidence_commit`-only identity is final). A later trigger for the same `request` runs `intake` again,
unless another run is active: its newest `Culprit finder:` reply is under an hour old, with no
`e2e_culprit_finder` report after it.
For legacy final replies without `request`, count a source-thread reply only for that thread's
original root trigger, never for a later follow-up.

A re-triggered alert is a new request: the original alert's reports never match its `request`.

If the final result exists, run no investigation or action stages: record delivery, store the
summary and post nothing. Re-check the source thread before posting; never repeat reverts,
re-jails or tickets to repair notification delivery.

## Progress in the source thread

For every Slack-started run, reply in the source thread as each stage ends: one line of at most 300
characters that starts with `Culprit finder:`, never with `e2e_culprit_finder` or an alert header.
Skip a reply whose first line this run already posted, and post no progress after this run's final
reply. Count only replies after this run's trigger message. A new run after an incomplete report
posts its own progress. After a hand-off, the acknowledgement replaces the first row. To fit, shorten
`<reason>`, then end lists with `+N more`.

| When                                        | Reply                                                                                                          |
| ------------------------------------------- | -------------------------------------------------------------------------------------------------------------- |
| `intake` starts                             | `Culprit finder: investigating.`                                                                               |
| `intake` ends                               | `Culprit finder: intake: <repo>/<project> (<run type>), <current status>; <B> buckets from <F> failing tests.` |
| `investigate` ends                          | `Culprit finder: investigation: <n> revert, <n> re-jail, <n> follow-up.`                                       |
| `critique_culprit_verdict` reviewed buckets | `Culprit finder: critique: <n> confirmed, <n> downgraded, <n> overridden.`                                     |
| `resolve_action_plan` ends                  | `Culprit finder: plan: <n> reverts, <n> re-jails, <n> blocked.`                                                |
| `execute_actions` ran in production         | `Culprit finder: actions: <revert PR URLs, re-jails and tickets, or none>.`                                    |
| A stage failed or its check blocked the run | `Culprit finder: stopped at <stage>: <reason>.`                                                                |

A stage that is skipped by design posts nothing: a stage after a non-`investigate` verdict, a
critique with no High or Med revert bucket, and actions outside production. The run report is
always the last reply.

## Acknowledgement

Only for a message, and only once failure-context accepts it. Reply `Taking a look` with the
supplied run or conversation link. Never invent a link. A rejected message gets no reply at all.

## Run report

For a recovered unpinned Slack request, use "Recovered alert reply" below instead of the general template.
For other outcomes, use the general template in the destination above.

Use these status words:

- **Recovered**: exact-test history satisfies intake's recovery rule, including the clean
  sequence or verified mitigation for recurring failures.
- **Still failing**: verified hard failures remain unresolved across the checked window, even
  when the latest build passed.
- **Project regressed**: Test Tracker has an ongoing project regression for it (intake's
  project-level check). A kind of still failing: say it even when no test failed twice.
- **No current failures**: the checked window has no unresolved failed tests. No follow-up is needed.
- **Investigation incomplete**: a tool, auth or access error blocked the lookups, or the history
  had no usable results. It is not a finding about the tests.

Mention skipped, jailed or missing tests, but do not call them recovered.
Report the build status separately. A green build or emoji does not prove that a test recovered.
Include test counts, evidence links and any lookup error. Do not claim the alert cleared without checking it.

For an unpinned alert, `Status:` gives the interval, failed/total completed runs and `latest_run`
SHA, separately from `evidence_commit`; for a regressed project it also says `project regressed`
with its failed run count. One green run cannot justify no action.
If commits were not investigated, say so; do not imply a culprit was ruled out.

An alert reply answers the current status of its `(repo, project, run_type)`.
Use the checked alert window and its matching runs from intake, not the newest repo-wide SHA. If those results are
available, omit misses at unrelated SHAs, `DEFAULT` lookup diagnostics and `exact_match=false`
fallback narration. Those explain a lookup attempt, not the tests' state or cause.
If the latest matching results truly cannot be resolved, name the missing tuple or status plainly
under `Unknown:` for a non-error outcome. An `error` verdict reports `Investigation incomplete:
<gap>`. Do not present an internal lookup failure as `Cause:`.

Post once per destination with bare URLs: at most 7 lines and 900 characters.
`Status:` or `Unknown:` replaces `Cause:`, except for unpinned `investigate` reports:
keep `Cause:` and add `Status:` after `Suspect:` (at most 8 lines and 1,000 characters).

```text
e2e_culprit_finder: <outcome>
<one-line failure identity: sandbox id, or repo+project+commit (an alert with no commit anchor shows the `evidence_commit` SHA; when the latest run is green, add its SHA on the `Status:` line)> · Build: <trigger_from, or "unknown">
Cause: <root_cause>   (or `Status: <counts, SHA, source, jail>` / `Unknown: <missing fact>`, see below)
Suspect: <suspected_change.repo>[@<suspected_change.sha>, or " (no commit identified)"] · <confidence>
Status: <interval, failed/total completed runs, latest_run SHA>   (only an unpinned `investigate` report)
Test results: <test tracker URL>
Ticket: <Linear URL (reused or new) | "not filed: <reason>">   (only with a `test-needs-update` bucket)
```

`<outcome>` is the final output of the run: what it changed, or why it changed nothing. Name every
action the run took, reverts first, separated by semicolons:

- A revert PR: `Revert PR opened <PR URL>`, or `Revert PR reused <PR URL>` when the plan entry's
  `pr_already_existed` is true.
- A re-jail: `Re-jailed "<test title>" (<project>, <platform>) under <ticket> · <reason>` for a
  re-jail entry with `status: completed`. For several tests, name the first and add `+N more`. A
  test that was already jailed: `Already jailed "<test title>" under <ticket>`.
- A revert entry that is `blocked` or `failed`: `Revert not opened: <failure_reason>`.
- A `dry_run` entry (mode `local` or `shadow`): `Would revert <sha>` or `Would re-jail "<test>"`.
  Nothing changed.
- Nothing to act on: `Follow-up only, nothing changed: <follow_up_reason>`, `No action: recovered`
  or `No action: no real failures`. When an existing jail covers the alert's failing test, use
  `No action: existing jail <ticket> mitigates the failing test` instead; it is not recovery.
- A failure: `Investigation incomplete: <gap>` for an intake `error`, `Needs follow-up: <reason>`
  for a later failed step, and
  `Action plan unavailable: check the workflow run` when `revert-dispatch-plan.json` is missing,
  except after an intake `error`, `recovered` or `no-real-failures` verdict, which skips planning
  (see Degraded report). Always name the failed check or missing fact.

Where each line comes from:

- `root_cause`, `confidence` and `suspected_change`: from `investigation-result.json`.
- The outcome: from `revert_entries[]` and `re_jail_entries[]` in `revert-dispatch-plan.json`, the
  intake verdict and `follow_up_reason`.
- With no identified commit, print `Low` (or `unknown` if the finding says so).
- When `intake-lookups.json` has an `evidence_commit` that differs from `requested_commit`, the
  identity line shows both (`requested <sha>, results from <sha>`). Exception: an unpinned alert
  whose `evidence_commit` the alert status lookups chose shows only `evidence_commit`, with
  `latest_run` on the `Status:` line; it is a final report, not a different-commit one.
- For `recovered`, `no-real-failures` and an existing-jail outcome there is no investigation. Put
  the project counts, SHA, MCP completion source and jail ticket from `intake-lookups.json`
  on a `Status:` line instead of `Cause:`, and leave the `Suspect:` line out.
  A lookup error uses `Unknown:` for the missing fact, not `Cause:`. Tool failures are not a
  root cause of the tests.
- `Ticket:` comes from `follow-up-tickets.json`. Leave the line out when no bucket is
  `test-needs-update`.
- `Test results:` is the first of these that exists. Never write any other host or path, and
  leave the line out when no link can be built:
  1. `e2e_report_url` from the plan.
  2. The `test_tracker_url` input (`workflow.test_tracker_url`).
  3. `https://dev.faire.team/tests/runs/<e2e_project>/<test_tracker_run_id>`. Take the id from
     `investigation-result.json` and `e2e_project` from `resolved.inputs.e2e_project`.
  4. `https://dev.faire.team/tests?project=<project>&repoUnderTest=<repo>`, with URL-encoded
     values. Use the run's repo (for `all`, the one repo all failing buckets belong to, else
     `unknown`). Project links are report-only.

### Recovered alert reply

Lead with the result in plain language and, when the cause is known, say why it recovered, using
at most 6 lines and 1,100 rendered characters:

```text
e2e_culprit_finder: Recovered. <No culprit identified.|Reverted <PR URL>.> The tests now pass in the latest matching <main|smoke> runs.
Impact: <project> failed from <first failing time> to <first passing time> UTC. <N> previously failing test/group combinations passed in <M> latest matching runs, including <build or Test Tracker run link>.
Why it recovered: <recovery_cause summary, with its evidence link>
Next: No revert needed. <optional hedged step>
request: <triggering Slack permalink>
```

The `request` line follows the "Source Slack message" rule and counts toward the 6 lines.

`Why it recovered:` comes from `recovery_cause` in `intake-lookups.json`:

- `fixed`: name the revert or fix PR (title, URL, merge time) and the passing commit that contains
  it. For a revert, the first line says `Reverted <PR URL>.` instead of `No culprit identified.`
- `flaky`: say the same commit passed on a retry or rerun, and cite it.
- `environment`: name the verified change and its time.
- `unknown`: leave the line out. Never guess or name a nearby PR.

`Impact:` gives the failure window and counts. Say "CI only" or "no customer impact" only when the
evidence shows it; otherwise make no customer-impact claim. Add a hedged next step in `Next:` only
when the cause supports one ("Consider ...").

Use this reply only for a `recovered` verdict: intake identified failing tests and verified their
later passes. A `no-real-failures` alert never uses it. It uses the general template with
`No action: no real failures` (or the existing-jail line when a jail covers the failing test), and
the `Status:` line says `No unresolved failing tests in <from>–<to> UTC (<K> completed <main or
smoke> runs, <F> failed)` only when no failing test was identified in any checked run. For the jail and
flaky-only cases, use the counts, SHA and jail ticket as the general `Status:` rule says. Never
say tests recovered.

Take the wording, counts and run type from the verified exact-test observations in
`intake-lookups.json`; use smoke rather than main when appropriate. If tests have different
pass histories, report the minimum verified run count or describe them separately. Include the
latest passing SHA and completion time when available. Do not call the tests flaky without
same-code retry or repeat-run evidence. "No culprit identified" means none was established,
not proof that no commit caused the earlier failures.

Add "The alert is now resolved" only after verifying the exact monitor group or PagerDuty
resolution. Otherwise say nothing about the alert; it clears on its own. Do not include internal
lookup errors or optional metrics failures when they did not prevent this verified conclusion. An
actual unresolved evidence gap uses the error report, not this reply.

### Re-triggered alert

Start `<outcome>` with `Re-triggered after <earlier action from prior_run>.`, such as `revert PR
<PR URL> (open, merged, or merged and deployed)`. A merged revert not yet deployed to the failing
run's environment is expected to keep failing: never call it failed, and never repeat it.

### Degraded report

Use this form only when a required investigation or planning stage failed. An intake verdict of
`recovered` or `no-real-failures` skips those stages, so an absent plan is expected, not an error.
Report its verified counts, completion source and existing mitigations instead. An intake `error`
verdict also skips those stages. Report `Investigation incomplete: <gap>` instead.

If `revert-dispatch-plan.json` has `investigation_missing: true`, or a required
`resolve_action_plan` wrote no plan, post this degraded form once per required destination:

```text
e2e_culprit_finder: Error: investigation failed before producing a finding — check the workflow run for details
<failure identity as above> · Build: <trigger_from, or "unknown">
```

### Source Slack message

If the run came from a Slack message, end the report with the triggering Slack permalink labelled `request`. A run started by a PagerDuty
resolution event uses the original alert's permalink as `request`, never the resolution event's, and re-check that
exact link before posting. A re-trigger reply is the exception: its own permalink is the `request`. For several projects, separate the reports with `<repo>/<project>`
headers. Do not edit earlier posts.

### Report content

Keep the report within the limit above. Drop optional detail before the link.

- Include landed mitigations and lookup errors that limit the conclusion. Keep optional metrics
  failures and irrelevant repo-wide lookup misses in the artifacts, not the alert reply.
  A merged revert is not verified recovery. Include
  open related reverts for any action.
- For a failure, give the `failure_class` (`test` or `infra`), expected vs actual, and the
  supported cause. Label what is unknown. When there is no revert PR, suggest one or two hedged
  next steps ("Consider ..."). For `error`, `recovered` and `no-real-failures`, explain that
  state. Invent no failure and no next step.
- Report each bucket's recommendation separately from its execution status (jail tickets, MCP
  errors).
- Always include verified ticket links from existing actions in the source-thread report.
- `test-needs-update` follow-up: say the test is stale or broken, that no commit is to blame, and
  that the `Ticket:` line shows who owns the fix.
- For infrastructure reverts, report the culprit repo and SHA separately from the affected app run.
- A revert whose plan entry has `open_fix_prs`: name them in the outcome after the PR URL
  (`· open fix PRs (unmerged): <urls>`). They never replace the revert.
- A revert whose plan entry has `test_update_needed`: say the change is intentional but left a test
  stale, that it was reverted, and that the PR description gives the recovery order. No `Ticket:`
  line.
- Project regressed: say `Project <project> regressed` with its failed run count, the shared
  error, how many distinct tests failed and the first failed run and last pass. With no supported
  culprit it is still a finding: say something shared is off and give one hedged next step. List
  tests only as a count and a few examples.
- Recovery: give the project counts, SHA, completion time, run link and, when known, why it
  recovered. Make no repo-wide health claim.
- Repo-only alert: name the investigated project's pipeline and build link, then list each other
  entry in `failing_pipelines` from `intake-lookups.json` as
  `Also failing, not investigated: <pipeline> <build link>`.
- Clearance: say the alert is resolved only after verifying the exact monitor group or PagerDuty
  resolution. Otherwise say nothing about it.
- Name a failed lookup by its tool and error; it is not the tests' state.
- For an intake `error`, `recovered` or `no-real-failures` verdict, read
  `<artifacts_path>/intake-lookups.json` (if present). Use its MCP counts, completion source,
  jail entries and tickets. For `error`, name the gap and the commits checked. Do not report a
  count mismatch, browser SSO, or optional metrics failure as a gap.
  A passed build with an existing jail is a mitigated outcome; it does not prove the jailed test passed.

### Record the result

After the delivery, update `<artifacts_path>/notification-result.json` immediately. Keep
`channel`/`thread_ts` as the source reply coordinates. Use null when nothing was posted and record
the error. Mode `test` writes nothing.

```json
{
  "channel": "<source reply channel, or null>",
  "thread_ts": "<ts of that message, or null>",
  "delivery_errors": []
}
```

Return this JSON:

```json
{
  "culprit_finder_channel": "<channel posted, or null>",
  "culprit_finder_thread_ts": "<ts-or-null>"
}
```

### Store the summary

Skip this in mode `test`. After the run report is posted, or written for a run with no source
thread, write `<artifacts_path>/investigation-summary.json` as
[`contracts/investigation-summary.schema.json`](../../../faire-agentic-workflows/e2e-ops/contracts/investigation-summary.schema.json)
defines it:

- `report`: the exact run report text.
- `repo`: the name of the repository the run investigated: the run's `repo` when it is `frontend`
  or `backend`; for a cross-repo run (`all`), the suspected change's repository; otherwise empty.
  Never write `all`.
- `trigger.source`: `ci` for the CI workflow; `slack_automatic_notification` for a configured
  alert; `slack_user_input` for any hand-off from failure-context, whoever posted the message; `manual` when a person started the run outside Slack and CI. An automated
  dispatch that is none of these has no value: write no summary and log the gap.
- `investigation_result`: built only from this run's files. `outcome` is the strongest action in
  `investigation-result.json` (revert, then re-jail, then follow-up), or the intake verdict
  (`recovered`, `no-real-failures` or `error`) when nothing was investigated. `actions` has one
  entry per bucket from `revert-dispatch-plan.json` and `deduped-results.json`. `steps` has one
  entry for each stage this run reached, in order, with its status and a one-line result from that
  stage's files. Never add a stage that did not run.

Then upload it:

For a delivery-only retry, reuse the matching stored summary when available. If neither the
summary nor the original run files is available, log the gap instead of inventing outcomes or stages.

```bash
python3 "<resolved.shared_eng_path>/faire-agentic-workflows/e2e-ops/scripts/upload_eval_fixture.py" \
  --summary "<artifacts_path>/investigation-summary.json"
```

It validates the file and copies it to the eval corpus with the same key layout as
`final-run-outcome.json`. It prints one JSON status line. Keep that line in the run's log, and do
not retry. A failed upload never changes what was posted.

## Read-only reply to a message

`e2e-culprit-finder-test-failure-context` delivers this read-only result in the source thread. It starts
`*E2E failure context*: <verdict phrase>.` and is built from the skill's `verdict`, `text` (one
line: the conclusion, or the reason when unknown), evidence links, `next`, and the triggering Slack
permalink labelled `request`. Every verdict but `unknown` needs a link to the source that proves it.

Use one line of `text` for the conclusion or the reason when unknown. For an accepted request,
evidence errors produce an `unknown` reply that names the limitation. If the run identity is
missing, ask for the run link. If a required handoff capability is missing, retain the supported
verdict and ask a human to run the culprit finder.

When later runs fail with the same signature, say "failing consistently", with the count of runs
and the first failing run. Suggest a rerun or rollout wait only when the finding supplies evidence.
For a merged revert, state the verified deployment status; unknown is not "not deployed".
Describe an existing jail as mitigation, not recovery. Say "not a bad commit" only with
prior-commit evidence in the finding.

When the finding requires owner follow-up, use its verified owning pod and `next` action.
Mention only a Slack ID confirmed with `read_user`. A recent git author is a familiar contributor,
not a confirmed owner.

Count the rendered length by stripping `https?://\S+` and taking the character length. Aim for 500
characters; over 800 is a hard fail. If it exceeds 800, shorten once and keep every link. If it is
still over 800, do not post the long draft: post the short stub
`*E2E failure context*: unknown. Reply exceeded 800 characters.` plus the `request` permalink.
Run the duplicate check again just before posting. Use `send_message_to_thread` for the source
reply; skip it if already present.

A run handed off to the orchestrator ends with the run report instead.
Either way, set the completion reaction after the final reply.

## Completion reaction

After the final reply is in the source thread (posted now or found by the duplicate check), react
on the message that `request` links to. Skip this if that reply failed to post, for
`Run in progress`, in mode `test`, for a `rejected` message, and without a source thread.

- `:x:` when every outcome is an error: `Investigation incomplete`, `Needs follow-up`,
  `Action plan unavailable`, a `blocked` or `failed` `Revert not opened`, the degraded `Error:`
  report, an `unknown` read-only reply, or the 800-character stub.
- `:white_check_mark:` otherwise. `Follow-up only, nothing changed` (also
  `investigation-incomplete`) is a delivered result, not a failure.

Add it with `slack_add_reaction`, then remove this app's `:eyes:` and opposite terminal reaction
with `slack_remove_reaction`; never a person's. This is best effort: a missing reaction, tool or
call never fails the run or causes a repost; record failures in `delivery_errors`. A reaction the
integration adds after the run ends stays.

## Runtime return

Return one sentence that points at the `notify` report and gives the stage reached and the action
counts (`revert_count`, `completed_revert_count`, `failed_revert_count`,
`unresolved_revert_count`, `re_jail_count`). A run that stopped in `intake` returns only its
verdict and reason. A run that ended on a `rejected` message, a trigger-gate failure or a duplicate stop returns
`rejected`, `gate-failed` or `duplicate` and the reason, with no report pointer. A run that ended on
`Already investigated` returns `already-investigated` and the PR URL. A run that could not post (posting is the missing capability) returns
the missing capability and `invalid_context`, with no report pointer.
