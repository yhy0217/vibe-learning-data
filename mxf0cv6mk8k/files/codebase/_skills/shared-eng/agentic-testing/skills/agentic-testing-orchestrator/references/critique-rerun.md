# Critique rerun state

The single source of truth for how one scenario's Critique decisions and their
reruns change the coordination file and what Report receives. Each stage,
Seed and Execute, gets at most one Critique and one rerun. `SKILL.md` names the
stages; this file holds every rule and outcome.

## Fields

Per scenario, in the coordination file's `scenarios.<scenario_id>` entry:

| Field                     | Initial value                                                      |
| ------------------------- | ------------------------------------------------------------------ |
| `retry_count`             | `{"seed": 0, "execute": 0}`                                        |
| `final_critique_decision` | `{"seed": "none", "execute": "none"}`; `none` means no Critique    |
| `retried`                 | `false`                                                            |
| `last_attempt`            | from Execute's slim return                                         |
| `critique_uris`           | the `plan`, `seed`, and `execute` critique files that were written |
| `execute_attempt_prefix`  | `none` until an Execute returns a `result_uri`                     |
| `execute_return`          | `null`, then Execute's slim return                                 |

A Seed (rerun) uploaded its reseed file when its return names it in `artifacts`.

Execute returns a slim object. Its `result_uri` is the scenario's
`execute_result_uri`, and that URI without `result.json` is its
`execute_attempt_prefix`; the two always change together.

`sibling_seeded_uris` lists the `seeded_uri` of every other scenario whose
Seed uploaded one in this run so far; it is empty when there is none.

Disabling Critique restores the earlier behavior: rerun inputs are optional.

## Rules

- **Apply only when `critique_apply` is `true`** in `run.json`. When it is
  `false` or missing, upload the Critique file and add it to `critique_uris`,
  then handle the decision as `accept`: launch no rerun, leave every field at
  its value before the decision, and set that stage's `final_critique_decision`
  to `accept`.
- **A rerun carries one input, `critique_verdict_uri`**: the URI of the
  `reseed` or `patch_plan` verdict that drives it. Seed and Execute derive the
  rest from that file with their finder scripts: the scenario
  (`revised_scenario`, else the plan entry), the hint (`rationale`), the seeded
  file, and Execute's first attempt and internal retry. Pass nothing else for a
  rerun.
- **Reseed file.** Does the verdict reseed? If yes, `Seed (rerun)` writes
  `<scenario_id>_seeded_scenario_critique_reseed_<mode>.json`, named by the
  verdict's `mode`, and `Execute (rerun)` loads that file. A missing one blocks
  and never falls back.
- **Seeded file without a reseed.** Is it an `execute` verdict that does not
  reseed? If yes, `Execute (rerun)` loads the seeded file the run it reviewed
  loaded, so a first Execute that followed a `Seed (rerun)` keeps the `seed`
  reseed file.
- **Which stages a verdict runs:**
  - A `seed` verdict (`reseed` or `patch_plan`) runs `Seed (rerun)`, then, when
    it passes, the scenario's first Execute, both with that verdict's URI. A
    seed verdict changes only the seed, so that Execute starts at attempt 1 with
    its internal retry.
  - An `execute` verdict with `needs_reseed: true` runs `Seed (rerun)`, then
    `Execute (rerun)`, both with that verdict's URI.
  - An `execute` verdict with `needs_reseed: false` runs `Execute (rerun)` only.
    Execute takes its first attempt from the verdict's `prior_last_attempt`.
- **Record only what has happened.** After an `execute` Critique, replace
  `execute_result_uri`, `execute_attempt_prefix`, and `last_attempt` with the
  rerun's only when `Execute (rerun)` returns a valid result. A step that fails,
  is skipped, or returns no valid result leaves them alone, so the original
  result keeps the attempt prefix that produced it.
- **`retried` is `true` exactly when a rerun produced the final result** that
  Report shows, and `false` otherwise. Rows say which. Report reads it to pick
  the seeded file. It is never a metric tag.
- **`retry_count` is the cap, per stage.** Did a stage's Critique launch a
  rerun? If yes, set that stage's entry to `1`, even if the rerun fails or its
  Execute is later skipped. `accept` and `relabel` launch no rerun, so it stays
  `0`. A stage whose entry is `1` gets no second Critique and no second rerun.
- **A rerun never re-enters Critique.** Did the result come from `Seed (rerun)`
  or `Execute (rerun)`? If yes, launch no Critique for it. Whatever result a
  rerun Execute returns, after `carry_passes.py`, is final.
- **The first Execute after a reseed is critiqued.** Did a `seed` verdict launch
  this Execute after its `Seed (rerun)` passed? If yes, it is the scenario's
  first Execute: when it returns `failed`, `inconclusive`, or `blocked`, run the
  `execute` Critique on it.
- **A seed rerun feeds its Execute.** Did a `seed` verdict launch the Execute
  whose result Report shows? If yes, `retried` is `true`, whatever the
  `execute` Critique then applies.
- **`final_critique_decision` is the decision actually applied**, one entry per
  stage. A verdict `check_critique_verdict.py` prints as not `valid`, a `Seed (rerun)` that left no reseed
  file, and a rerun in the `execute` path that never produced a usable result
  are all `accept` for that stage. A stage's decision never changes the other
  stage's entry.
- **Reseed on `needs_reseed: true`**, not on `mutates` alone. The Critique skill
  sets it for every `reseed`, and for a `patch_plan` whose `revised_scenario`
  changes `data` or `setting_overrides`, whose scenario or patch is
  `mutates: true`, whose category is `seed_mismatch`, or whose
  `check_verdicts` reseed a check. A seed-mode
  verdict always runs `Seed (rerun)`, whatever `needs_reseed` says, since the
  original seed is blocked.
- **Execute Critique inputs** carry no plan or seeded file of their own: Critique
  reads the scenario Execute ran from the `resolved.json` that `result.json`
  names. Only `sibling_seeded_uris` names other scenarios' seeded files.

## Verdict check

After every Critique returns, whatever it returned, run one script with the
verdict URI from its `artifacts` (`""` when it named none) and the run's
`run.json`. An `execute` Critique also passes the `execute_result_uri` it
reviewed; nothing else is passed:

```bash
python3 "<workspace_root>/shared-eng/agentic-testing/scripts/check_critique_verdict.py" \
  --mode <plan|seed|execute> [--scenario-id <scenario_id>] \
  --verdict-uri "<critique verdict URI>" --run-json "$RUN_JSON" \
  --work-dir "$RUN_DIR/critique" [--execute-result-uri "<execute_result_uri>"]
```

- **Apply its `applied_decision`**, never the verdict's `decision`. It is
  already `accept` when the verdict is not valid or `critique_apply` is not
  `true`, so a failed check is a fail-open `accept` in the tables below.
- **Emit what it prints.** The `critique` `stage.completed` is
  `faire metrics lifecycle "${LIFECYCLE_ARGS[@]}" "${FLAGS[@]}"`, with
  `LIFECYCLE_ARGS` read from its `lifecycle_args`, one item per argument. Add
  nothing to it and change nothing.
- **Record the verdict.** Add the verdict URI to `critique_uris` when the
  script printed a `verdict_path`, valid or not.
- **Critique checks.** Is `emit_critique_checks` `true`? If yes, run
  `emit_critique_checks.py` on its `verdict_path`, as `metrics.md` "Critique
  checks" says.
- The script's docstring is the only definition of validity, the outcome, the
  reason, and the tags. It always exits 0.

## Outcomes

`Execute` below is the scenario's first Execute result and attempt prefix,
which may follow a `seed` verdict's `Seed (rerun)`. `retry_count` and
"Decision to Report" are that stage's entries. "`retried` stays" keeps the
value the Seed Critique left: `true` after a seed rerun, else `false`.

### Seed Critique: the first Seed returned `blocked`, `seed` entry `0`

| Outcome                                                                                  | `retry_count` | Decision to Report   | Report receives                                                                                  |
| ---------------------------------------------------------------------------------------- | ------------- | -------------------- | ------------------------------------------------------------------------------------------------ |
| `accept`, or Critique failed open                                                        | `0`           | `accept`             | the blocked Seed result                                                                          |
| `reseed` or `patch_plan`, `Seed (rerun)` passed and its Execute returned `passed`        | `1`           | the applied decision | Execute, launched with the seed verdict's URI; `retried` is `true`                               |
| `Seed (rerun)` passed and its Execute returned `failed`, `inconclusive`, or `blocked`    | `1`           | the applied decision | what the Execute Critique table gives for that Execute; `retried` is `true`                      |
| `Seed (rerun)` passed, but its Execute was skipped, errored, or returned no valid result | `1`           | the applied decision | the reseed file and `execute_attempt_prefix` `none`, so no Execute evidence; `retried` is `true` |
| `Seed (rerun)` failed or blocked and uploaded its reseed file                            | `1`           | the applied decision | the rerun's blocked Seed result, its reseed file; `retried` is `true`                            |
| `Seed (rerun)` timed out or returned no result, with no reseed file                      | `1`           | `accept`             | the original blocked Seed result; `retried` is `false`                                           |

### Execute Critique: the first Execute returned `failed`, `inconclusive`, or `blocked`, `execute` entry `0`

| Outcome                                                                                                      | `retry_count` | Decision to Report   | Report receives                                                                   |
| ------------------------------------------------------------------------------------------------------------ | ------------- | -------------------- | --------------------------------------------------------------------------------- |
| `accept`, or Critique failed open                                                                            | `0`           | `accept`             | Execute; `retried` stays                                                          |
| `relabel`                                                                                                    | `0`           | `relabel`            | Execute and the verdict's `revised_result`, which Report applies; `retried` stays |
| `patch_plan` without `needs_reseed`, `Execute (rerun)` returned a result                                     | `1`           | `patch_plan`         | the rerun's Execute after Carried passes, and its prefix; `retried` is `true`     |
| `reseed`, or `patch_plan` with `needs_reseed`; `Seed (rerun)` passed and `Execute (rerun)` returned a result | `1`           | the applied decision | the rerun's Execute after Carried passes, and its prefix; `retried` is `true`     |
| `Seed (rerun)` failed, blocked, timed out, or returned no result                                             | `1`           | `accept`             | Execute; `retried` stays                                                          |
| `Execute (rerun)` launched but errored, timed out, or returned no valid result                               | `1`           | `accept`             | the original Execute result and prefix stand; `retried` stays                     |

## Carried passes

An `execute` `patch_plan` with `needs_reseed: false` can list `carried_passes`:
passes a cut video frame proved, which its rerun tests again. Apply them with
one script:

```bash
python3 "<workspace_root>/shared-eng/agentic-testing/scripts/carry_passes.py" \
  --verdict-uri "<critique_verdict_uri>" --result-uri "<rerun result_uri>"
```

- **Every valid rerun.** Did `Execute (rerun)` return a valid result? If yes,
  run the script before you record the rerun, and record the `status`, `reason`,
  `blocked_by`, and `message` it prints. It changes nothing when the verdict
  carries no pass.
- **Rerun metric.** Did the script run? If yes, emit the `execute_rerun`
  `completed` event after it, from the fields it prints, so the stage agrees
  with the scenario row.
- **Rerun verdict wins.** Did the rerun judge a carried row `pass` or `fail`?
  If yes, that verdict stands. Only a rerun `inconclusive` becomes `pass`, with
  the frame as its artifact and `source: critique`.
- **Text match.** Does the rerun's `steps` hold the carried `expected_result`
  exactly once? If no, nothing carries for that row. The script never matches by
  `check_id` or `step_number`.
- **Blocked rerun.** Is the rerun `blocked`? If yes, nothing carries: a blocked
  scenario lists only `blocked` or `inconclusive` rows.
- **Status.** Did a row become `pass`? If yes, the script derives `status`
  and `reason` again, as `agentic-testing/references/verdict-semantics.md` says.
- **Message.** Does the status become `passed`? If no, the script keeps
  Execute's `message` and adds one update, "; update: check N passed", or
  "; update: checks 2, 4, 5 passed" for several rows, N being the row's 1-based
  place in `steps`. It shortens the message with "…" so it stays within 120
  characters.
- **Same prefix.** Did a check change? If yes, the script keeps Execute's file
  as `result.execute.json` and writes the merged `result.json` in its place, so
  `execute_attempt_prefix` stays the same.
- **Failed carry.** Does the script exit non-zero? If yes, record the rerun's
  own result and emit `execute_rerun` from it.
- **Readers.** Seed, Execute, and Report never read `carried_passes`. Report
  reads the merged `result.json`.

## Report inputs

Always pass every scenario's final `execute_attempt_prefix` (or `none`),
`critique_uris`, `final_critique_decision`, and `retried`, as values, even when
Critique did not run, and `execute_return`. They stay in the scenario's
coordination entry, which `merge_test_run.py` reads, so nothing is retyped.
`final_critique_decision` carries both stage entries. Report takes the scenario, its seeded file, and the
verdict that drove it from the `resolved.json` of the run behind that prefix,
and never picks an attempt or decision by what exists in S3 when they are
passed. A scenario with no Execute uses
`<scenario_id>_seeded_scenario_critique_reseed_seed.json` when `retried` is
`true`, else `<scenario_id>_seeded_scenario.json`: only a seed rerun can leave a
scenario with no Execute. Its S3 fallback is only for a run
that passes no Critique fields at all. Unless `critique_apply` is `true`, the report
and PR comment show no Critique output; Critique events and metrics are unchanged.
