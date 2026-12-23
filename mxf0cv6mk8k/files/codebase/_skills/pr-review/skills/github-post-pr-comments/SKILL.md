---
name: github-post-pr-comments
description: "Sub-skill: resolves code snippets to exact GitHub PR diff line numbers and posts inline comments and thread replies. Supports dry-run validation with ambiguity resolution."
user-invocable: false
metadata:
  id: e9b14bdc-e3d8-4cb4-ab94-715809e17fec
  product_area: AI_TOOLS
  version: 3
allowed-tools:
  - Bash(python3 ${CLAUDE_SKILL_DIR}/scripts/post-comments.py *)
---

# GitHub Post PR Comments

Posts inline review comments and thread replies to a GitHub PR. Resolves comment placement from code snippets — the caller never provides line numbers.

**Platform:** Requires the `gh` CLI (GitHub CLI) and targets the GitHub REST API.

## Separate command for writes (optional)

Set `PR_REVIEW_GH_WRITE_CMD` to post comments and replies through a different command than reads, for example when `gh` is logged in with a read-only token and the write token stays in 1Password:

```bash
export PR_REVIEW_GH_WRITE_CMD="op plugin run -- gh"
```

It holds a command prefix, never a token. Reads always use `gh`, and so do writes when it is unset or blank. If it is malformed or its executable is missing, the script exits 1 without posting; it never falls back to `gh`. `--dry-run` and `--payload` never run it.

The 1Password CLI needs to reach the 1Password desktop app, which a sandboxed shell may block.

## Input

Provide a JSON object on stdin with the following fields:

```json
{
  "pr_number": 4521,
  "repo": "Faire/backend",
  "head_sha": "abc123def456...",
  "diff_path": "/path/to/diff.patch",
  "comments": [
    {
      "file": "catalogs/src/.../Foo.kt",
      "snippet": "val x = foo!!",
      "body": "should this use .getValue()?"
    },
    { "in_reply_to": 123456789, "body": "thanks, that addresses my concern" }
  ]
}
```

### Comment types

- **New inline comment**: `file` + `snippet` + `body`. The script finds the snippet in the diff and resolves the exact line number. Add `"candidate": N` to disambiguate after a dry-run returns `"ambiguous"`.
- **Thread reply**: `in_reply_to` (comment ID) + `body`. No resolution needed — replies target an existing comment by ID.

## Workflow

### 1. Dry-run — validate all comments

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/post-comments.py --dry-run <<'EOF'
{...input JSON...}
EOF
```

The dry-run first checks the PR's live state and refuses to continue if the PR is already merged or closed:

```json
{
  "status": "pr_merged",
  "pr_state": "closed",
  "error": "PR Faire/backend#4521 is already merged — refusing to post comments. ..."
}
```

Both `pr_merged` and `pr_closed` exit non-zero. Do not retry — stop and tell the user the PR is no longer open. `--submit` performs the same check before posting, so a PR that merges mid-review still cannot receive comments.

Otherwise the script resolves snippets against the diff and returns one of:

**All matched (`"ready"`):**

```json
{
  "status": "ready",
  "comments": [
    {
      "type": "inline",
      "file": "Foo.kt",
      "snippet": "val x = foo!!",
      "body": "...",
      "status": "matched",
      "resolved_line": 42,
      "resolved_side": "RIGHT"
    }
  ]
}
```

**Has errors (`"has_errors"`):**

```json
{
  "status": "has_errors",
  "comments": [
    {
      "type": "inline",
      "file": "Foo.kt",
      "snippet": "return null",
      "body": "...",
      "status": "ambiguous",
      "candidates": [
        {
          "candidate_index": 0,
          "line": "        return null",
          "line_number": 42,
          "context_before": ["..."],
          "context_after": ["..."]
        },
        {
          "candidate_index": 1,
          "line": "        return null",
          "line_number": 87,
          "context_before": ["..."],
          "context_after": ["..."]
        }
      ]
    }
  ]
}
```

### 2. Resolve ambiguities

For `"ambiguous"` comments, examine the candidates' surrounding context and retry with `"candidate": N`:

```json
{ "file": "Foo.kt", "snippet": "return null", "candidate": 1, "body": "..." }
```

For `"no_match"` comments, check the `near_matches` field and correct the snippet text.

**Maximum 3 dry-run retries.** If still failing, drop the problematic comments and note them in the review body.

### 3. Submit

Once dry-run returns `"ready"`:

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/post-comments.py --submit <<'EOF'
{...same input JSON...}
EOF
```

New inline comments are posted as a single review (GitHub wraps inline comments in a review). Thread replies are posted individually against the existing comment IDs.

Output:

```json
{
  "status": "submitted",
  "posted_inline_comments": 3,
  "posted_replies": 1,
  "review_url": "...",
  "review_created": true
}
```

`review_created` is `true` iff at least one inline comment was posted — i.e. a review was created on the PR as the wrapper for those inline comments. Replies do not create a review. Callers can use this flag to decide whether a separate verdict step is still needed.

### 4. Payload (verification only)

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/post-comments.py --payload <<'EOF'
{...input JSON...}
EOF
```

Outputs the resolved GitHub API request bodies without posting.

## On failure

If `post-comments.py` exits non-zero — including HTTP errors like `422 Unprocessable Entity` and network timeouts — stop and surface the full stdout and stderr along with the input JSON to the user, then ask how to proceed.

A 422 typically means the payload is malformed (line not in diff, duplicate comment, body too long). A `"status": "pr_merged"` or `"pr_closed"` output means the PR is no longer open — nothing was posted and there is nothing to fix; report it and stop. A `"status": "stale_diff"` output means the PR head moved since context was fetched — re-run `/pr-review:github-fetch-pr-context` and re-review. Either way the fix is in the input JSON or the diff context.

Suggest to the user:

- Check <https://www.githubstatus.com> for an active GitHub incident.
- Report persistent failures in `#f-pr-review-feedback` with the stderr and PR link.
