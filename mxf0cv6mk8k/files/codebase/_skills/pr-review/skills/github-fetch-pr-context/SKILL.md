---
name: github-fetch-pr-context
description: "Sub-skill: fetches GitHub PR metadata, diff, bot comments, and existing review comments via the gh CLI and writes structured context files for downstream review skills."
user-invocable: false
metadata:
  id: cda3579a-39c0-4cc1-8c90-99e6c99f4f4c
  product_area: AI_TOOLS
  version: 1
allowed-tools:
  - Bash(python3 ${CLAUDE_SKILL_DIR}/scripts/fetch-pr.py *)
---

# GitHub Fetch PR Context

Fetches all PR data from GitHub in a single step and writes structured files for downstream skills. This consolidates the GitHub API calls that were previously scattered across checkout and review skills.

**Platform:** Requires the `gh` CLI (GitHub CLI). Uses one GraphQL query for PR metadata, issue-level comments, review threads (with resolution state), and commits, plus a separate REST call for the raw unified diff.

## Input

- `$ARGUMENTS[0]` — PR number (required)
- `$ARGUMENTS[1]` — owner/repo, e.g. `Faire/backend` (required)

## Workflow

### 1. Run the fetch script

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/fetch-pr.py {number} {owner/repo}
```

The script writes three files to `.faire-reviews/.pr-context/{repo}/{number}/`:

- **`context.md`** — structured metadata, designed to be read end-to-end with a single `Read`
- **`diff_links.md`** — a `file_path` → deep_link list for the diff view. Read this only when linking a flagged file.
- **`diff.patch`** — raw unified diff

Output is Markdown, not a parseable data format — these files are meant to be read straight into context, not parsed with `jq`/a YAML loader. Free-text bodies are wrapped in a code fence sized past any backtick run they contain, so an arbitrary comment body cannot break out of its block. The format carries no third-party dependency, so the script runs on a bare system Python 3.

The script prints the output directory path to stdout.

### 2. Output contract — `context.md`

Field labels (`review_comments[].is_resolved`, `commits[].author_date`, etc.) match the keys downstream skills reference. List items use `### section[i]` headings; each comment's free-text `body` follows its fields inside a fenced block.

````text
# PR #4521 — Faire/backend

- title: Add translation fallback logic
- author: alice
- base_branch: main
- base_sha: 042a6e946da6fa074c94fe14c108d8d5aebfe433
- head_sha: abc123def456

## description

```
PR body text...
```

## changed_files

- catalogs/src/.../Foo.kt
- core/src/.../Bar.kt

## modules

- catalogs
- core

## bot_comments

### bot_comments[0]
- id: 1234
- author: faire-bot

```
Requesting review from @backend-product-owners...
```

## review_comments

### review_comments[0]
- id: 5678
- path: catalogs/src/.../Foo.kt
- line: 42
- author: carol
- in_reply_to_id:
- created_at: 2026-05-26T17:47:00Z
- is_resolved: false
- is_outdated: false

```
Should this be nullable?
```

## commits

- abc123def456  2026-05-26T18:04:00Z  Expand tests with X coverage
````

Empty fields render blank after the colon (e.g. an absent `in_reply_to_id`); empty sections render `(none)`.

`base_sha` is the exact commit the PR was opened/rebased against (GraphQL `baseRefOid`) — not the current tip of `base_branch`, which moves independently as other PRs merge. Checkout skills must use `base_sha`, not `base_branch`, to land on the commit the PR's diff actually applies to.

### Output contract — `diff_links.md`

```text
# diff links

- `catalogs/src/.../Foo.kt` → https://github.com/Faire/backend/pull/4521/changes#diff-a1b2c3...
- `core/src/.../Bar.kt` → https://github.com/Faire/backend/pull/4521/changes#diff-d4e5f6...
```

### 3. Thread resolution and commit timing

All comments in the same review thread share `is_resolved` / `is_outdated`. The fields come from the GraphQL `reviewThreads` connection — the REST `/pulls/{n}/comments` endpoint does not expose them.

`commits` is ordered oldest-first. Compare `review_comments[].created_at` to subsequent `commits[].author_date` + `message_first_line` to judge whether a thread's concern was likely addressed without making additional API calls.

### 4. Module extraction

Modules are extracted deterministically from changed file paths using rules in `references/module-rules.json`. This replaces the previous approach of having the LLM parse file paths.

## Troubleshooting

- **Authentication errors from `gh`**: Ask the user to run `gh auth login`.
- **Empty diff**: The PR may have no file changes. `context.md` will show `(none)` under `changed_files` and `modules`, `diff_links.md` will show `(none)`, and `diff.patch` will be empty.
