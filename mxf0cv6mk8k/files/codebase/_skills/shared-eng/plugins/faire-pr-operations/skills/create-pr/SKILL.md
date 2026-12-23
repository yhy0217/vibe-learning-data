---
name: create-pr
description: Use this skill whenever Claude creates or updates a pull request on behalf of the user. Runs the standard PR operations that should accompany any Claude-authored PR — currently, applying the `claude` label so Claude-generated/updated PRs are identifiable. Trigger on phrases like "create a PR", "open a pull request", "update the PR", "push this PR", or any flow that ends in `gh pr create` / `gh pr edit`.
metadata:
  id: 333bb884-73b2-45a3-ae35-dd9c327997b6
  product_area: AI_TOOLS
  version: 1
allowed-tools:
  - Bash(gh pr view *)
  - Bash(gh pr edit *)
  - Bash(gh label create *)
  - Bash(gh label list *)
---

# Create PR (PR Operations)

Run this skill immediately after Claude creates or updates a pull request. It performs the standard operations that should accompany any Claude-authored PR change.

## When to run

- Just after `gh pr create` (PR creation by Claude).
- Just after `gh pr edit` or any other update Claude pushes to an existing PR (new commits, description edits, etc.).
- Any other flow where Claude authors or mutates a PR (Graphite submit, MCP `create_pull_request`, etc.).

If the user created or updated the PR themselves without Claude's involvement, do **not** run this skill.

## What to do

Apply the `claude` label to the PR. This is the only operation today, but more may be added here over time.

### 1. Identify the PR

- If you just ran `gh pr create`, parse the PR URL/number from its stdout.
- Otherwise, determine the PR for the current branch:

  ```bash
  gh pr view --json number,url -q '.number'
  ```

### 2. Add the `claude` label

Use the GitHub CLI. This is idempotent — re-adding an existing label is a no-op:

```bash
gh pr edit <pr-number> --add-label claude
```

If the label does not yet exist in the repo, create it once, then retry:

```bash
gh label create claude \
  --description "PR created or updated by Claude" \
  --color "A371F7"
gh pr edit <pr-number> --add-label claude
```

### 3. Report

Briefly confirm to the user that the `claude` label was applied, along with the PR URL. Keep it to one line.

## Notes

- **Idempotent**: safe to run multiple times on the same PR.
- **Scope**: only the `claude` label for now. Do not add other labels, reviewers, or comments as part of this skill unless the user asks.
- **Failures**: if `gh` is not authenticated or the repo disallows labels, surface the error to the user rather than silently swallowing it — do not retry in a loop.
