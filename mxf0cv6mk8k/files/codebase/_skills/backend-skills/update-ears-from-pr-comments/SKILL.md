---
name: update-ears-from-pr-comments
description: >
  Triage a pull request's review comments against a `.ears` requirements file and decide, comment
  by comment, whether a product requirement is missing, ambiguous, or wrong — then draft the
  requirement change. Use this whenever someone asks to check PR comments for missing
  requirements, says "does this review comment mean we're missing a requirement?", "go through the
  unresolved comments and update the spec", "what do the faire-review findings say about our
  requirements?", "triage this PR against the .ears file", or is working a spec-driven PR where
  reviewers have left findings. Trigger it even when the user only points at a PR number or says
  "check the comments" without naming the requirements file, and even when they say "review
  feedback" rather than "comments". Do NOT use it to fix the code a comment complains about
  (that is `implement-ears-requirements`), and do NOT use it to check a requirements file's
  syntax in isolation (that is `validate-ears-file`).
paths:
  - "**/*.ears"
  - .agents/feature-guides/ears-notation.md
  - laika/.agents/skills/indexer-startup/**
  - laika/.agents/skills/searcher-startup/**
  - layout/.agents/skills/brand-page-layout/**
  - retailers/src/main/kotlin/com/faire/retailers/insider/.agents/skills/insider/**
  - shipping/.agents/skills/dtf-carrier-invoice-ingestion/**
  - shop-integration/.agents/skills/shopify-shipping-cost-sync/**
metadata:
  product_area: AI_TOOLS
  id: e28665a5-6d2c-4085-ba97-a341c735958e
  version: 3
---

# Update EARS requirements from PR comments

On a spec-driven PR, review comments are the main signal that the requirements file is incomplete.
A reviewer — human or bot — points at code and says "this is wrong." Sometimes the code really is
wrong. Just as often the code does exactly what someone intended and **the requirements never said
so**, which is why a reviewer had to guess. That second case is the one this skill exists to catch,
because nothing else in the workflow catches it.

This skill reads a PR's comments, verifies each claim, and decides per comment whether the
requirements file needs to change.

**Read `.agents/feature-guides/ears-notation.md` before drafting any requirement.** Any text this
skill proposes must be valid EARS, and the keyword semantics are narrower than they look.

## Core principles

- **Verify the comment before believing it.** A review comment is a hypothesis about the code, not
  a fact — bot findings especially. Read the code it points at and establish what is actually
  reachable before you conclude anything. A finding can be technically accurate and still
  materially wrong about impact: a path that is blocked in production, dead, or only reachable from
  a staging-only admin endpoint does not justify a product requirement written as though customers
  hit it. State reachability explicitly in every verdict.
- **Product intent is the user's call, never yours.** When a comment reveals the spec is silent,
  there are usually two defensible resolutions — tighten the behavior, or declare the current
  behavior intended and write it down. Choosing between them is a product decision. Present the
  options with their consequences and ask. Do not infer intent from what the code happens to do
  today, and do not infer it from the reviewer's severity marker.
- **"Code is correct AND the spec is silent" is the most valuable finding.** Do not collapse
  triage into bug-or-not. A comment can be a false alarm about the code and still be a true
  signal about the requirements. Those are the comments that improve the spec.
- **This skill does not touch code.** It changes requirement text only. When a comment is a real
  code defect, say so and hand off — do not fix it here, because a code fix smuggled into a spec
  change hides which one the reviewer approved.
- **Never post to GitHub unprompted.** Replying to, resolving, or reacting to a comment is
  outward-facing and visible to the reviewer. Draft the reply, show it, and post only on explicit
  approval.
- **A new requirement usually needs a companion edit.** An exception to an existing requirement is
  only correct if the existing one is scoped to admit it. Otherwise the file asserts both "always
  X" and "sometimes not X", and readers act on whichever they read first.

## Workflow

### 1. Resolve the PR and the requirements file

The user gives a PR number, a URL, or nothing at all. With nothing, resolve from the current
branch.

`gh` is frequently unauthenticated in this environment — if `gh pr list` fails with an auth error,
do not stop. Use the GitHub MCP tools instead:

- `mcp__claude_ai_GitHub_Internal__search_github_pull_requests` — find the PR by author plus a
  distinctive phrase from the branch or commit subject
- `mcp__claude_ai_GitHub_Internal__fetch_github_pull_request_comments` — the comment set
- `mcp__claude_ai_GitHub_Internal__fetch_github_diff` — the diff when you need it

Then locate the `.ears` file the PR is governed by: `find . -name '*.ears'`, preferring one under a
path the PR touches. If the PR touches no `.ears` file and none governs the changed paths, say so
and stop — this skill has nothing to act on.

### 2. Gather and filter comments

`fetch_github_pull_request_comments` returns three streams: `issue_comments` (PR conversation),
`review_comments` (inline, grouped into threads), and `reviews` (review bodies). Inline threads
carry `isResolved`, `isOutdated`, and `isCollapsed`.

Default scope is **unresolved** inline threads plus substantive conversation comments. Skip bot
noise with no finding in it — Trunk merge-queue status, Graphite stack comments, CI chatter.

Resolved and outdated threads are out of scope by default but worth offering: a thread resolved by
a code change may have left the requirements file untouched, so the spec gap it revealed is still
open. Say how many you skipped so the user can ask for them.

Treat human and bot comments the same way. A maintainer's own question about the requirements file
is as much a spec signal as a bot finding — often more.

### 3. Verify each comment against the code

For each comment in scope, read the code it points at and establish:

- **Is the described behavior real?** Quote the `file:line` that confirms or refutes it.
- **What can actually reach it?** Name the callers. Check for production guards
  (`requireRequest(!env.isProduction)`), dead paths, and whether jobs, backfills, or endpoints
  reach the code at all. This is the step most often skipped and the one that most often changes
  the answer.
- **Does the requirements file already cover it?** Cite the requirement ID that does, or state
  that none does.

### 4. Classify

Assign exactly one:

| Verdict          | Meaning                                                 | Action                                    |
| ---------------- | ------------------------------------------------------- | ----------------------------------------- |
| `spec-gap`       | Code behavior is defensible; no requirement governs it  | Draft a requirement — ask intent first    |
| `spec-ambiguous` | A requirement exists but its scope admits both readings | Draft a narrowing/clarifying edit         |
| `spec-wrong`     | A requirement contradicts agreed intent or itself       | Draft the correction                      |
| `code-defect`    | Code violates a requirement that already exists         | Hand off to `implement-ears-requirements` |
| `no-change`      | Comment is invalid, already handled, or out of scope    | Say why in one line                       |

`spec-gap` and `spec-ambiguous` are the common outcomes on a spec-driven PR and are where the value
is. A comment marked 🔴 by a bot lands in `no-change` more often than its severity suggests — the
marker reflects the bot's confidence, not verified reachability.

### 5. Surface the product decisions

For every `spec-gap`, put the decision to the user before drafting. Give each option its
consequence — what changes in the code, what a customer sees, what the rollout looks like. Lead
with a recommendation and say why.

Batch the decisions into one exchange rather than asking serially. Do all the verification work
first so the user answers with full information.

### 6. Draft the requirement change

Once intent is settled, write the change:

- New requirements get the next unused ID. **Never renumber** existing ones.
- Run the cross-requirement checks from `validate-ears-file` — especially: does the new requirement
  contradict an existing one? If so, the change set includes the scoping edit to the existing
  requirement, and both go in the same proposal.
- Match the file's existing vocabulary. Introducing a new term for an existing concept makes the
  file inconsistent even when each requirement is individually correct.
- Validate the drafted text with `validate-ears-file` before presenting it. Do not hand the user a
  requirement that fails the notation checks.

### 7. Report and offer

Report, then offer three things separately, so the user can take any subset: apply the `.ears`
edits, post the drafted replies, and hand the `code-defect` items to
`implement-ears-requirements`.

## Report structure

```markdown
# PR comment triage: #<n> → <path to .ears file>

**Comments in scope:** <n> unresolved (<n> resolved/outdated skipped)

| Comment           | Source                        | Verdict   | Requirement                          |
| ----------------- | ----------------------------- | --------- | ------------------------------------ |
| <link to r38…950> | faire-review `insider-review` | spec-gap  | new INSIDER-17 + scope INSIDER-11    |
| <link to r38…839> | maintainer                    | no-change | notation question, not a requirement |

## <verdict>: <one-line summary of the comment>

**Comment:** <link> — <the reviewer's claim, compressed>
**Verified:** <what the code actually does, with `file:line`>
**Reachable from:** <callers, guards, and whether production can hit it>
**Spec today:** <requirement ID that covers it, or "silent">

**Decision needed:** <the product question, with options and a recommendation>

**Proposed change:** <the EARS text, once intent is settled>

## Drafted replies

<Per comment, the reply text — not posted until approved.>
```

## What good looks like

- Every verdict names what can reach the code, not just what the code says. A finding disposed of
  as "staging-only, production-blocked at `File.kt:122`" is worth more than three findings
  triaged on the bot's severity marker.
- No product decision was made silently. The user can see which options existed and which they
  chose.
- `code-defect` items leave with a clean handoff and no code edited here.
- Requirement drafts pass `validate-ears-file` before the user reads them.
- When a comment is a false alarm about the code but a true signal about the spec, the report says
  both — that is the outcome this skill exists for.
