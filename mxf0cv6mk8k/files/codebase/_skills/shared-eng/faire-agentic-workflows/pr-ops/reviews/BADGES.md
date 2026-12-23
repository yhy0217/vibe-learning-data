<!-- markdownlint-disable MD033 -->

# Faire Review comment badges

Every Faire Review comment opens with a row of badges. Each badge links here or
to the skill that wrote the comment.

Here is how a comment from a skill engineers act on 92% of the time opens:

<a href="https://github.com/Faire/shared-eng/blob/main/faire-agentic-workflows/pr-ops/reviews/BADGES.md#priority-and-type"><picture><source media="(prefers-color-scheme: dark)" srcset="https://img.shields.io/badge/P1-Edge%20case-1b4b91?style=flat&amp;labelColor=da3633"><img alt="P1: Edge case" src="https://img.shields.io/badge/P1-Edge%20case-ddf4ff?style=flat&amp;labelColor=cf222e"></picture></a> <picture><source media="(prefers-color-scheme: dark)" srcset="https://img.shields.io/badge/languages--python-92%25%20acted%20on-2e9e48?style=flat&amp;labelColor=6e7681"><img alt="languages-python: 92% acted on (46 of 50 over the last 28 days)" src="https://img.shields.io/badge/languages--python-92%25%20acted%20on-1a7f37?style=flat&amp;labelColor=57606a"></picture>

> [!CAUTION]
> **Problem:** The retry loop re-sends the invoice after a timeout that already succeeded.

## Priority and type

The left part is the priority, from the finding's severity score:

| Badge                                                                                                                                                                                             | Severity near | The reviewer's rubric           |
| ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------- | ------------------------------- |
| <picture><source media="(prefers-color-scheme: dark)" srcset="https://img.shields.io/badge/P0-da3633?style=flat"><img alt="P0" src="https://img.shields.io/badge/P0-cf222e?style=flat"></picture> | 1.0           | Production-breaking or security |
| <picture><source media="(prefers-color-scheme: dark)" srcset="https://img.shields.io/badge/P1-da3633?style=flat"><img alt="P1" src="https://img.shields.io/badge/P1-cf222e?style=flat"></picture> | 0.75          | A real bug in normal use        |
| <picture><source media="(prefers-color-scheme: dark)" srcset="https://img.shields.io/badge/P2-9e6a03?style=flat"><img alt="P2" src="https://img.shields.io/badge/P2-9a6700?style=flat"></picture> | 0.5           | A correctness or clarity issue  |
| <picture><source media="(prefers-color-scheme: dark)" srcset="https://img.shields.io/badge/P3-6e7681?style=flat"><img alt="P3" src="https://img.shields.io/badge/P3-57606a?style=flat"></picture> | 0.25          | Minor or style                  |

The right part, when there is one, names the kind of problem, for example <picture><source media="(prefers-color-scheme: dark)" srcset="https://img.shields.io/badge/P1-Edge%20case-1b4b91?style=flat&amp;labelColor=da3633"><img alt="P1: Edge case" src="https://img.shields.io/badge/P1-Edge%20case-ddf4ff?style=flat&amp;labelColor=cf222e"></picture>:

- **Edge case**: one specific input or failure path is mishandled, such as a
  null field, an empty set or a transient error.
- **Mismatch**: two parts of the system that must agree no longer do, because
  the PR changed only one side.
- **Doc vs. code**: a doc or instruction this PR changes contradicts the code
  or itself.
- **Repo rule**: the change breaks a written team or repo convention.
- **Doc outside the diff**: the code change is intended, but a doc this PR did
  not touch now describes the old behavior.
- **Test coverage**: a test is vacuous or leaks state, or new behavior has no
  test.
- **PR vs. code**: the diff does not match what the PR description says.
- **State or timing**: something goes wrong over time: a race, stale state, a
  leak or a loop with no end.

A separate model picks the type after the review. It names the comment's main
point and is not part of the severity.

## Skill

The skill that wrote the comment. The badge links to its SKILL.md, which names
the owning pod and what the skill checks.

When the skill has enough history, the badge also shows how often engineers
act on its comments: of its comments over the last 28 days that the acceptance
judge rated actionable, the share the author addressed in full or in part. The
color runs gradually from pale yellow at 30% and below to vibrant green at 90%
and above. A skill with fewer than 10 judged comments shows no rate. The
numbers refresh weekly, from the low-acceptance sweep.

| Acted on        | Badge                                                                                                                                                                                                                                                                                                                                                                           |
| --------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 15%             | <picture><source media="(prefers-color-scheme: dark)" srcset="https://img.shields.io/badge/languages--python-15%25%20acted%20on-766a2d?style=flat&amp;labelColor=6e7681"><img alt="languages-python: 15% acted on (15 of 100 over the last 28 days)" src="https://img.shields.io/badge/languages--python-15%25%20acted%20on-fbf2b6?style=flat&amp;labelColor=57606a"></picture> |
| 30%             | <picture><source media="(prefers-color-scheme: dark)" srcset="https://img.shields.io/badge/languages--python-30%25%20acted%20on-766a2d?style=flat&amp;labelColor=6e7681"><img alt="languages-python: 30% acted on (30 of 100 over the last 28 days)" src="https://img.shields.io/badge/languages--python-30%25%20acted%20on-fbf2b6?style=flat&amp;labelColor=57606a"></picture> |
| 45%             | <picture><source media="(prefers-color-scheme: dark)" srcset="https://img.shields.io/badge/languages--python-45%25%20acted%20on-71802e?style=flat&amp;labelColor=6e7681"><img alt="languages-python: 45% acted on (45 of 100 over the last 28 days)" src="https://img.shields.io/badge/languages--python-45%25%20acted%20on-d8f378?style=flat&amp;labelColor=57606a"></picture> |
| 60%             | <picture><source media="(prefers-color-scheme: dark)" srcset="https://img.shields.io/badge/languages--python-60%25%20acted%20on-598a2e?style=flat&amp;labelColor=6e7681"><img alt="languages-python: 60% acted on (60 of 100 over the last 28 days)" src="https://img.shields.io/badge/languages--python-60%25%20acted%20on-86e73e?style=flat&amp;labelColor=57606a"></picture> |
| 75%             | <picture><source media="(prefers-color-scheme: dark)" srcset="https://img.shields.io/badge/languages--python-75%25%20acted%20on-3a942e?style=flat&amp;labelColor=6e7681"><img alt="languages-python: 75% acted on (75 of 100 over the last 28 days)" src="https://img.shields.io/badge/languages--python-75%25%20acted%20on-2bc01f?style=flat&amp;labelColor=57606a"></picture> |
| 90%             | <picture><source media="(prefers-color-scheme: dark)" srcset="https://img.shields.io/badge/languages--python-90%25%20acted%20on-2e9e48?style=flat&amp;labelColor=6e7681"><img alt="languages-python: 90% acted on (90 of 100 over the last 28 days)" src="https://img.shields.io/badge/languages--python-90%25%20acted%20on-1a7f37?style=flat&amp;labelColor=57606a"></picture> |
| Under 10 judged | <picture><source media="(prefers-color-scheme: dark)" srcset="https://img.shields.io/badge/languages--python-6e7681?style=flat"><img alt="languages-python" src="https://img.shields.io/badge/languages--python-57606a?style=flat"></picture>                                                                                                                                   |

React with 👍 or 👎 on a comment, or reply in its thread, to tell the skill's
owners what helped.

## Low confidence

<picture><source media="(prefers-color-scheme: dark)" srcset="https://img.shields.io/badge/low--confidence-e3b341?style=flat"><img alt="low-confidence" src="https://img.shields.io/badge/low--confidence-eac54f?style=flat"></picture>

The reviewer said it is unsure the problem is real (confidence below 0.3).
Check the claim before acting on it, and 👎 it if it is wrong.
