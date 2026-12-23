# Feature run: deliver the outputs

Read by the Report skill's Step 5 when `run.json.run_type` is `feature`. Steps 1 to 4 have already
run: the report is published, `REPORT_URL` is set, and `check_report.py --run-id` exited zero.
A feature run is not a pull request, so nothing here touches one.

## What a feature run delivers

| Output                     | Where                                          | Failure                                |
| -------------------------- | ---------------------------------------------- | -------------------------------------- |
| The HTML report            | Step 4's `REPORT_URL`                          | `errored` (Step 4)                     |
| A Notion test doc          | One database under the test-doc parent page    | One note, never fails the run          |
| A data-seeder pull request | One `DO NOT MERGE` PR in `Faire/data-seeder`   | One note per test, never fails the run |
| The Slack thread summary   | The thread Setup opened, from the Return below | Skipped, never fails the run           |

## Rules

- **No pull request comment.** `render_comment.py` and `check_report.py --comment` are never run.
  `comment_body` is `null`.
- **Linear is never written to.** Do not create, update, comment on, or link anything in Linear.
- **Never commit to `Faire/frontend`** or any other repository. The one repository this stage writes to
  is `Faire/data-seeder`, only as the data-seeder pull request below.
- **The one Notion write is the test doc**, created under its parent page. Edit no other Notion page.
- Never put a password, token, cookie, or `E2E_TEST_TOKEN` in the Notion doc, the data-seeder request,
  or the Slack message.
- A benchmark run (`run.json` holds `benchmark_case_v3`) creates and posts nothing here and returns
  `notion_doc_url: null`, `data_seeder_pr_url: null`, `feature_notes: []`.

## Inputs

- `run.json`: `subject` (`feature-<slug>`), `source_sha`, and the `feature` object. This file reads
  `feature.feature_name`, `feature.setting_names`, `feature.notion_doc`, and
  `feature.notion_doc_parent_url`.
- `$PLAN_DIR/test_plan.json` and `$PLAN_DIR/test_run.json`, as merged in Step 1: each scenario's `id`,
  `title`, `priority`, `spec_case_ids`, `data`, `steps`, `setting_overrides`, `checks`, `status`,
  `blocked_reason`, and `inconclusive_reason`. A plan with object steps has `{step, expected_result}`
  steps and no `checks`, and its run row holds `steps` rows, each with `step_number`,
  `expected_result`, `verdict`, and `evidence`. An older run row holds `checks` rows.
- `research/research.json`, for `owners`. Download it once to `$PLAN_DIR/research.json` as
  `agentic-testing/references/handoff.md` says. If it is missing, `owners` is `[]`.

## 1. Owners

Take every `owners[]` entry of `$PLAN_DIR/research.json`. Return the distinct names, each DRI first, then
each author who is not already listed, exactly as the research gives them, at most three. Never invent a
name and never guess at a Slack id: the Slack message resolves each name itself and leaves a name as plain
text when it does not find exactly one person.

## 2. Notion test doc

Skip when `feature.notion_doc` is `false`, the Notion tools are unavailable, or a benchmark run. Create
the doc once, from the final results, so every row already holds its status. A Notion failure on any call
is one line in `feature_notes`; carry on with step 3.

State file: `$PLAN_DIR/notion-test-doc.json`, `{"database_url", "data_source_id", "rows": {"<scenario_id>": {"page_id", "status"}}}`.
When it exists, create only the rows it lacks and update the rest, so a rerun of Report never duplicates.

**Parent.** The page at `feature.notion_doc_parent_url` when given, otherwise the "Testing party bot runs"
page (page id `4142efb5c25a80ba942dd4b2e362b8cb`). Pass it as `parent: {type: "page_id", page_id}` to
`notion-create-database`. Never omit `parent` and never use a draft: either makes a private page others must
request access to. If the parent cannot be used, skip the doc and write one line in `feature_notes`; do not
fall back to a private page.

**Database.** Title `<feature_name> E2E tests (<run_id>)`. Properties:

| Property   | Type   | Values                                                                                |
| ---------- | ------ | ------------------------------------------------------------------------------------- |
| Name       | title  | the scenario `title`                                                                  |
| Scenario   | text   | the scenario `id`                                                                     |
| Priority   | select | P1 orange, P2 yellow, P3 gray, `Unranked`                                             |
| Spec cases | text   | `spec_case_ids` joined by commas; empty when none                                     |
| Status     | select | `Passed`, `Failed`, `Inconclusive`, `Blocked`, `Timed out`                            |
| Blocker    | select | `Missing seeded data`, `Needs human verification`, `Not ready to test`, `Run blocked` |
| Notes      | text   | the failure, inconclusive reason, or blocker, at most 1900 characters                 |
| Report     | url    | `REPORT_URL`                                                                          |

`Status` is the scenario's `status` from `test_run.json`, unchanged (`timed_out` is `Timed out`).
`Blocker` is set only on a `blocked` row: a seed-blocked scenario is `Missing seeded data`, a scenario
whose `blocked_reason` starts with `Needs human verification` or `Not ready to test` has that prefix, and
any other blocked scenario is `Run blocked`. Sort the view by Priority, then Scenario.

**Rows.** One per planned scenario, blocked ones included: a plan has no separate list of deferred lines.

**Page body**, in this order, leaving out an empty section:

1. A header line: Scenario, Priority, Status, and the spec cases.
2. `## Test steps`: the scenario's steps as Execute ran them (the seeded scenario's `steps` when seeded), numbered.
   For a step object, write its `step` text, and put its `expected_result` under it as
   `Expected result: <text>`; a step with no `expected_result` has no second line.
3. `## Test data`: the scenario's `data` entries, its `setting_overrides` as `name = value`, and the seeded
   entities' names and ids (never accounts' emails, passwords, or tokens).
4. `## Checks`: each check with its verdict and reasoning, taken from `test_run.json` unchanged.
   For a run row with `steps` rows, write each row's `expected_result` as the check, with its
   `verdict` and `evidence`. An older row with `checks` is written as before.
5. `## Result notes` for `passed`, `blocked`, and `inconclusive` rows, `## Note on the failure` for `failed`
   and `timed_out`: the status and its `blocked_reason`, `inconclusive_reason`, or the first failed check (the first failed `steps` row for a run row with `steps` rows).
6. `## Report`: the link to the published report (screenshots and recording live there, not in Notion).

Escape Notion markdown in free text: backslash, asterisk, tilde, square brackets, angle brackets, pipe, dollar sign, backtick, and underscore. Create the pages in batches of at most 100
with `notion-create-pages`, `parent: {data_source_id}`, and save every `page_id` to the state file. Return the
database URL as`notion_doc_url`.

## 3. Data-seeder pull request for failed tests

This keeps a failed test's fixture data recreatable: one pull request in `Faire/data-seeder` that only
carries seed scripts for CI to run. It is **never merged**.

**Select a scenario** when its `status` in `test_run.json` is exactly `failed` and its plan `data` is not
empty. Never select `passed`, `inconclusive`, `blocked`, or `timed_out` scenarios, and never select one for a
seed-capability gap or a missing seeded account alone. With none selected, open no pull request and write
`[]` to the results file below.

**Seed path.** `data/prerelease/e2e/<subject>/<scenario_id>/`, with one folder per scenario, the same across
reruns of one feature. Do not put a timestamp or the `run_id` in the path.

**Existing paths.** Clone or reuse a `Faire/data-seeder` checkout and `git fetch origin main`.

- A selected scenario whose seed path already exists on `origin/main` (someone merged despite the label) is
  skipped: `skipped: true`, `pr_url: null`, and a `blocker` naming the path. Never create a second path.
- Otherwise look for an **open** pull request whose head branch is `e2e-seed/<subject>`. If there is one,
  check it out and reuse it; if not, branch from `origin/main`.

**Seed each remaining scenario** with the `data-seeding` skill, not `agentic-testing-data-seeding-intake`:

- Request: the scenario's `data` entries, `feature_name`, `feature.setting_names`, and `scenario_id`, plus
  the ids and names of the entities the run seeded (`seeded_data.entities`), so the script reproduces or
  extends them. Never pass accounts' passwords or tokens.
- `target_directory` the seed path (regenerate it in place on a reused branch), `persistence: permanent`,
  `create_pr: false`, `use_case: e2e`, environment `prerelease`.

`create_pr: false` makes the skill generate the files and run `./run_script` without opening a pull request,
so this stage can combine every scenario in one. A scenario whose `./run_script` still fails after the
skill's retries gets `execution_success: false` and a `blocker`, and its files stay out of the commit.

**Open one pull request** when at least one `./run_script` exited zero: commit those scenarios' files
together on `e2e-seed/<subject>`, push, and open it in `Faire/data-seeder` only (or update the reused pull
request's body):

- Title `[E2E seed] <feature_name> failed-test data (DO NOT MERGE)`.
- Body: the pull request exists only so CI can recreate the data for the failed tests; **do not merge it**;
  rerun CI on it to recreate the data. List each included scenario id with its `data`, any left out and why,
  and the report link.
- Labels `run-ci` and `DO NOT MERGE` (create `DO NOT MERGE` once with `gh label create` if it does not exist,
  then retry). Do not wait for CI.

If the commit, push, creation, or labeling fails after `./run_script` succeeded, set `blocker` on every
included scenario to the failure, keep `execution_success: true`, and set `pr_url` to the pull request when one
was created, otherwise `null`.

Write `$PLAN_DIR/data-seeder-pull-requests.json`, one object per selected or skipped scenario (`[]` when
none was selected), every included scenario sharing the same `pr_url`, and upload it to
`<resources_prefix>/report/`:

```json
[
  {
    "scenario_id": "<scenario_id>",
    "data": ["<the scenario's data entries>"],
    "target_directory": "data/prerelease/e2e/feature-<slug>/<scenario_id>/",
    "execution_success": true,
    "pr_url": "https://github.com/Faire/data-seeder/pull/<n>",
    "blocker": null,
    "skipped": false
  }
]
```

Return the single pull request's URL as `data_seeder_pr_url` (`null` when none opened), and add one line to
`feature_notes` for each scenario with a non-null `blocker` and `skipped: false`, and one for each skipped
path. A run with no failed scenario that has `data` adds no line: the Slack message says so only when this file
is `[]`.

## 4. Return

The Report skill's Return, with:

- `report_url`, as in Step 4.
- `comment_body: null`.
- `notion_doc_url`: the database URL, or `null`.
- `data_seeder_pr_url`: the pull request URL, or `null`.
- `feature_notes`: the one-line notes above, in the order they happened. `[]` when there are none.
- `owners`: the names from step 1, or `[]`.
- `artifacts` also lists `data-seeder-pull-requests.json` when it was written.

The coordinator posts the Slack thread summary from these, following `agentic-testing-run-feedback`'s
feature Report message. Report does not post to Slack itself, and never fails because a Notion, data-seeder,
or Slack step failed.
