---
name: pr-description-backend
description: >
  Write short, human-readable PR titles and Why-only bodies for Faire/backend
  (omitting the ### Why heading unless other headings are present). Use when
  opening or editing a PR, drafting a title or body, updating a PR after
  follow-up commits, or before gh pr create, gh pr edit, or ManagePullRequest —
  including stacked and agent-opened PRs.
paths:
  - "**"
metadata:
  product_area: SAMURAI
  id: cdcc61f7-6ef7-4532-81bd-3cd2717f4852
  version: 9
---

# PR titles and descriptions

**Hard rule:** Never invent sections (`## What`, `## Changes`, `## Summary`,
`## Verification`, `## Test plan`, `## Human/Bot Description`). Omit the
`### Why` heading when the body has no other headings — just write the
explanation directly. Only add `### Why` if the body has other headings besides
it (for example, preserved human-authored sections). Put test and lint commands,
run logs, and CI status summaries in chat or the agent report, not the PR body.

## Title

Imperative mood, concise (~72 chars or fewer); this is the What
(`CONTRIBUTING.md`: "What should be left to the title"). Describe the actual
effect and scope of the final diff (matching rollout percentages, setting
names, and whether anything is rolled out yet), and avoid repeated series
prefixes or invented bracket tags like `[18/21]`. Example:
`Add pr-description-backend skill`.

## Why

Reviewers' time is expensive: write a **glanceable** summary a reviewer can scan
in seconds and an on-call responder can understand later. **Aim for 1–3
plain-English sentences** (one sentence is enough for simple PRs), written
directly like explaining the change to a teammate. Skip:

- Class/method names, file/commit lists, and step-by-step code mechanics (leave
  those to the diff).
- Reassurances about unaffected paths in a feature or bug fix ("live products
  keep existing behavior", "no extra query").
- Selling, recap, or repetition (no "This PR improves/enhances...", no narrating
  the investigation or rejected alternatives, no repeating the same point twice).
- Internal bookkeeping (Agent Store paths, worker IDs, or private agent thread
  links reviewers can't open).

Include only what applies (this is not a checklist to fill on every PR):

- **Why we need this:** the concrete problem, bug, or goal — link evidence
  (e.g., a Datadog log) instead of explaining the symptom at length.
- **Why this approach:** the key design choice or tradeoff, not implementation
  details.
- **Behavior-preserving refactor:** state what stays the same, including any surprising legacy
  behavior kept for parity, and how equivalence was checked. If pinning tests were added, point
  to them (link the lower PR if it adds them) and say, when verified, that they passed unchanged
  on the pre-refactor code (`main` or the stack below) and on the refactor. If you also checked a
  mutation, name the concrete behavior change the tests caught.
- **Rollout or stack context:** one line for deploy-order or compatibility
  constraints, setting environments/rollout %, or linked related PRs / what a
  follow-up PR will do. Never use magic-number stack references ("PR 4") or
  stale "based on main" notes — each PR must read standalone.
- **Links:** include real Linear/Jira or design-doc links at the top of the body
  when available; summarize key decisions instead of dropping bare Slack links,
  and never invent ticket keys.

Bad (repeats the diff and lists tests): "Adds `ReservedStockReader`, updates
`SyncJob` to query with limit 50 over a 30-day window, and adds unit tests.
`bazel test //shipping/...` passes."

Bad (too wordy — defensive footnotes and mechanics): "When a brand re-uploads a
sheet with a deleted product's token split across rows, the uploader tells them
to group those rows, which only leads to a second error. We now show the
deleted-product error straight away. Live products keep the existing grouping
error, and the lookup only runs for split-up tokens so normal uploads make no
extra query."

Good (same change, glanceable): "Previously we told brands to dedupe split rows,
which only led to a second error saying the product is deleted. Instead, we
surface deleted products immediately."

Good (multi-case behavior change):

> Backorder/discontinue inventory updates now target the order's location
> instead of always writing to the brand's default location. We skip the "mark
> out of stock" on-hand step for warehouse-managed orders since warehouse
> on-hand comes from syncs.
>
> | Case                                         | Before                   | After            |
> | -------------------------------------------- | ------------------------ | ---------------- |
> | Backorder / discontinue committed update     | Brand's default location | Order's location |
> | "Mark out of stock" on-hand, brand order     | Runs at brand location   | Unchanged        |
> | "Mark out of stock" on-hand, warehouse order | Runs at brand location   | Skipped          |

## Preserve humans

Never overwrite, delete, or wrap human-authored PR body text in
`## Human Description` / `## Bot Description` splits. Only fill empty template
sections or update when asked.

On follow-up pushes that change behavior, scope, or rollout values, re-read the
title and body against the full `git diff`: update stale agent-authored text in
place (never append a second copy or a duplicate `### Why`; if harness-owned
`<!-- CURSOR_AGENT_PR_BODY_* -->` markers are present, keep them and edit only
inside them), and flag any stale human-authored claims in chat instead of
rewriting them.

## Opening a PR

Pass the Why-only body to `ManagePullRequest`, `gh pr create`, or `gh pr edit`.
Drop empty link placeholders and other unused HTML comments.
