---
name: github-pr-checkout
description: "Sub-skill: sparse/shallow checkout of GitHub repo modules relevant to a GitHub PR, providing local code context for review without a full clone."
user-invocable: false
metadata:
  id: 8e77fbe7-99ef-4b9b-831a-06694c17f2c3
  product_area: AI_TOOLS
  version: 1
allowed-tools:
  - Skill(pr-review:github-fetch-pr-context *)
  - Bash(${CLAUDE_SKILL_DIR}/scripts/checkout.sh **)
---

# GitHub PR Checkout — Sparse/Shallow Clone for Review Context

Checkout modules relevant to a GitHub PR, providing local code context for review without a full clone. Reads module and branch data from `context.md` (written by `github-fetch-pr-context`).

## Input

- `$ARGUMENTS[0]` — PR number (required)
- `$ARGUMENTS[1]` — org/repo (required)
- `$ARGUMENTS[2]` — path to the context directory containing `context.md` (required)

## Workflow

### 1. Check prerequisites

Read `context.md` from the path provided in `$ARGUMENTS[2]`. If the file does not exist, invoke `/pr-review:github-fetch-pr-context {number} {owner/repo}` first and use the returned context directory path.

### 2. Read context

Extract:

- `base_branch` — the PR's base branch (for logging only)
- `base_sha` — the exact commit the PR was opened/rebased against — this, not `base_branch`, is what gets checked out
- `modules` — the pre-computed module list (already includes auto-included modules for backend)

### 3. Run the checkout script

Pass the owner/repo, base branch, base SHA, and modules to the checkout script:

```bash
${CLAUDE_SKILL_DIR}/scripts/checkout.sh {owner/repo} {base_branch} {base_sha} {module1} {module2} ...
```

The script handles:

- Cloning (or fetching if the checkout already exists) and landing on `base_sha` — never the branch's current tip, which may have moved ahead of the PR's actual base
- Setting sparse-checkout
- Reporting the checkout path, modules, and file count

## Notes

- Depth 1 — we only need the exact base commit (`base_sha`), not its history
- When `~/faire/{repo}` exists, the script creates a **git worktree** (detached HEAD) at `~/faire/.faire-reviews/{repo}` instead of cloning, avoiding duplicate repos and branch conflicts
- When `~/faire/` exists but the specific repo doesn't, the script falls back to a shallow/sparse clone into `~/faire/.faire-reviews/{repo}`
- When `~/faire/` doesn't exist (e.g. isolated Claude workspace), the script clones into `.faire-reviews/{repo}` relative to the workspace root
- One checkout per repo at `.faire-reviews/{repo}` — reused across PRs to avoid eating disk space
- Clean up for worktree-based checkouts: `git -C ~/faire/{repo} worktree remove .faire-reviews/{repo}` (or `rm -rf` the directory and run `git worktree prune`)
- Clean up for clone-based checkouts: `rm -rf .faire-reviews/{repo}`
