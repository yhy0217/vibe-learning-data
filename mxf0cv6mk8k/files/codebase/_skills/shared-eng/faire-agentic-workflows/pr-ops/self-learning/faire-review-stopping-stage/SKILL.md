---
name: faire-review-stopping-stage
description: "Self-learning question for one Faire Review comment that was wrong or not worth raising: which stage of the review should have stopped it, and what change would have? Read only by Fab's Self-Learning Question Agent, by path."
metadata:
  product_area: AI_TOOLS
  id: 8e6924f2-9d97-4da0-918e-a3a520186ecf
  version: 1
---

# Which stage should have stopped the comment?

## Answers

- `reviewer`: the session that emitted the comment (the review skill's `perform_reviews` session, or `cursor_review`) had what it needed, and should not have emitted it.
- `grader`: `grade_finding` had what it needed, and should have rejected it.
- `dedup` or `conflict`: that stage's own rules should have dropped it.
- `none`: no stage had what it needed. The gap is in context outside the orchestrator, such as a repository's `AGENTS.md`.
- `unverifiable`: the evidence cannot settle it. Say what is missing.

## How to answer

1. Read the stage map in `skills/improve-faire-review/references/orchestrator-pipeline.md` in `Faire/shared-eng`: what each stage does, and which prompt stages can drop a finding.
2. Read the run's outputs for this finding: `outputs/findings/<skill>.json` (what was emitted, at what confidence), `outputs/grading/verdicts/<n>.json` (the grader's reason), and the dedup and conflict outputs. The finding's row in `AI_REVIEWER_FINDINGS` also has the grader's outcome and reason.
3. Follow the finding from stage to stage. Find the first stage that held the decisive evidence and a rule that should have dropped it. A stage held the evidence when its session read it or was given it.
4. When an earlier stage relied on a later stage to stop it, name the later stage, and give the earlier stage's change too.

## Proposed change

Give the exact text to add to the stage's prompt in `faire-agentic-workflows/pr-ops/code-review-orchestrator.yaml`, or to the review skill's `SKILL.md`, at `main`. Keep a stage rule general: it must not name one repository's framework, files or conventions. A rule that needs such a name belongs in that repository's `AGENTS.md`, or in the review skill.

## Example

On frontend PR 101372, the reviewer emitted the comment at confidence 0.3, because its skill said that a later filter drops low-confidence findings, but that filter had been removed. The grader saw the `@Desktop` tag, could not find where it was enforced, and accepted the finding: `grader`. The change: a rule that a condition the problem needs is a material claim, which the grader checks with an uncapped search for the cited code's callers.
