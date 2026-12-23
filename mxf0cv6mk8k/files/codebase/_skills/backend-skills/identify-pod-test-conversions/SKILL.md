---
name: identify-pod-test-conversions
description: >
  Manual invocation only. Lists the integration tests a pod should convert to component or unit
  tests, or delete, to get its test time under budget, ranked by ease with estimated savings.
  Read-only: it files no tickets and starts no swarms.
disable-model-invocation: true
argument-hint: "<pod> [target: minutes to cut | percent, default the pod's minutes_to_cut]"
metadata:
  product_area: BACKEND_TEST_INFRA
  id: 429227a6-3294-4a41-9800-af9937b5a544
  version: 1
---

# Identify test conversions for a pod over its test budget

This skill produces a candidate list. It does not open Linear tickets, create a swarm, start
workers, or push code. Do any of those only after the user approves, in a separate step.

The candidate criteria come from the two review prompts in `references/`. Datadog supplies only
two facts: which pod owns each suite, and how long it runs. Never pick or rank candidates from
timing data alone.

## Inputs

| Input             | Source                                                                                                                                                                                                                                                                                                                                                                                                                                                       |
| ----------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| Pod               | The `@faire.pod` tag value on CI test events (for example `value-platform`, `fulfillment`).                                                                                                                                                                                                                                                                                                                                                                  |
| Target            | Minutes to cut, as the user gives it; a percent means that share of the pod's current total. If the user gives none, use the pod's `minutes_to_cut` from the `test_budget` cell below, or 10% of the pod's total if the pod has no row there. If the row shows `minutes_to_cut` of 0 or `exempt` true, report that the pod is under budget or exempt and ask the user for a target before continuing. The target is a **reduction**, not a runtime to reach. |
| Timing and budget | The `test_budget` cell of the [Test budget tracking notebook](https://faire.datadoghq.com/notebook/15851742). Read its SQL each run instead of copying numbers from this skill: it defines the suite-duration measure, the budget factor per 1,000 statements, the LoC floor, exempt pods, and each pod's `minutes_to_cut`. The factor changes over time.                                                                                                    |
| Tracker           | The [Testpocalypse tracking sheet](https://docs.google.com/spreadsheets/d/19jgQ1QixrQzR8orHspf5wWv7GvoFBPmqbiIA72fOxDo/edit?gid=1584888850)                                                                                                                                                                                                                                                                                                                  |

## Procedure

1. **Footprint.** Pull the pod's integration suites with 7-day average duration, test count and
   Bazel target. Report the suite count, the total per main run, and the target in seconds.
2. **Filter.** Drop suites the tracker marks **Finished** or **Not swarmable**. Keep suites marked
   **Claimed**. Datadog also reports suites that exist only on branches; report how much of the
   total they account for.
3. **Hold open-PR overlaps.** Search open PRs that touch each remaining file. A candidate whose file
   an open PR edits or deletes is **held**, not ranked: name the PR, and count its saving only as
   "lands when the PR merges". Keyword search can miss PRs; say so in the caveats.
4. **Test levels.** Load the `kotlin-testing` skill and its
   [`reference-test-levels.md`](../kotlin-testing/reference-test-levels.md) before reviewing. They
   define where each case belongs: unit tests for naturally isolable pure logic, component tests for
   behavior that needs real collaborators, and integration tests kept to minimum viable integration
   coverage (MVIC), usually one happy path per ingress point. Use them to choose between
   `extract_unit`, `convert_component`, `split_keep_mvic` and `keep_integration`.
5. **Review (seed 2).** Review every remaining file with [`references/review-prompt.md`](references/review-prompt.md), writing one
   JSON record per file in its schema. Run the review in read-only subagents, each given the prompt
   and a batch of paths, so whole test classes are read in their context and not yours; past runs
   used 4–10 reviewers with about 11–45 files each. Read only the JSON records they write. Order the
   reading list by duration, largest first. Earlier runs started with suites of 15 s or more and
   then added the smaller ones when the target was not reached. Fill the prompt's `{BATCH_FILE}` and
   `{OUT_DIR}` placeholders.

   **Suites outside the monolith** (not under `backend/`) are still candidates, because component
   and unit tests run faster there too. There is no established conversion pattern for those
   services yet, and the review prompt's calibrations come from monolith conversions, so apply more
   judgement and explain it in the record's `rationale`.

6. **Provisional ranking.** Estimate each record's saving (below) and rank as described under
   Ranking. The records down to the target, plus a few beyond it, are the picks for steps 7 and 8.
7. **Recipe checks (seed 1) on picks.** In read-only subagents, as in step 5, apply
   [`references/recipe-prompt.md`](references/recipe-prompt.md) to each pick: last commits, whether it was kept on purpose as
   the one integration test for its entry point, the closest component test to copy or fold into,
   seeders, doubles, vacuous assertions and Bazel changes. Fill `{MIRROR}` with the repo checkout and
   `{MAIN_SHA}` with the commit you read.
8. **Verify.** Check every pick's deletion claims against the covering tests, starting with the
   largest saving, and spot-check the conversion picks' templates and target layout. Run this as an
   isolated correctness review: a fresh subagent given the records and the code, not your
   conclusions.
9. **Final ranking.** Update or drop records that steps 7 and 8 changed, re-rank, and run steps 7
   and 8 on any record that now enters the list above the target.

## Savings estimate

- **Conversion** (`convert_component`, `extract_unit`, `split_keep_mvic`): 84% of the moved
  tests' own time. Basis: 138 integration-to-component conversions merged in the 60 days before
  Oct 26 2026 took 117.5 min before and 18.4 min after (16% kept).
- **Deletion** (`delete_*`): 100% of the deleted tests' own time.
- **JVM startup**: suites in one Bazel target share a JVM, and the app startup is charged to
  the first test of whichever suite runs first. Measure it from Datadog CI test events instead of
  assuming a fixed number: in each JVM, the first test carries `@faire.test.injector_build.duration_ms`
  and `@faire.test.bazel_target`, and its `@duration` minus the target's typical test duration is
  the startup. Count startup only when the change empties the whole target. A partial split never
  saves startup.
- Use per-test durations for partial moves, not the suite average divided evenly, when Datadog has
  them.
- These are estimates. State that no component test runtime was measured, and say how small the
  margin over the target is.

## Ranking

Exclude `keep_integration` records. Order the rest by estimated saving, largest first, and show
each record's `ease`. Stop the main list where the cumulative saving first reaches the target. List
the rest as extra candidates, with low-confidence records grouped last.
If the whole list cannot reach the target, say so and give the gap; do not lower the bar on the
review criteria to close it.

## Output

Lead with: pod total per main run, suite count, target in seconds, saving of the main list, saving
of the full list, and "no tickets or swarms started".

| #   | Test               | Action (cases)  | Ease | Saves  | Cumulative |
| --- | ------------------ | --------------- | ---- | ------ | ---------- |
| 1   | `FooTaskTest`      | convert 7/7     | 8    | 17.6 s | 17.6       |
| 2   | `BarPublisherTest` | delete dup 9/13 | 6    | 28.5 s | 46.1       |

Below the table:

- **Why these:** one line per pick or group, naming the SUT shape and the template or covering test.
- **Kept as integration:** count, with two or three examples and the reason.
- **Held:** each open-PR overlap or claimed-and-in-progress item, with the PR or person.
- **Needs owner sign-off:** every `delete_obsolete` and backfill deletion.
- **Sequencing:** picks that edit the same targets or fixtures, and which must stack on which.
- **What I couldn't verify.**
- Attach all review records as one CSV.

## Do not

- Open tickets, create or start swarms, or push code without the user's approval.
- Choose criteria from Datadog timings alone.
- Treat a swarm PR closed during the Oct 2026 Cursor cloud-agent outage as evidence that a test
  cannot be swarmed. For a swarm PR closed at another time, read why it closed before using it as
  evidence.
- Claim redundancy you did not verify by reading the covering test.
