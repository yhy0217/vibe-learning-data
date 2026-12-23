# Execute mode checklist

Review one scenario's `result.json` after Execute. Judge each check on its own,
then derive one scenario decision from all of them, as Scenario decision says: `accept`,
`relabel`, `patch_plan`, or `reseed`.

Read: `result.json`, then the `resolved.json` its `resolved_uri` names, the evidence in `execute_attempt_prefix` (screenshots,
mobile hierarchy dumps, web accessibility snapshots, the `evaluate` values Execute
reports, and the run video named by `result.json` `video`), `research.md`, the PR diff at `source_sha`, the backend at the `run.json`
`Faire/backend` commit when SKILL.md step 1 checked it out, and
`agentic-testing/references/verdict-semantics.md`.

`resolved.json` is the scenario Execute ran: take its `scenario`, `seeded_data`,
and `plan_summary` from it, and never download `test_plan.json` or merge files
yourself. Download the seeded file its `seeded_uri` names only to read each
requirement's `status` in `seeded_data_status.requirements`, and the files in
`sibling_seeded_uris` only for a recipe that met the same need.

Does `resolved.json` name a `critique_verdict_uri`? If yes, a `seed` Critique
already reseeded this scenario: download that verdict and read its `rationale`.
A `reseed` you decide then says what the next seed must change beyond that
hint, since the same hint gives the same data.

When `result.json` is `blocked` and its `resolved_uri` is `null` or does not
download, Execute stopped before it had a scenario: decide `accept` with
category `genuine_block` and an empty `check_verdicts`, say so in `rationale`, and validate without
`--scenario`, still passing `--original-result result.json`. There is no evidence to
review and no scenario to patch.

Is the result not `blocked`, with a `resolved_uri` that is `null` or does not download? If yes, the scenario Execute ran is a missing required input: return `blocked` with that reason, as SKILL.md says, and never rebuild the scenario from `test_plan.json`.

## For each check

For each check, ask in this order and stop at the first yes. Write the answer
as that check's `check_verdicts` entry, as handoff.md defines it.

1. **Defect.** Does the PR's changed code run on this path and give this
   check the wrong result, as the diff or the backend it calls shows? If yes,
   `keep` it with category `defect`. Never patch or drop it, so a rerun tests
   it again. This category means a defect in the PR's change, a subset of the
   defect verdict-semantics.md defines. Is it unclear whether the `fail` comes
   from the change or from the plan? If yes, go on to step 2, and no later
   step, step 2 included, may drop the check.
2. **Out of PR scope.** Is the check about code the PR doesn't change? A check
   about untouched code is not evidence about this PR: `drop` it with category
   `test_plan_mistake`. When no check is left on the diff, `relabel` each check
   to `inconclusive` with category `invalid_check` and the message
   `Out of PR scope`; that relabel uses no rerun.
3. **Evidence and video frame.** Open every frame the check cites. A `pass` or
   `fail` whose frame does not show it is wrong, and a later step fixes it. A
   short-lived state no screenshot or element tree caught is `inconclusive`,
   never a `fail` or `blocked`. Test each `failure_reviews` classification
   against the frames and the code at `source_sha`; never copy one you did not
   confirm. Is it an `inconclusive` check that something appeared, or appeared
   in order, and does a cut video frame show it? If yes, `relabel` it to `pass`
   with category `timing_or_capture`, as Video frames says. A frame never makes
   a check `fail`.
4. **Fixable on the rerun.** Can a `patch` or a `reseed` make the check
   decidable? Ask these in order and take the first yes:
   - **Seed match.** Is the data on screen other than the accounts, entities,
     and state `seeded_data` promised? The seed also mismatched when an earlier
     attempt or Execute's own error used up mutating data, or when a
     prerequisite account setup the flow needs is missing. Does a
     `fail` or a block rest on data that is wrong, or on a requirement Seed left
     `deferred_to_execution`? If yes, `reseed` with category `seed_mismatch`,
     never `keep` it as `defect`. The rationale says what the new seed must
     change; Seed reads it. When a `created` file in `sibling_seeded_uris` met
     the same need, the rationale quotes that sibling's `request:` and
     `read-back:` as the hint Seed reads.
   - **Data cannot show the difference.** Can the seeded data not show what the
     check compares: two entities that look the same, an account state the
     scenario did not ask for that changes the value, an attribute or count no
     `data` requirement asks for, or data that cannot reach the state the check
     compares? If yes, `reseed` with category
     `seed_mismatch` when `data` already asks for the right state, saying what
     Seed must change; otherwise `patch` the `data` requirement or the step,
     with `needs_reseed` as Output says.
   - **Check soundness.** Could the check fail only because the plan encoded it
     wrongly, or because it flags an element already there before the change? If
     yes, `patch` it to a falsifiable check with category `test_plan_mistake`,
     or, with no falsifiable rewrite, `relabel` it to `inconclusive` with
     category `invalid_check`. The `invalid_check` proof rules are in
     verdict-semantics.md. With no falsifiable rewrite and no `invalid_check`
     proof from verdict-semantics.md, the answer is no: go on to the next
     question. Inside a `patch_plan` a relabel is not applied, so when another
     check forces a rerun, `patch` or `drop` this one. Does the part you patch or drop rest on a PR claim the code contradicts? If yes, also add a `discrepancies` entry, as Output says.
   - **Timing and capture.** Was the frame taken mid-transition, behind a
     spinner, or off screen, so the verdict rests on a bad capture? Off screen
     is not absent: an element missing from a list that runs past the screen
     edge is not absent until a frame shows the end of that list. If yes,
     `patch` the step so the rerun captures the state, with category
     `test_plan_mistake`.
   - **Plan expects behavior the app does not have.** Does the check expect
     behavior the app or its backend does not have by design, or behavior that
     code the PR does not change controls, as `research.md` and the diff show:
     other copy or behaviour, a response the backend does not send for this
     data, a screen that does not run the diff, an environment or timing condition the
     run cannot meet, a state shorter than the gap between frames, or a
     measurement method that does not match
     the claim? If yes, `patch` it with category `test_plan_mistake`: rewrite
     the check or step to what the code does at `source_sha`, citing file and
     line, or move it to a screen that runs the diff. When the PR's code never
     runs on the path, or the value comes from code the PR does not change, and
     that contradicts the PR description, `patch` the check to drop the clause
     that rests on it instead, or `drop` the check when no clause is left, and
     add a `discrepancies` entry with the PR's claim and the file and line that
     contradict it, as Output says. Is the contradicted claim a step the tester
     cannot do as written? If yes, no clause of a check that needs that step is
     left: `drop` each such check, the patch removes the step, and add the claim's `discrepancies` entry.
     This question never covers the PR's changed code giving the wrong result;
     step 1 keeps that check as `defect`.
   - **Drop what the change doesn't need.** Does the check or data ask for more
     than the change needs? For each check clause and data requirement, imagine
     the scenario without it. Ask: would a broken change still fail, and would a
     working change still pass? Both yes: `patch` to loosen it or `drop` it,
     with category `test_plan_mistake`. Otherwise: keep it. Decide all drops
     together, so two parts that cover each other are never both dropped.
   - **Unobservable check.** Does the run's own evidence prove the check cannot
     be seen, because it is absent from all saved evidence or capped? A
     short-lived state a cut video frame shows counts as seen. If yes, `drop` it
     with category `test_plan_mistake` only when the scenario's other checks
     still fail if the change is broken, or another scenario named in a file you
     downloaded covers the same change, and name that scenario or those checks
     in `rationale`.
   - **Overrides.** Does `override_proof` show an override was not applied, or
     does no code at `source_sha` read it? If yes, `patch` to remove it with
     every check that rests on it, with category `test_plan_mistake`. Does the
     screen need an override to render? If yes, the patch adds it.
   - **Execution mistake.** Does the evidence show Execute did not do a step as
     written, while that step works at `source_sha`, so the code there reaches
     what the step names? If yes, `patch` the check with category
     `execution_mistake`: `revised_scenario` rewrites only that step's `step`
     text so it is clearer, and, unless another check needs a `patch` or a
     `drop`, keeps every `expected_result`, `data`, and `setting_overrides`.
5. **Weak evidence.** Is the evidence still too weak for the verdict? If yes,
   `relabel` it to `inconclusive` with category `timing_or_capture`.
6. **Unexplained fail.** Does a problem the diff did not cause explain the
   result: a run that could not reach the screen or data, a backend call that
   errors or omits a field the PR reads, a screen served by a build other than
   the PR's, a translation the build did not load, or a device or runner fault?
   If yes, `relabel` it to `blocked` with category
   `genuine_block` and a `blocked_by` and `reason` pair from
   verdict-semantics.md, `missing_localization` for a translation, and name the
   call, route, or state in `message`. When the diff changed that request,
   step 1 decides. Is it a `fail` the diff, or the backend it calls, does not
   explain as the change being wrong? If yes, never `keep` it: `relabel` it to
   `inconclusive` with the category step 4 names for the cause:
   `test_plan_mistake` for a plan that expects behavior the app does not have
   by design or that unchanged code controls, or for data that cannot show the
   difference, and `seed_mismatch` when `data` already asks for the right state.
   A `relabel` with either category only turns a `fail` `inconclusive`. Did
   tracing the code path at `source_sha` find no cause? If yes, the category is
   `unclear_cause`. If it is not a `fail`, `keep` it as it is with category
   `valid_outcome`.

## Scenario decision

**Accept last.** Is the result `failed`, `inconclusive` or `blocked` with a
check that is not `defect`? If yes, `accept` only when step 4 found no patch
or reseed and steps 5-6 found no relabel. `rationale` names each step 4
question you ruled out and why. A `blocked` result with no scenario still
decides `accept`, as above.

Ask these rows in order and stop at the first that holds:

| Checks need              | Scenario decision | `needs_reseed`                                          |
| ------------------------ | ----------------- | ------------------------------------------------------- |
| Any `patch` or `drop`    | `patch_plan`      | `true` if any check needs `reseed`, else as Output says |
| Otherwise, any `reseed`  | `reseed`          | `true`                                                  |
| Otherwise, any `relabel` | `relabel`         | `false`                                                 |
| Otherwise                | `accept`          | `false`                                                 |

A `patch_plan` or a `reseed` is one rerun that carries every change and tests
every check again, so no relabel is applied, and a `defect` row's
`expected_result` stays word for word in `revised_scenario`. After a `patch_plan` with no reseed, a pass a
cut video frame proved can still count, as Carried passes says.

The scenario `category` is the first entry category in this order: `defect`,
`genuine_block`, `unclear_cause`, `seed_mismatch`, `transient_seed_error`,
`execution_mistake`, `test_plan_mistake`, `invalid_check`, `timing_or_capture`,
`valid_outcome`. With no entries it is `valid_outcome`, or `genuine_block` for
a `blocked` result. The validator derives both and rejects a mismatch.

## Video frames

For an `inconclusive` check that something appeared, or appeared in order, cut
frames from that attempt's video:

```bash
mkdir -p frames && ffmpeg -v error -i "<video>" -vf fps=4 frames/f_%04d.png
# frame n is at t=(n-1)/4 s
```

If there is no video or ffmpeg fails, skip this step. If a frame shows the
state, upload it with
`python3 "$H" upload "<resources_prefix>" critique/<scenario_id>/NN_label.frame.png <file>`,
cite it in the check's `artifacts` with its `t=<seconds>s` timestamp in
`evidence`, set the check's `source` to `critique`, and relabel the check
`pass`. A frame never shows that something did not appear and never supports
a timing claim.

## Carried passes

A rerun can miss a short-lived state again. List a pass a cut video frame
proved in `carried_passes`; the orchestrator keeps it only when the rerun
leaves that check `inconclusive`. The field is optional, and a missing one
means `[]`.

- **Frame proof.** Did a cut video frame prove an `inconclusive` check, as
  Video frames says? If yes, its `check_verdicts` entry is `relabel` with
  category `timing_or_capture`, and it may carry. Otherwise do not carry it.
- **No reseed.** Is the decision a `reseed`, or a `patch_plan` with
  `needs_reseed` true? If yes, carry nothing: new data may not match the same
  check.
- **Same check.** Does `revised_scenario` keep the row's `expected_result` word
  for word, once? If no, do not carry it.
- **Same path.** Does the patch change anything but the steps after the row's
  `step_number` in `result.json`? If yes, do not carry it. Any key of a step up
  to that one, `entry_state`, `entry_route`, `viewport`, `viewport_dimensions`,
  `locale`, `country`, `app`, `data`, and `setting_overrides` all count.
- **Entry.** Write `expected_result` with the row's text word for word, `frame_uri`
  with the frame's uploaded URI, and `evidence` with what the frame shows and
  its `t=<seconds>s` timestamp.

## Guardrails

- **Never relabel `failed` to `passed`.** Does a relabel turn the result
  `passed`? If yes, only an `inconclusive` result whose every unsettled check a
  cut video frame settles may become `passed`; any other relabel is at most
  `inconclusive` or `blocked`. Validate with `--original-result result.json`:
  the helper rejects `passed` from any other result, and any check that becomes
  `pass` without having been `inconclusive` and citing a `.frame.png` and
  `t=<s>s`.
- **Falsifiable patch.** Does a `patch_plan` fix a wrong step or a wrong check?
  If yes, each patched or loosened check still tests the change it named, on a
  screen that runs the diff, and still fails when that change is broken; the
  rationale says why. A patch never drops or loosens the clause a broken change fails, and never touches a `defect` row. With no such patch, ask: could the diff break what the check shows? Yes: keep it as a regression check, and the rationale says it does not test the change. No: `drop` it.
- **`mutates`.** Do a patch's steps now save, send, delete, or submit? If yes,
  it sets `mutates: true`, and that needs a reseed.

## Output

- **`revised_result`.** Is the decision `relabel`? If yes, write `status`,
  `reason`, `blocked_by`, `message` and `steps`. `steps` keeps each original
  row's `step_number`, `expected_result`, and evidence, changing only verdicts
  the evidence no longer supports. The other four fields follow from those rows
  as verdict-semantics.md says. Otherwise it is null.
- **`revised_scenario`.** Is the decision `patch_plan`? If yes, write the
  corrected scenario from `resolved.json`'s `scenario`, with its `app`. Its steps
  keep Seed's shape: `step`, and `expected_result` when the step has one, with
  no evidence keys. Validate it with the Plan writer and `--seeded-steps` as
  SKILL.md step 5 shows, and set `revised_scenario` to what it wrote. Otherwise
  it is null.
- **`needs_reseed`.** Is the decision `reseed`? If yes, set it `true`. Is it a
  `patch_plan` whose `revised_scenario` changes the scenario's `data` or
  `setting_overrides`, whose scenario or patch is `mutates: true`, whose
  category is `seed_mismatch`, or whose `check_verdicts` `reseed` a check? If
  yes, set it `true`; a mutating scenario has used up its data. Otherwise set it
  `false`.
- **`carried_passes`.** Is the decision `patch_plan` with `needs_reseed` false,
  and does Carried passes keep a pass? If yes, list each one. Otherwise leave
  it out or write `[]`.
- **`discrepancies`.** Did a patch or a drop remove or rewrite a clause, a check,
  or a step because the code contradicts the PR description? If yes,
  write one entry per claim in the plan's shape: `claim` is what the PR
  description says, `code_does` what the code does with its file and line, and
  `consequence` what a user sees, or `null`. Otherwise leave it out or write
  `[]`.
- **`prior_last_attempt`.** Copy `result.json`'s `last_attempt`. A rerun starts
  at the next attempt number.

Validate every critique with
`critique_helpers.py validate critique.json --scenario scenario.json --original-result result.json`.
It checks the `mutates` rule against both the scenario and `revised_scenario`,
and compares their `data` and `setting_overrides`. It also rejects a frame pass
without `source` `critique`, and a `carried_passes` entry that Carried passes
does not allow.
