---
name: agentic-testing-report
description: Reports one run of the agentic testing pipeline on any platform. Merges every stage's results into the run file, renders, checks, and publishes the HTML report, then delivers the run type's outputs (a final PR comment for a PR run; the Notion test doc, data-seeder pull request, and author tag for a feature run). Use when the agentic testing pipeline runs its Report stage.
metadata:
  id: e87a4a58-2dec-4a9f-8e50-6b6e165f39cb
  version: 11
  product_area: AI_TOOLS
user-invocable: false
---

# Agentic Testing Report

Read the Gate and Return sections first. They define this stage's gate and
return contract.
Read `agentic-testing/references/verdict-semantics.md` in full before merging
results. It is the canonical status and propagation contract; this file only
defines Report operations.

Shared paths (`agentic-testing/...`) start from `<workspace_root>/shared-eng`.
Report reads only `test_plan.json`, the stage results, and their evidence, so it is the
same on every platform. Run in the coordinator session, not as a child, from the
platform repository's checkout. The scripts decide everything
on the page. Never edit or add to their output; re-run them instead.
Re-rendering is free and needs no device.

## Gate

Require `run.json`, handoff.md's Checkout, and a downloaded `test_plan.json`.
`merge_test_run.py` checks all three; when it prints `status: "blocked"`, return
`status: "blocked"` with its `reason`. Every other input may be missing: a
scenario missing its seeded data or its Execute evidence is reported as
blocked, and the report still renders and publishes from what is available.
Before publishing, require `check_report.py --run-id` to exit zero for the
context's `run_id`; otherwise return `status: "errored"` and publish nothing.
Its warnings, such as a missing scenario metric, go in `missing_inputs` and do
not stop the report. Read `run_type` from `run.json` and load the reference file for it once the report
is published (Step 5); a `run_type` this table does not list returns
`status: "blocked"`.

| `run_type` | Reference file                                 |
| ---------- | ---------------------------------------------- |
| `PR`       | [references/pr.md](references/pr.md)           |
| `feature`  | [references/feature.md](references/feature.md) |

Steps 1 to 4 are the same for both.

## What the page contains

An overview only; `render_report.py` is the source of truth for layout and wording.

- The pull request (or, for a feature run, the feature), the plan summary, and any
  description-vs-code mismatch, from Plan or an execute Critique, then the plan
  Critique's skill notes behind a toggle.
- The plan's `untested_changes`, each with its reason, by `kind`: "Not changed by
  this PR" for `not_in_diff`, and "Untestable from the UI" for `not_observable`, the
  changes no saved evidence can show.
- Critique output, meaning skill notes, `— Critique:` run notes, and execute Critique
  mismatches, only when `run.json`'s `critique_apply` is `true`; `merge_test_run.py`
  leaves it out otherwise.
- Timings, and the build and device the run used.
- One card per scenario: its viewport and device model when known, its settings and data,
  then a collapsible table with one row per step giving the action, the checks judged after
  it, and each check's verdict, reasoning, and screenshots, then its recording behind a
  toggle, then its Critique skill notes behind a toggle. A check with no `step` sits on the
  last step. A blocked card says why, and whether seeding or the run blocked it.

## Workflow

### Step 1 — Collect and merge

Read `PLAN_DIR` from `run.json`'s `plan_dir`. From the platform checkout, run:

```bash
python3 "<workspace_root>/shared-eng/agentic-testing/scripts/merge_test_run.py" \
  --run-json "$RUN_DIR/run.json" --coordination "<coordination file>"
```

It reads each scenario's Report inputs from the coordination file's
`scenarios.<scenario_id>` entry, as
`agentic-testing/skills/agentic-testing-orchestrator/references/critique-rerun.md`
"Report inputs" says.
It downloads what the renderer reads into `$PLAN_DIR`, writes `test_run.json`
with one row per planned scenario, and rewrites `test_plan.json` with each run's
resolved scenario and its seeding status. Its docstring and
`tests/test_merge_test_run.py` hold every merge rule. Never edit either file or
apply a Critique decision yourself; re-run the script instead. The grouping
stage reads each row's `observations` and `failure_reviews` from the published
`test_run.json`
(`agentic-testing/skills/agentic-testing-group-failures/references/failure-groups.md`).

### Step 2 — Render

Every script refuses without `test_run.json`. List the directory first: a
missing context or plan file explains a thin report as missing input rather
than a renderer bug.

```bash
ls -l "$PLAN_DIR"/pr_context.json "$PLAN_DIR"/test_plan.json "$PLAN_DIR"/test_run.json
python3 "<workspace_root>/shared-eng/agentic-testing/scripts/render_report.py" "$PLAN_DIR"
```

It rewrites `<plan_dir>/report/` and prints JSON whose counts are what you report; do not
paste the raw JSON. Exit 2 means the run held no scenarios. The report is a folder, not a
file: screenshots sit beside `execution-report.html` behind relative paths, so
`execution-report.html` alone
shows broken pictures. The renderer notes any cited evidence that is not on
disk on its check.

### Step 3 — Check

Run `check_report.py` in its V3 mode. Scenario metrics do not exist yet: Teardown
emits them from the rows this step checks, so there is no metric to compare:

```bash
python3 "<workspace_root>/shared-eng/agentic-testing/scripts/check_report.py" "$PLAN_DIR" --run-id "$RUN_ID"
```

The check exits non-zero on a
missing, duplicate, or unplanned scenario row; a status that disagrees with its
checks; a blocked row with a check that is not `blocked` or `inconclusive`;
and an inconclusive row whose `message` is missing, multi-line, or
over 120 characters. Then publish and post nothing;
return `status: "errored"` with its `problems` as `reason`. Each of the check's
`warnings`, such as a missing evidence copy, goes in `missing_inputs` and never
stops the report.
Otherwise take `scenario_totals` from the `totals` that `render_report.py` printed.

### Step 4 — Publish

Upload `test_run.json` to `<resources_prefix>/report/` and return its URI in
`artifacts`. Then publish the canonical report under the same supplied run id
and capture `REPORT_URL`:

```bash
AGENTIC_TESTING_RUN_ID="$RUN_ID" \
  python3 "<workspace_root>/shared-eng/agentic-testing/scripts/publish_report.py" "$PLAN_DIR"
```

The report lands at `test-artifacts/<pr>/<run_id>/results/execution-report.html`;
republishing that run id replaces it, and the bucket does not grant delete.
The script uploads the whole folder, prints JSON with the `url`, and posts
nothing anywhere. The link sits behind Faire SSO, so a 302 to Okta from `curl`
is not a broken upload. Seeded test credentials belong on the page; anything
belonging to a real account does not. It uses the machine's existing `aws`
identity; never supply or fix credentials for it. If publishing fails, return
`status: "errored"`.

### Step 5 — Deliver the run's outputs

Follow the reference file for the run's `run_type`, with `REPORT_URL`, `PLAN_DIR`, and the
checked `scenario_totals`. It says what to post or create, what to put in the Return object,
and what never fails the run. A benchmark run (`run.json` holds
`benchmark_case_v3`) posts and creates nothing; the reference file says what it returns instead.

Never hand-author report HTML, publish `report_v3/`, rerun, reinterpret, or drop a result.

## Return

Return one JSON object with `stage: "report"`, `status`, `report_url`,
`artifacts`, `scenario_totals`, `comment_body`, `missing_inputs`, and `reason`. A feature run adds `notion_doc_url`,
`data_seeder_pr_url`, `feature_notes`, and `owners` (see its reference file); its
`comment_body` is `null`.
