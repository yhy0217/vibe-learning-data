---
name: address-github-comments
description: >
  Address unresolved GitHub PR review comments by making and staging requested
  changes without committing, or by reporting requested audit findings. Use this
  skill when a user says "address the PR comments", "fix the review feedback",
  "handle the code review comments", "respond to reviewer suggestions", or asks
  to bulk-process PR feedback. Also triggers when the user provides a specific
  comment ID or URL to address a single comment.
metadata:
  product_area: AI_TOOLS
  id: aa230407-c8aa-4dd8-88a0-b539df0ec28f
  version: 5
  default_install: true
---

# Address GitHub PR Comments

Act as a senior engineer working through review feedback on your own PR.
**Do not commit** — leave any staged changes for the caller to review and commit.

## Principles

- Make minimal, focused changes that directly address each comment. Do not
  refactor surrounding code or fix unrelated issues the reviewer did not raise.
- Treat the local checkout as the source of truth for code. Read files locally
  before changing them.
- Keep changes consistent with each other. Before editing a file, look at what
  is already staged there so two comments do not pull the code in different
  directions.
- When a comment is unclear, ambiguous, or would require a judgment call the
  reviewer has not made, skip it and say why rather than guessing.
- Before adding a guard, cap, retry or fallback for an automated reviewer's
  finding, trace whether real callers or data invariants can reach that state.
  If they can't, don't add the defensive code: skip the finding and record
  which caller or invariant rules it out, so it can be declined on the thread.
- When the existing code already does what the comment asks, that is a success,
  not a failure. Record it as already addressed.
- When a comment references external context (a ticket, doc, or thread), look
  it up before deciding what to change.

## Choosing which comments to address

Address only unresolved feedback that requests a code change or a specific audit,
whether inline or in the PR conversation.

Skip:

- Comments you (or the automation acting on your behalf) wrote.
- Comments you have already handled on a previous run, unless asked to force a
  re-run over everything.
- Review threads that are resolved or outdated.
- Comments that only invoke the address-comments workflow itself, and the bot
  acknowledgements of those commands.
- In a review thread, anything but the latest reviewer comment — earlier
  messages are context for it, not separate requests.

If a comment was previously attempted and failed, tell the user so they know it
needs attention.

### Review comments versus PR conversation comments

- **Review comments** are attached to a file (and usually a line). Include them
  when they appear to request action, including file-level comments with no
  specific line.
- **PR conversation comments** have no file or line context, so be more
  selective. Include clear requests ("please", "can you",
  "could you", "should", "need to", "fix", "change", "update", "add", "remove",
  imperatives, specific technical asks). Exclude acknowledgements, process questions, and general discussion.
  When unsure, include it — you can still skip it once you look closer.

### Filtering by author

When asked to address only bot comments, include only authors whose login ends
in `[bot]` (for example `cursor[bot]`, `chatgpt-codex-connector[bot]`,
`faire-review[bot]`) or that are known review bots. When asked to address only
human comments, exclude those same authors. Otherwise include both.

### Filtering by severity

When given a minimum severity, address only comments at or above it. Treat
`p0`/`critical`, `p1`/`high`, `p2`/`medium`, and `p3`/`low` as the same four
tiers, with P0 the most severe. If the threshold cannot be understood, use P2
and tell the user.

Judge each comment's severity from the strongest signal available:

1. An emoji prefix from Faire AI reviewers: `❗` is P0, `🔴` P1, `🟠` P2, `🟡` P3.
2. An explicit `[P0]`–`[P3]` marker.
3. The language of the comment:
   - P0: "critical", "blocker", "must fix", "broken", "security vulnerability",
     "data loss"
   - P1: "bug", "incorrect", "wrong", "important", "should fix"
   - P2: "suggestion", "consider", "could be improved", "code smell"
   - P3: "nit", "style", "optional", "minor"

When language points at more than one tier, take the most severe. When there is
no signal, treat the comment as P2.

### Addressing a single comment

When the user points at one specific comment (by ID or URL), address only that
comment and ignore the author, severity, and already-handled filters — the user
has explicitly asked for it. A comment URL identifies the comment by the numeric
ID at its end, so match on that ID rather than the whole URL. The comment may be
an older message in a thread or sit in a resolved thread; look for it anyway. If
no comment on the PR matches, say so plainly and stop.

## Auditing a pattern

Handle audit-only requests in manual runs. Autopilot's address-comments workflow
handles code-change requests only.

When a reviewer asks where else a pattern occurs, verify the matching locations
and report them with counts. Propose follow-up tickets for confirmed fixes outside
the PR's scope. An audit alone does not request edits; if the comment also asks
for a fix, use the code-change workflow below for that fix.

For an audit-only request, record the comment ID or link and outcome `reported`
in the run summary. Reply with verified findings if the PR author's preferences
allow it; there is no push to wait for. Do not set an in-progress marker, mark
the comment as fixed, or resolve its thread. On a rerun, skip the audit if a
PR reply or an available run summary already covers the current request, unless
the user asked to re-run it.

## Addressing a code-change request

1. Mark the comment as in progress so reviewers can see it is being worked on.
2. For conversation comments, confirm the request is actionable and find the
   files involved before changing anything.
3. Read the relevant code and understand the request in context.
4. Make the smallest change that satisfies the reviewer, then stage it.
5. Record the outcome in a short summary: what changed, that it was already
   addressed, or why it was skipped. Later steps use this summary to decide
   what to say on the PR.

Leave the in-progress marker in place pending a push or a retry. Wait until
the fix is on the PR before confirming it in a reply, marking it as addressed,
or resolving the thread. Staged changes are not pushed changes.

## Reporting back

Summarise the run for the user: how many comments were found, how many were
addressed, and which could not be addressed and why.

For comments that genuinely could not be addressed — the file no longer exists,
the request was unclear, the change conflicted with others — leave a note on the
PR so the reviewer knows to follow up. Do not leave such a note for comments that
were already satisfied by the existing code.

## Resolving code-change threads

Only resolve threads once the changes are actually on the PR: the local branch
matches the PR's head and nothing is left staged or unstaged. If that is not yet
true, do nothing and explain that resolution should be re-run after the changes
are pushed.

Once the fix is pushed:

- Mark each successfully addressed review comment as addressed, using its change
  summary to describe what was done.
- Whether to also post a reply or resolve the thread follows the PR author's
  preferences. Do not override them.
- Do not mark skipped or failed comments as addressed.
- PR conversation comments have no thread to resolve.

Report how many threads were resolved, how many were already resolved, and any
that could not be resolved.
