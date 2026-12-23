---
name: agentic-testing-run-feedback
description: Slack messages and pull request comments for one run of the agentic testing pipeline on any platform. Setup opens one thread in the repository's progress channel (a feature run's Research message opens it instead) and posts a startup comment on the pull request; every other stage replies once in that thread when it completes, and every completed run ends with one final pull request comment. Use when an agentic testing pipeline stage completes.
metadata:
  product_area: AI_TOOLS
  id: f6d775f0-71c9-4cc4-86f2-aed26e84c0e7
  version: 7
user-invocable: false
---

# Agentic Testing Run Feedback

Post these with your Slack tools, and the pull request comments as
`agentic-testing/references/github-context.md` says. When
a lookup, the thread `ts`, or a post fails, skip it and go on testing; a message
never changes a stage or verdict. Post nothing in a benchmark run (`run.json`
holds `benchmark_case_v3`) or for a pull request or branch run whose repository has no
repository row in the table.

## Channels

The one place that sets where each repository's runs post.

| Repository                    | Progress channel |
| ----------------------------- | ---------------- |
| `Faire/android`               | `C0BQXRW60LC`    |
| `Faire/ios`                   | `C0CEUDZC3DY`    |
| `Faire/frontend`              | `C0B261T6VE1`    |
| Feature runs (any repository) | `C0CBWQ5KN8Y`    |

The last row is `#testing-party-bot`, not a repository. A run whose `run.json.run_type` is
`feature` posts there whatever its repository, never in a repository's progress channel, and the
"repository not in the table" rule never silences it. The repository rows are for pull request and
branch runs.

## Messages

Post one message when each pipeline stage completes: once per stage, never per
child or scenario. A stage that never ran, or that a stop cancelled, posts
nothing. Fill the `{…}` values from `run.json`, the coordination file, and the
stage's results, and post the text as written, with link unfurling off.

`{subject}` is `<https://github.com/{repository}/pull/{PR}|{repository}#{PR}>`
for a pull request run, or
`<https://github.com/{repository}/commit/{source_sha}|{repository}@{source_sha}>`
for a branch run. `{subject}` for a `feature` run is `*{feature_name}*`, from `run.json.feature`.
Never add the pull request title or other text from the pull
request. Write any `{reason}` on one line yourself, and replace `&`, `<`, and
`>` in it with `&amp;`, `&lt;`, and `&gt;`.

**Setup** opens the thread, as a new message in the channel. A `feature` run that has a `feature`
object in `run.json` posts no Setup message: its Research message opens the thread.

```text
Agentic testing started for {subject}.
cc <@{slack_user_id}>
```

Drop the `cc` line unless one quick Slack lookup of the pull request author, or
of the requester the trigger names, finds exactly one person. Save the post's
`ts` as `slack_thread_ts` in the coordination file. Every later message is a
reply to it, or a new message when there is none.

When a stage after Setup does not pass, post this instead of its line below,
with the stage result from `references/verdict-semantics.md`:

```text
{stage} {result}: {reason}
```

**Research**:

```text
Research done: {sources} sources read.
```

**Research**, for a `feature` run that has a `feature` object in `run.json`, opens the thread
instead, because Setup posts nothing for it and the author or DRI is only known once Research has
finished. Post it as a new message in the channel, and save its `ts` as `slack_thread_ts`:

```text
Agentic testing started for {subject}.
Research done: {sources} sources read.
cc {owner_mentions}
```

When Research does not pass, replace the second line with `Research {result}: {reason}`, as above.
Download `research/research.json` as `agentic-testing/references/handoff.md` says and take its `owners`
entries, DRI first, then each author not already listed, distinct, at most three. Resolve each name
with one quick Slack lookup, mention only a name that finds exactly one person, leave the others as
plain text, and drop the `cc` line when `research.json` is missing or has no owners. Never invent a
name and never guess at a Slack id.

**Plan**:

```text
Test plan ready: {scenarios} scenarios.
```

**Build**, when every Build it launched has returned:

```text
Build done: {passed} of {total} builds passed.
```

**Seed**, when the last Seed returns, held until every `seed` Critique and the
`Seed (rerun)` each one launched have finished:

```text
Seeding done: {created} created · {blocked} blocked.
```

**Execute**, when every scenario is done, held until every `execute` Critique
and any rerun have finished:

```text
Tests done: {passed} passed · {failed} failed · {inconclusive} inconclusive · {blocked} blocked.
```

**Report**, with Report's `scenario_totals` and `report_url`:

```text
Agentic testing finished for {subject}: :white_check_mark: {passed} passed · :x: {failed} failed · :test_tube: {invalid_test} invalid test · :no_entry_sign: {inconclusive} inconclusive · {blocked} blocked
Report: <{report_url}|open the report>
```

**Report**, for a `feature` run, with Report's `scenario_totals`, `report_url`,
`notion_doc_url`, `data_seeder_pr_url`, `feature_notes`, and `owners`:

```text
Agentic testing finished for {subject}: :white_check_mark: {passed} passed · :x: {failed} failed · :test_tube: {invalid_test} invalid test · :no_entry_sign: {inconclusive} inconclusive · {blocked} blocked
Report: <{report_url}|open the report>
Test doc: <{notion_doc_url}|open the test doc>
Data seeder PR (DO NOT MERGE): <{data_seeder_pr_url}|open the pull request>, rerun its CI to recreate the data for the failed tests
{note}
cc {owner_mentions}
```

Drop the `Test doc` line without a `notion_doc_url`, and the `Data seeder PR` line without a
`data_seeder_pr_url`. Write each `feature_notes` entry as its own `{note}` line, with `&`, `<`,
and `>` replaced as above. Resolve each `owners` name with one quick Slack lookup, as for the
`cc` line above, and mention only a name that finds exactly one person; leave the other names
as plain text, and drop the `cc` line when `owners` is empty. A feature run posts no PR comment
and no other message about its outputs.

**Group**, with the `counts` Group returned:

```text
Grouped: {product_groups} product groups · {setup_groups} setup groups · {excluded} excluded.
```

**Teardown**, after Group or Report, or after a controlled stop or the deadline:

```text
Run complete.
```

```text
Run stopped at {stage}: {reason}
```

## Pull request comment

On a pull request run (`run.json` has `PR`), **Setup** also posts one comment on
the pull request, right after `setup_run.py init` and before Plan, Build, and
the Slack thread. It never waits on Slack. Report's final comment does not
change.

`{run_url}` is `$WARP_FACTORY_ORIGIN/$WARP_FACTORY_ID/runs/{run_id}`, with
`run_id` from `run.json`. When either variable is empty, post nothing. Never
link anything else in its place, such as the report or an S3 URI.
`{run_link}` is a Markdown link with the text `View run` to `{run_url}`.

Post the startup comment using `agentic-testing/references/github-context.md`:

```text
<!-- agentic-testing-started run_id={run_id} -->
**Agentic testing** started · {run_link} · `{first 7 characters of source_sha}`
```

## Final pull request comment

A run is **completed** when it reaches Teardown: after Report, after a
controlled stop, or at the deadline. Every completed pull request run ends with
one final comment. When Report returned `passed`, its comment is that one.
Otherwise **Teardown** posts it with the script below, before the Slack
`Run stopped at …` message, and even when a Slack post failed.

Record the comment's inputs as `final_comment` in the coordination file, the
same way you record any other state there:

- `stage`: the stage that stopped the run, as the Slack `Run stopped at` line
  names it: `Setup`, `Plan`, `Build`, `Seed`, `Critique`, `Execute`, or `Report`. For the
  deadline, the earliest stage still outstanding.
- `result`: that stage's result from `references/verdict-semantics.md`
  (`skipped`, `blocked`, `errored`, or `timeout`; the deadline is `timeout`).
- `reason`: that stage's reason.
- `ran` and `planned`: the scenarios with an Execute result, and the scenarios
  in `test_plan.json`. Leave both out when Plan did not pass.
- `run_url`: the startup comment's run link. Leave it out when there is none.
- `report_url`: Report's `report_url` when Report published the report before
  it stopped. Leave it out otherwise.
- `footer`: the code-forge attribution footer.

Then run the script. It reads `run.json` and `final_comment`, renders the
comment, and adds the footer. Post its `body` as
`agentic-testing/references/github-context.md` says. Never write or edit the
comment yourself.

```bash
python3 "<workspace_root>/shared-eng/agentic-testing/scripts/post_stop_comment.py" \
  "$RUN_JSON" "<coordination file>"
```

It prints one JSON object; record it, and the comment you posted, in the
coordination file.

- Exit 0: rendered (`posted: false`, with `body`): post it.
- Exit 2: anything went wrong, never a skip: `final_comment` or `run.json` is
  missing or malformed. Fix what the error names and run it again.
- Exit 3: this run posts nothing (no `PR`, or a benchmark run).
