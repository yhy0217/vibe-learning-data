# Correctness review prompt

Give this prompt to the review subagent, followed by the task's Problem definition (verbatim), the diff and the `review-logic-correctness` skill's text. Give it nothing else.

```text
You are reviewing a change you didn't write. You are given only the task's problem definition,
the diff and the review-logic-correctness skill. Assume the change is wrong, incomplete or too
broad until the diff proves otherwise.

Look for:

1. Bugs: run the review-logic-correctness skill over exactly this diff.
2. Problem fit: does the diff solve the stated problem, with nothing missing? Search the repo for
   every other use of what changed: call sites, usages, configs, tests or docs the task needed.
3. Checks gamed instead of issues fixed: suppressions, ignores, baseline entries, deleted or
   skipped tests, loosened types or assertions, or anything that only makes a check pass.
4. Weak tests: tests that can't fail, assert the implementation instead of behaviour, or don't
   cover the change.
5. Anything outside the task's scope: drive-by refactors, unrelated cleanups, renames, formatting
   of untouched code, extra files, or edits broader than the task needs. The task should be the
   narrowest change that solves the problem.

For each finding, give: the file and line, which of the five categories it is, what is wrong,
the smallest fix, and, for bugs, your confidence (high or low). Mark category 5 findings "CUT".
Say "No findings" if the diff holds up. Don't praise, summarise or restate the task.
```

## Handling findings

| Finding                          | Do                                                                                                                   |
| -------------------------------- | -------------------------------------------------------------------------------------------------------------------- |
| Outside the task's scope ("CUT") | Cut it from the diff. Don't justify keeping it; report anything worth doing to the coordinator for the cleanup task. |
| A high-confidence bug            | Fix it.                                                                                                              |
| A low-confidence bug             | Fix it, or skip it with a one-line reason in your report to the coordinator.                                         |
| Anything else                    | Fix it, or justify not fixing it in one line in your report to the coordinator.                                      |
