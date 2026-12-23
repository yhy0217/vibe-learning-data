---
name: review-and-iterate
description: >
  Reviews all changes in the current branch diff as a thorough PR reviewer, then
  implements recommended fixes. Use when asked to "review and iterate", "self-review
  my changes", "review my diff", "review my changes and fix issues", or "do a pass on
  my changes". Accepts an optional cycle count: `/review-and-iterate 3` runs three
  review-and-fix cycles (default is 1). Stops early if no high-priority issues remain.
metadata:
  product_area: AI_TOOLS
  id: 6c5ada34-bfa8-4632-9249-c586941d9bb1
  version: 2
---

# Review and Iterate

Reviews all changes in the current branch diff by delegating to the `refine-changes`
agent workflow, which performs a structured code review and applies high-priority fixes.
Runs one review-and-fix cycle by default; the user can request more with
`/review-and-iterate N`.

**Prerequisites:** `git`, `gh`, and `faire` CLIs must be available and authenticated.
The branch must have an open pull request (`gh pr view` must succeed), because
`refine-changes` fetches the diff via GitHub.

## Step 1: Parse arguments

The user may invoke this skill as:

- `/review-and-iterate` — run 1 cycle (default)
- `/review-and-iterate 3` — run 3 cycles

Extract N from the invocation. If no number is given, N = 1.

## Step 2: Resolve the PR number

Run:

```bash
gh pr view --json number --jq '.number'
```

If this fails (no open PR for the current branch), stop and tell the user:

> No open pull request found for this branch. Push the branch and open a PR first,
> then re-run `/review-and-iterate`.

Otherwise, store the PR number for use in subsequent steps.

## Step 3: Run review-and-fix cycles

Repeat the following up to N times. Stop early after any cycle where
`high_priority_remaining` in the summary is `0`.

### Run the refine-changes agent

```bash
faire agent run refine_changes --template-var pr_number=<PR_NUMBER>
```

This runs one full review-and-fix cycle:

1. **Review** — fetches the PR diff, classifies every finding by priority
   (high / medium / low) and category, and writes findings to
   `.reviews/refine-changes/<pr_number>/review.yaml`.
2. **Fix** — applies minimal, targeted fixes for every high-priority finding,
   staging changes with `git add`. Skipped if no high-priority findings exist.
3. **Summary** — writes `.reviews/refine-changes/<pr_number>/summary.yaml`.

### Check for early stopping

After each cycle, read the summary file:

```bash
cat .reviews/refine-changes/<PR_NUMBER>/summary.yaml
```

If `high_priority_remaining: 0`, stop early — no further cycles are needed.
Announce this to the user.

## Step 4: Final summary

After all cycles complete (or early stop), present a final markdown summary to the user:

```markdown
## Review-and-Iterate Summary

**Cycles run:** X of N (stopped early / completed all)

### Findings (across all cycles)

| Priority | Found |
| -------- | ----- |
| High     | X     |
| Medium   | X     |
| Low      | X     |

### High-Priority Fixes

- Applied: X
- Skipped: X (with reasons, if any)

### Status: PASS / PARTIAL / FAIL

- PASS: no high-priority issues found, or all were fixed
- PARTIAL: some high-priority issues remain but could not be safely auto-fixed
- FAIL: high-priority issues remain and were not addressed

### Remaining items for human review

(list any medium/low findings or skipped high findings from
`.reviews/refine-changes/<PR_NUMBER>/review.yaml`)
```

Review files are written to `.reviews/refine-changes/<PR_NUMBER>/` for full traceability.
