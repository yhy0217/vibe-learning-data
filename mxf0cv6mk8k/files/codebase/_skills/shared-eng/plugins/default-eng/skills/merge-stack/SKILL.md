---
name: merge-stack
description: Use when merging or landing a stack or stacked PR (including /trunk merge and Samurai merge-stack requests), or restacking the rest after a layer merges. Use gh-stack to build stacks.
metadata:
  product_area: SHARED_SERVICES
  id: 12387c20-5c05-42f3-ab0a-f0a23f7c36f4
  version: 7
  default_install: true
---

# Merge Stack

This skill covers how stacks land at Faire. For creating, editing, pushing and
reading stacks, follow the `gh-stack` skill. Most of this assumes a GitHub
stack tracked by `gh stack`. If `gh stack view --json` exits 2, run
`gh stack checkout <pr-number>`. If that fails too, the PRs are not a GitHub
stack (for example a Graphite stack); follow
`references/non-github-stacks.md`.

## Read the repo's AGENTS.md first

Two things vary by repo, and the repo's `AGENTS.md` is the only place that says
which applies:

- **Whether PRs land through the Trunk merge queue.** Only treat the repo as a
  Trunk repo when its `AGENTS.md` says so. Do not infer it from
  `.trunk/trunk.yaml`, because most repos have that file for `trunk check` and
  have no merge queue.
- **Which ref new branches start from.** Most repos start from trunk. A repo
  that starts branches from something else (backend uses `origin/green`) has
  its own skill for that, named in its `AGENTS.md`; follow it as well.

## Landing a stack

Merging a stacked PR lands that PR and every unmerged PR below it, so you only
act on one PR: the target PR, which is the highest PR in the stack that should
land. The user decides which one that is. If they say "merge the stack" without
naming a PR, the target is the top open PR. Confirm it with
`gh stack view --json` and check that every PR in the set is approved and green.

Use `gh stack merge`, not `gh pr merge`, for a PR in a GitHub stack. The
upstream `gh-stack` skill says `gh pr merge` cannot merge a stack.

### Repos without a merge queue

```bash
gh stack merge <pr-number> --yes
```

This is all-or-nothing: if any PR in the set can't merge, none do. Commenting
`/merge` or adding the `auto-merge` label on the target PR does the same thing
through PR Bot.

### Trunk merge queue repos

Land through the queue via PR Bot (`/merge` comment) — never with
`gh stack merge`, the GitHub merge button, or `/trunk merge` (Trunk blocks
`/trunk merge` from bot accounts; humans only). Read
`references/trunk-merge-queue.md` for submission details and how to follow the
queue with the Trunk MCP.

## After a layer merges

```bash
gh stack sync --prune
```

`sync` notices the merged PRs, replays the remaining layers onto the new trunk,
pushes them, and deletes the merged local branches.

Exit 3 means a conflict. Follow the exit 3 recovery steps in `gh-stack`. Don't
resolve conflicts that need a product decision; show them to the user.

### Rebasing and approvals

Rebase the stack as normal. Backend's `dev-backend-dismiss-stale-reviews` SOX
check keeps approvals across a clean rebase and dismisses them only when a PR's
net diff changes, for example by resolving a conflict. Never skip, delay or
work around a rebase to avoid that.

Keep a restack a pure rebase. Don't add fixes or unrelated changes to a layer
while restacking; change only what a conflict requires.

Restack without asking first. If a restack dismisses a PR's approvals, keep
going: re-request review from each reviewer who approved it by commenting
`/request-review from @<reviewer> when the build passes` on the PR, and list
those PRs in your summary.
