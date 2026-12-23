---
name: github-interactive-pr-review
description: "Sub-skill: Faire-specific interactive GitHub PR review for a single PR. Reads pre-fetched context, summarizes changes, flags issues, drafts comments, and posts review via downstream sub-skills."
user-invocable: false
metadata:
  id: 63960ada-01a9-4a94-9575-98a5012f9756
  product_area: AI_TOOLS
  version: 4
allowed-tools:
  - Skill(pr-review:github-fetch-pr-context *)
  - Skill(pr-review:github-post-pr-comments *)
  - Skill(pr-review:github-submit-pr-review *)
  - Bash(${CLAUDE_PLUGIN_ROOT}/scripts/resolve-persona-path.sh *)
---

# Interactive GitHub PR Review

**This is a Faire-specific review tool. All reviews MUST follow Faire conventions. Repo-specific conventions are loaded from `references/` and must not be flagged as issues.**

Review the GitHub PR specified by `$ARGUMENTS`. All context has been pre-fetched by `github-fetch-pr-context` — this skill does not call the GitHub API directly.

## Input

- `$ARGUMENTS[0]` — PR number (required)
- `$ARGUMENTS[1]` — owner/repo, e.g. `Faire/backend` (required)
- `$ARGUMENTS[2]` — path to the context directory containing `context.md` and `diff.patch` (optional — if omitted or the files are missing, `github-fetch-pr-context` is invoked automatically)

## Workflow

### 1. Check prerequisites

Verify that `context.md` and `diff.patch` exist in the context directory provided in `$ARGUMENTS[2]`. If the path was not provided or either file is missing, invoke `/pr-review:github-fetch-pr-context {number} {owner/repo}` first and use the returned context directory path.

### 2. Load the reviewer persona

Resolve the persona file path via the plugin's shared resolver:

```bash
${CLAUDE_PLUGIN_ROOT}/scripts/resolve-persona-path.sh --read
```

The script prints the first candidate path that exists and exits 0; it exits 1 with no output when no persona file exists. Candidate paths are defined in the resolver script itself (single source of truth shared with `generate-reviewer-persona`).

**If the script exits 0 with a path**: read that file with the Read tool. Apply its guidance throughout the review — tone, comment framing, conciseness, focus areas, won't-flag list, severity framing, verdict preference default, and example phrasings for matching the reviewer's voice.

**If the script exits 1**: proceed with a default persona (neutral tone, leading-question framing, concise comments, `COMMENT` as the default verdict). In the review intro surfaced to the user, include this one-line note:

> _Using a default persona. Run `/pr-review:generate-reviewer-persona` to personalize future reviews with your voice, focus areas, and verdict defaults._

### 3. Load repo-specific conventions

Look up the repository in `references/conventions-index.md`. If a matching conventions file exists, load it from `references/` and treat its contents as accepted patterns that must not be flagged during review.

### 4. Load PR context

Read `context.md` from the context directory (resolved in step 1):

- PR metadata: `number`, `title`, `author`, `repo`, `base_branch`, `head_sha`
- `description` — the PR body text
- `bot_comments` — for determining reviewer role
- `review_comments` — existing inline review comments (for thread awareness). Each entry includes `is_resolved`, `is_outdated`, and `created_at`.
- `commits` — oldest-first list of commits with `sha`, `author_date`, and `message_first_line`
- `changed_files` — list of all changed file paths

**Thread resolution + commit timing are in `context.md` — use them before hitting the API.** When assessing whether a prior reviewer concern is still open, check `review_comments[].is_resolved`/`is_outdated` and compare the comment's `created_at` to subsequent `commits[].author_date` + `message_first_line` to judge whether it was likely addressed. Do not run ad-hoc `gh api graphql` or `gh api repos/.../commits` calls for this.

Read `diff.patch` from the same directory.

### 5. Check PR description

- Must include **what** the change is and **why** it's being done
- Flag if either is missing

### 6. Determine review role

- Check `bot_comments` to determine why the reviewer was tagged
- Common roles are listed in the repo-specific conventions file (if loaded)
- Be careful to distinguish between reviewers — bot tagging another person doesn't explain why you were tagged

### 7. Present file summary

- One-line summary per file in a table: file | summary
- Mark each file as prod or test
- Highlight files requiring attention

### 8. Link flagged files

- Read `diff_links.md` from the context directory and use the URL for each flagged file
- No line numbers needed for file-level links

### 9. Show code snippets

- Always show snippets for flagged files
- Indicate whether each snippet is production or test code

### 10. Draft comments

- Apply the loaded persona's guidance for tone, comment framing, and conciseness.
- If no persona was loaded in step 2, use these defaults:
  - Frame comments as leading questions — e.g. "should this match the pattern used by the other fields?", "didn't we decide X belongs in Y?", "isn't this already handled by the helper above?"
  - Use direct language on important issues rather than hedging words like "prefer" or "consider"
  - Keep comments concise
- Always draft comments for the reviewer to see, and wait for confirmation before posting.

For each comment, specify:

- `file` — the file path (must match a path in `changed_files`)
- `snippet` — a literal code snippet from the diff that identifies where the comment goes
- `body` — the comment text

**Thread awareness:** Check `review_comments` in `context.md` for existing discussions on the same lines or files. When your feedback relates to an existing thread, use `in_reply_to` (the comment ID) instead of creating a new inline comment. Skip threads where `is_resolved` is true, or where `is_outdated` is true and a later commit (by `author_date`) plausibly addresses the concern based on its `message_first_line`.

**Line numbers are resolved downstream by `github-post-pr-comments` from the snippet — provide the snippet only.**

### 11. Post comments

Invoke `/pr-review:github-post-pr-comments` with the drafted comments:

1. **Dry-run** — validate all comments resolve to the correct lines
2. **Resolve ambiguities** — if the dry-run returns `"has_errors"`:
   - For `"ambiguous"`: examine the candidates' surrounding context, pick the correct one by adding `"candidate": N`
   - For `"no_match"`: check near-matches, correct the snippet text
   - Re-run dry-run (maximum 3 retries)
   - If still failing after 3 retries, drop the problematic comments and note them in the review body
3. **Submit** — once dry-run returns `"ready"`, submit

### 12. Submit review verdict

Read the `--submit` output from step 11. If `review_created` is `true`, **a COMMENT-event review was already submitted as the wrapper for the inline comments** — call this out before asking the user, e.g.:

> _Inline comments posted as a Comment-event review (already recorded as your verdict). Submit a separate verdict only to Approve, Request Changes, or add a PR-level summary._

If `review_created` is `false` (replies-only or nothing posted), no verdict has been recorded yet.

Draft a brief review body based on the review context. If a persona was loaded in step 2, use its voice and pre-select the verdict that matches the persona's default verdict preference. Present the options with AskUserQuestion in this order:

1. **Approve**
2. **Request changes**
3. **Comment** — add a PR-level summary alongside the inline comments (the script rejects empty bodies and fillers like "see inline" with exit code 2)
4. **Skip** — end without submitting another verdict

If the reviewer types a free-form response instead of selecting an option, use their text as the review body and re-prompt with the same options.

If the reviewer chooses **Skip**, end the review. When `review_created` was `true`, this is the expected path for a plain Comment verdict — the inline-comments review already covers it.

If the reviewer chooses **Comment**, invoke `/pr-review:github-submit-pr-review` with their body. If the script exits 2 (rejected body), treat the verdict as already recorded by the inline-comments review and end without retrying.

For **Approve** and **Request changes**, always invoke `/pr-review:github-submit-pr-review` with the selected event and body.
