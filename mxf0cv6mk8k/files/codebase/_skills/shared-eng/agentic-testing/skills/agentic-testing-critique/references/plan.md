# Plan mode checklist

Review `draft_test_plan.json` before any Seed or Execute runs. Allowed decisions:
`accept` or `patch_plan`.

Read: the draft plan, `research.md`, `pr_context.json`, the PR diff at
`source_sha` (`git diff` against the base in `pr_context.json`), the backend at
the `run.json` `Faire/backend` commit when SKILL.md step 1 checked it out, and the
`platform_file` and any `platforms/*.md` it names.

## Checklist

Challenge the plan against the code: can the client and the backend at these
commits produce each scenario as written? Check only what the list below covers.

Each step has a `step_evidence` behind its `step` and an
`expected_result_evidence` behind its `expected_result`, the step's check.
Items 1 and 2 test each on its own, so a step that works never vouches for its
expected result.

For every scenario, in order:

1. **Step evidence.** For each step, open its `step_evidence`. Ask: does that
   file and line, symbol, or spec source show the tester can do this step, with
   the control, route, or flow it names present at these commits? Yes: keep the
   step. No: rewrite the step to the path the source or the code shows, citing
   it in `step_evidence`. With no path to it, drop the step with its expected
   result and every check that needs the step, and if its change is left with
   no check, list it in `untested_changes` with the kind **Untested kind**
   gives. When the step rests on a PR claim the code contradicts, never rewrite it toward the code: drop it as above, and add a `discrepancies` entry, as item 2 says.
2. **Expected result evidence.** For each step, open its
   `expected_result_evidence`. Ask: does that file and line, symbol, or spec
   source show what the check states? Yes: keep the check. No: patch the check
   to what the source shows, citing it in `expected_result_evidence`.
   - **Quoted text must match the code.** When a check quotes text the user
     sees, ask: does that exact text appear in the code or translations file
     that shows it? Yes: keep the check. No: rewrite the check to use the text
     the code actually shows.
   - **Spec and code disagree.** When a check rests on a spec source or a PR
     claim, ask: does the code do what that source says? Yes: keep the check.
     No: drop only the clauses that rest on that source. Drop the whole check
     only when no clause is left. Add a `discrepancies` entry whose `claim` is
     what the source says and whose `code_does` is what the code does. If its change
     is left with no check, list it in `untested_changes` with the kind
     **Untested kind** gives. Never rewrite the check toward the code. Quoted text a spec
     source gives follows this rule, not **Quoted text must match the code**.
   - **Untested kind.** A change left with no check needs one `kind`. Ask: does
     the diff change code for it? Yes, but no step or screen reaches it or shows
     it: `not_observable`. No: `not_in_diff`. Items 1 and 2 both use this rule,
     so a change both drop gets one kind.
3. **Clauses outside the change.** Ask: does a check have a clause the diff does
   not touch that could fail for another reason? Yes: drop that clause. Never
   drop one only because it looks hard to seed or to see.
4. **Reachable.** The scenario can reach what its checks name.
   - **Flags on the path.** The entry point is the route, deep link, or screen
     the scenario starts on. Ask: is each `setting_overrides` key on the code's
     gate chain from there to the element the checks name? Yes: keep it. No:
     remove it. Then add each key on that chain the scenario is missing.
5. **Backend values.** When a check quotes a value the backend computes or
   converts, open the backend line that produces it and cite it. Ask: does that
   line produce the value the check quotes? Yes: keep the check. No: drop the
   check and record the PR's claim in `discrepancies`. Never rewrite the check
   toward what the backend produces.
6. **Observable.** Ask: can a screenshot, element tree, a value Execute reads,
   or a video frame show this outcome as written? A frame only shows that
   something appeared. Yes: keep it. No: rewrite it to a state that stays on
   screen and that the diff decides, or drop it and list the change in
   `untested_changes` with `kind` `not_observable`.
7. **Steps trace.** Follow the client and backend code from `entry_state` to
   each check, citing file and line as SKILL.md says. Ask: does each step work,
   and can the code produce each check? Yes: keep it. No: patch the step, and
   rewrite the check to an outcome the code produces, adding its `data`, or drop
   it and list the change in `untested_changes` with `kind` `not_observable`.
   Never add a `blocked_reason` for this.
   - **Data that cannot fail.** From the trace in item 7, ask: would the check
     look the same with or without the change, given this `data`, entry point, `entry_state`, and steps? Yes: patch whichever of them lets the check fail when the change
     is broken. With no such patch, ask: could the diff break what the check
     shows? Yes: keep it as a regression check, and the rationale says it does
     not test the change. No: drop it, and list a change left with no check in
     `untested_changes` with `kind` `not_observable`.
8. **Same data, two descriptions.** Ask: do two read-only scenarios describe the
   same data in different words? Yes: give them one description.

## Decide

| Finding                                                                                                                   | Decision                                                                  | Category                               | Change left with no check |
| ------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------- | -------------------------------------- | ------------------------- |
| All eight hold                                                                                                            | `accept`                                                                  | `valid_outcome`                        | none                      |
| Source does not support the step or the check, or a step the code does not allow; item 1, 2, or 7                         | `patch_plan` that rewrites it                                             | `test_plan_mistake` or `invalid_check` | none                      |
| Code contradicts the spec source or PR claim, or the backend does not produce the quoted value; item 2 or 5               | `patch_plan` that drops what rests on it and adds a `discrepancies` entry | `test_plan_mistake`                    | as Untested kind says     |
| Not observable, or the code cannot produce it; item 6 or 7                                                                | `patch_plan` that rewrites it with its `data`, or drops it                | `test_plan_mistake`                    | `not_observable`          |
| Clause outside the change, data that cannot fail, same data in two descriptions; item 3, Data that cannot fail, or item 8 | `patch_plan`                                                              | `test_plan_mistake`                    | none                      |

- When the code or backend contradicts the PR or spec, never rewrite the check
  to match it; drop what rests on it, as item 2 or 5 says, and record a
  discrepancy.
- **Accept last.** `accept` only when no item above finds a rewrite or a drop;
  the rationale names each item you ruled out and why.
- Each rewritten check still tests the change it named, on a screen that runs
  the diff, and still fails when that change is broken. A rewrite never drops
  the clause a broken change fails.
- Never add a `blocked_reason` for a check the code cannot produce.
- A scenario with a `blocked_reason` whose changed logic can be reached another
  way the platform supports: `patch_plan` that rewrites it to that variant,
  citing the diff line the variant still reaches.
- For a rewrite, the rationale names each edited check and why it stays
  falsifiable.
- A merge of the same data keeps every check and step unchanged.

Write the full revised plan, validate it with the Plan writer as SKILL.md step 5
shows, and set `revised_plan` to what it wrote. Every step you rewrite or add
cites its `step_evidence` and `expected_result_evidence` for what it now says.
Drop a check clause only as item 2 or 3 says. A change moved to `untested_changes` leaves `coverage`, along with any
scenario id that no longer exists. `needs_reseed` is `false` in plan mode.
