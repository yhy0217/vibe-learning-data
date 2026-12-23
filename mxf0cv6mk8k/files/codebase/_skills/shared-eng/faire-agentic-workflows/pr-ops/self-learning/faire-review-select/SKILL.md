---
name: faire-review-select
description: "Faire Review's selection for Fab's self-learning sweeps: which Faire Review comments in a set are most worth investigating, ranked by impact. Read only by Fab's Self-Learning Question Agent, by path."
metadata:
  product_area: AI_TOOLS
  id: 552c0378-706a-471d-9a9d-a0ffd1626bcd
  version: 2
---

# Which Faire Review comments are most worth investigating?

Faire Review's owners keep this ranking. A sweep runs it for a set of comments, such as one repository's comments from one day, and investigates the top ones.

## Answers

- `ranked`: the comments worth investigating, highest score first, each with its score and the reason.
- `none`: no comment in the set has a signal worth investigating.
- `unverifiable`: the data cannot settle it. Say what is missing.

## How to answer

Read data only, never transcripts.

1. List the posted comments in the set: the `ANALYTICS.KINESIS.AI_REVIEWER_FINDINGS` rows whose `POSTED` is true and `RUN_MODE` is `production`, each `FINDING_ID` once, with `SOURCE_SKILL`, `SEVERITY`, `CONFIDENCE`, and the grader's reason (`DATA:grader_reason`). Every posted comment passed the grader, so its outcome tells nothing; its reason can. Leave out the comments on the PRs that the Example sections of this folder's skills cite, at present frontend PRs 101372 and 101370: those skills state the answers for them, so a question could copy its own example instead of checking the evidence.
2. Find each comment's people's signals in `ANALYTICS.GITHUB.PULL_REQUEST_REVIEW_COMMENTS`. The comment is the row whose `BODY` holds its `faire-review-finding-id` marker. A person's 👎 makes `REACTION_MINUS_COUNT` 2 or more, because Faire Review adds one 👍 and one 👎 itself. A person's reply is a row whose `PARENT_COMMENT_ID` is the comment's `ID` and whose `USER_ID` is not Faire Review's (284100302). Read each reply: one that disputes the comment is pushback; "fixed", "done", or "thanks" is not.
3. Score each comment, adding:
   - 3 for a person's pushback reply;
   - 2 for a person's 👎, because Faire Review's own improvement loop already acts on 👎 for a single skill;
   - 2 when the grader's reason doubts the comment, for example "grounded but low-impact";
   - 1 when its `CONFIDENCE` is 0.3 or below;
   - 1 when its `SEVERITY` is 0.6 or above, because a wrong high-severity comment costs its reader the most;
   - 1 when its skill costs much for few outputs over the last 30 days: it cost something and produced no output, or its cost for each output is at least 10 times the median of the skills that produced outputs, as the Metrics in your brief count them.
4. Leave out the comments with a score of 0. The acceptance judge's "not accepted" measures whether the author changed the code, not whether the comment was right, so it scores nothing on its own.
5. Rank by score. Break ties toward comments from different PRs and different skills, so that a cluster of causes has independent evidence, and then toward comments from release `v2026.11.30-180529` or later, whose transcripts have thinking text.

## Output

In `evidence`, give each query, and for each ranked comment its link (`https://github.com/Faire/<repo>/pull/<number>#discussion_r<ID>`), its score, and the signals that gave it. Give `none` as `proposed_change`.
