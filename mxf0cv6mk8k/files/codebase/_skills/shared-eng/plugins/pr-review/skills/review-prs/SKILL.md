---
name: review-prs
description: Fetch all open GitHub PRs requesting your review via the gh CLI and work through them newest to oldest. Use when the user wants to do PR reviews, catch up on reviews, or check their review queue.
metadata:
  id: 3c7e6bb5-4a04-4973-8714-0f9f6c2fa9b5
  product_area: AI_TOOLS
  version: 2
allowed-tools:
  - Bash(gh search prs *)
  - Skill(pr-review:github-fetch-pr-context *)
  - Skill(pr-review:github-pr-checkout *)
  - Skill(pr-review:github-interactive-pr-review *)
---

# Review PRs

Fetch all open PRs requesting review from the current user and work through them one at a time, newest first.

## 1. Fetch open PRs

```bash
gh search prs --review-requested=@me --state=open --sort=created --order=desc --json number,title,repository,createdAt,author,assignees,isDraft
```

## 2. Split by draft state

Partition the results on `isDraft` into two lists, each still newest-first:

- **Ready for review** — `isDraft: false`. This is the queue you work through.
- **Drafts** — `isDraft: true`. Listed for visibility only; not reviewed unless the user asks.

## 3. Present the queue

Show a numbered list of the ready-for-review PRs with: number, title, author, repo, age. If a PR has assignees, show them in parentheses after the author. Example:

```text
Ready for review:
1. #4521 — Add translation fallback logic — alice — org/repo-a — 2h ago
2. #4518 — Fix search ranking — bob (carol) — org/repo-b — 5h ago
3. #4510 — Update proto definitions — dave — org/repo-a — 1d ago
```

Then show the drafts as a separate, separately-numbered list under a `Drafts:` heading. If there are no drafts, omit the heading entirely.

```text
Drafts:
1. #4530 — WIP: retry claim serialization — erin — org/repo-a — 30m ago
```

Ask the user if they want to start from the top of the ready-for-review queue or skip to a specific PR. If they name a draft, review it the same way — drafts are excluded by default, not forbidden.

Mention once, here, that the queue auto-advances after each review and that they can say "stop" at any point to hold.

## 4. Iterate through PRs

Iterate over the ready-for-review list only (plus any draft the user explicitly picked). For each PR:

1. **Fetch context** — invoke `/pr-review:github-fetch-pr-context` with the PR number and repo:

   ```text
   /pr-review:github-fetch-pr-context {number} {owner/repo}
   ```

   Capture the context directory path from the output.

2. **Checkout code** — invoke `/pr-review:github-pr-checkout` with the PR number, repo, and context path:

   ```text
   /pr-review:github-pr-checkout {number} {owner/repo} {context_path}
   ```

3. **Review** — invoke `/pr-review:github-interactive-pr-review` with the PR number, repo, and context path:

   ```text
   /pr-review:github-interactive-pr-review {number} {owner/repo} {context_path}
   ```

### Advancing between PRs

Once a review is complete (the user has approved, commented, requested changes, or skipped), **auto-advance to the next ready-for-review PR** — do not ask for permission to continue. Print a one-line handoff naming what's next so the user can interrupt if they'd rather stop:

```text
✓ #4521 reviewed (approved) — 2 left. Next: #4518 — Fix search ranking (bob).
```

Then immediately start step 1 of the next PR.

Auto-advance is the default, not a mandate. Stop and hand control back when:

- The user says to stop, or interrupts at any point — including mid-queue.
- The queue is exhausted; go to wrap-up.
- A step fails in a way that needs a decision (fetch/checkout error, `gh` auth failure). Report the failure, ask whether to skip that PR or stop; don't silently drop it and roll on.

Auto-advance only removes the "continue?" prompt between PRs. It never batches or skips the per-PR verdict gate in `/pr-review:github-interactive-pr-review` — every PR still gets its own explicit verdict from the user before the queue moves on.

## 5. Wrap up

When all PRs are reviewed or the user stops, show a summary:

- How many PRs were reviewed
- How many remain in the ready-for-review queue
- How many drafts were skipped

## Troubleshooting

- **Authentication errors from `gh`**: Ask the user to run `gh auth login` to re-authenticate, then retry the failed step.
