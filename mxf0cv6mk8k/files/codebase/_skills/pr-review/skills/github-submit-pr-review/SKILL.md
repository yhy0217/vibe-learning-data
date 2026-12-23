---
name: github-submit-pr-review
description: "Sub-skill: submits a GitHub PR review verdict (approve, request changes, or comment) via the gh CLI."
user-invocable: false
metadata:
  id: 3942da51-85a1-4c86-bdc6-bbdf5e05c530
  product_area: AI_TOOLS
  version: 3
allowed-tools:
  - Bash(python3 ${CLAUDE_SKILL_DIR}/scripts/submit-review.py *)
---

# GitHub Submit PR Review

Submits a review verdict on a GitHub PR. This is the final step after comments have been posted.

**Platform:** Requires the `gh` CLI (GitHub CLI) and targets the GitHub REST API.

## Separate command for writes (optional)

Set `PR_REVIEW_GH_WRITE_CMD` to submit the verdict through a different command than reads, for example when `gh` is logged in with a read-only token and the write token stays in 1Password:

```bash
export PR_REVIEW_GH_WRITE_CMD="op plugin run -- gh"
```

It holds a command prefix, never a token. Reads always use `gh`, and so do writes when it is unset or blank. If it is malformed or its executable is missing, the script exits 1 without posting; it never falls back to `gh`. `--payload` never runs it.

The 1Password CLI needs to reach the 1Password desktop app, which a sandboxed shell may block.

## Input

- `$ARGUMENTS[0]` — PR number (required)
- `$ARGUMENTS[1]` — owner/repo, e.g. `Faire/backend` (required)
- `$ARGUMENTS[2]` — event: `APPROVE`, `REQUEST_CHANGES`, or `COMMENT` (required)

## Workflow

### 1. Submit the verdict

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/submit-review.py {number} {owner/repo} {event} --body "review summary"
```

- `APPROVE` — approve the PR, optionally with a summary
- `REQUEST_CHANGES` — request changes with a summary explaining what needs to change
- `COMMENT` — leave a PR-level summary alongside any inline comments

`--body` is optional for `APPROVE` and `REQUEST_CHANGES`. For `COMMENT`, the script requires a PR-level summary in `--body` and rejects empty bodies and the filler set `{"see inline", "see comments", "see comments inline", "see inline comments", "comments inline", "inline"}` (case- and trailing-period-insensitive) with exit code 2. Posting inline comments via `post-comments.py` already creates a review with a COMMENT verdict, so invoke this script with `event=COMMENT` only when the body is a summary distinct from the inline-comments content.

When approving, keep the body brief (e.g. "LGTM."). When requesting changes, explain what needs to change.

Before posting, the script checks the PR's live state and refuses to submit a verdict on a PR that is already merged or closed, exiting 1 with `"status": "pr_merged"` or `"pr_closed"`. Do not retry — stop and tell the user the PR is no longer open. `--payload` skips the check since it posts nothing.

### 2. Verify

The script prints the review URL on success. Report it to the user.

### 3. Payload (verification only)

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/submit-review.py {number} {owner/repo} {event} --body "..." --payload
```

Outputs the API payload without posting.

## On failure

If `submit-review.py` exits non-zero, stop and surface the full stderr to the user, then ask how to proceed. A `"status": "pr_merged"` or `"pr_closed"` failure means the PR is no longer open — nothing was posted and there is nothing to fix; report it and stop. Suggest checking <https://www.githubstatus.com> for an active GitHub incident, and reporting persistent failures in `#f-pr-review-feedback`.
