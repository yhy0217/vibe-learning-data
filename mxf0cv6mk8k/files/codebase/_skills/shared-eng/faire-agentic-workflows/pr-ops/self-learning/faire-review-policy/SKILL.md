---
name: faire-review-policy
description: "Faire Review's policy for Fab's self-learning investigation of Faire Review comments, one comment or a sweep of them: which questions to ask, how their answers map to verdicts and actions, what a fix may change, how a sweep picks comments, and who reviews a fix. Read only by Fab's Self-Learning Agent, by path."
metadata:
  product_area: AI_TOOLS
  id: 4ade0dd5-d684-4ddd-bcea-b1aaef555d09
  version: 3
---

# Faire Review: self-learning policy

Faire Review's owners keep this policy. When Fab's self-learning investigation looks into Faire Review comments, one comment or a sweep of them, it loads this policy over its default team skill, `self-learning-default` in `Faire/warp-factory-fab`. Each part below replaces that part of the default, and The PR adds to it. Form and Efficiency keep the framework's defaults. The framework's own rules still apply. Faire Review's own improvement loop (`faire-review/improve-*` branches) runs separately: the open-PR check counts only PRs that carry the self-learning marker.

## Quality questions

1. `faire-review-factually-right` (`faire-agentic-workflows/pr-ops/self-learning/faire-review-factually-right/SKILL.md`). It depends on no other answer.
2. `faire-review-worth-raising` (`faire-agentic-workflows/pr-ops/self-learning/faire-review-worth-raising/SKILL.md`). It depends on 1.
3. `faire-review-stopping-stage` (`faire-agentic-workflows/pr-ops/self-learning/faire-review-stopping-stage/SKILL.md`). It depends on 1 and 2. Ask it only when 1 is `wrong` or 2 is `no`.
4. The framework's cause questions, `self-learning-context` and `self-learning-tools-and-inputs`, for the sessions of the stage that 3 names. They depend on 3. When 3 answered `none`, ask them for the session that emitted the comment, because the gap is context that it lacked. When 3 was not asked, or answered `unverifiable`, skip them.

When 1 is `unverifiable`, ask nothing more about quality: the quality verdict is `needs-a-person`.

## Quality verdicts

| Answers                   | Verdict             | Action                                                                                                                      |
| ------------------------- | ------------------- | --------------------------------------------------------------------------------------------------------------------------- |
| 1 `right` and 2 `yes`     | `comment-right`     | `record`                                                                                                                    |
| 1 `right` and 2 `unclear` | `product-call`      | `ask`: whether the problem is worth raising is the requester's call                                                         |
| 1 `right` and 2 `no`      | `not-worth-raising` | `fix` when a question proposed a change inside the fix targets, otherwise `record`                                          |
| 1 `wrong`, whatever 2 is  | `wrong-claim`       | `fix`, limited to what caused the false claim, when a question proposed a change inside the fix targets, otherwise `record` |
| 1 `unverifiable`          | `needs-a-person`    | `ask`                                                                                                                       |

Below the evidence bar, `fix` becomes `watch`. With `record`, the message names any change that a question proposed outside the fix targets.

When 3 and a framework question both propose a change, prefer the change at the stage that 3 names. Put another change in the same PR only when it is needed to stop the same comment. Name the others in the message.

A correction is the exception: a change that replaces a statement in a fix target that the code or the data contradicts, when the answer that proposed it, or a follow-up to its helper, cites both the statement, in the file at a commit, and what contradicts it, by a SHA-pinned link or a query. It can come from an `out-of-date` answer of `self-learning-context`, or from the earlier stage's change that 3 gives. A correction is a cause of its own, from the question that proposed it, with its own target's evidence bar: it is fixed when it meets that bar, even when the preferred change stays below its own. Only the replacement is the correction; a new rule proposed with it, such as a new check, is another change, under the rule above.

## Fix targets

- Review skills, with their references: `plugins/*/skills/<name>/` and `skills/<name>/` in `Faire/shared-eng`, which Faire Review mounts into every review (`faire-agentic-workflows/pr-ops/reviews/scripts/link_review_skills.py`), and the skills at any depth under a product repository's root `.agents/skills/` that Faire Review selects by their review triggers (`discover_skills.py` in the same folder).
- The orchestrator's stage prompts in `faire-agentic-workflows/pr-ops/code-review-orchestrator.yaml`, its grading, dedup and conflict stages included.
- A product repository's `AGENTS.md`, when a review lacked a fact about that repository.
- This folder's policy and questions, when an investigation shows that one of them judged wrongly.

## Evidence bar

- A change to one review skill, or to one repository's `AGENTS.md`: 1 item, an investigated comment or, for waste, a session.
- A change to an orchestrator stage prompt, which every review passes through: 3 items, from at least 2 different PRs, or for waste, runs.
- A change to this folder's policy or questions, which every investigation of a Faire Review comment reads: 3 items in which a question judged wrongly, from at least 2 different PRs.
- A hypothesis with no new evidence for 30 days closes as "did not recur".

## Similar outputs

The look-back's query for comments like the one investigated:

- Findings: `ANALYTICS.KINESIS.AI_REVIEWER_FINDINGS` rows from the last 30 days with `RUN_MODE = 'production'` and `POSTED` true, whose comment or grader reason (`DATA:grader_reason`) shows the same pattern, such as the same hedge or the same unchecked condition. Keep the same `SOURCE_SKILL`, unless the cause's target is an orchestrator stage prompt, which every review passes through: then keep every `SOURCE_SKILL`, and for a grading-stage cause, look for the pattern in the grader reason, because each skill words its comments differently.
- People's signals: `ANALYTICS.GITHUB.PULL_REQUEST_REVIEW_COMMENTS`. The comment is the row whose `BODY` holds the finding's `faire-review-finding-id` marker. A person's 👎 makes its `REACTION_MINUS_COUNT` 2 or more. A person's reply is a row whose `PARENT_COMMENT_ID` is the comment's `ID` and whose `USER_ID` is not Faire Review's (284100302).
- Prefer findings with a person's pushback and a captured run, found as Faire Review's entry in Fab's `self-learning-sources` skill says.

## Reviewers

The members of the `Faire/faire-review-reviewers` team: `QuinnB73`, `aodanxin` and `clair-faire`. The framework requests them once CI is green and Faire Review approved the PR's head commit.

## The PR

The PR body also gives the comment's finding id and the grader's reason.

## Selection

`faire-review-select` (`faire-agentic-workflows/pr-ops/self-learning/faire-review-select/SKILL.md`) ranks the comments of a sweep by impact. It holds the signals and their weights; a person who picks one comment by hand can use the same signals.
