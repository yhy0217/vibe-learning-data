# Linear MCP — Interaction Patterns

**Parent skill:** [`../SKILL.md`](../SKILL.md) — read that first for when this reference applies.

---

## Probe: verify the Linear MCP is available

Before any read or write, call `mcp__linear__list_teams` with no filters (or a minimal query).

- **Succeeds** (even with zero results) → MCP is available. Continue.
- **Fails / tool not found** → this is an MCP-unavailable blocker. Report it to the user in the
  calling skill's own words (name the calling skill, e.g. "/groom-ideas needs Linear MCP write
  access") and **STOP**. Do not fall back to HTTP calls — an unavailable MCP is a hard stop for
  every Builder skill that touches Linear, not something to route around silently.

Linear is the system of record. A skill never "skips the Linear step and continues with
everything else" — there is no local store to fall back to, so skipping the write loses the work.

## Resolve/create idempotency (projects, issues)

Every entity a skill might need in Linear follows the same shape:

1. **Check the cached entry first** — the `linear` block in the project's `spec-meta` document.
   A populated cache entry means "already exists, do not recreate it" — use it directly.
2. **If the cache is empty or absent, check Linear itself** before creating anything:
   - Projects: `mcp__linear__get_project` (by slug/id) or `mcp__linear__list_projects`.
   - Issues: `mcp__linear__list_issues` filtered to the project, matched by label first and
     exact title second (see `amplified-projects.md`). This lookup fallback is what makes a
     crashed-and-resumed run safe even when `spec-meta` was never updated — the calling skill
     would otherwise mint duplicate issues on every re-run.
3. **Only create if neither the cache nor Linear itself has it.**
4. **Persist whatever was found or created** back into `spec-meta` (or the calling skill's
   in-memory state before the document write) immediately, so the next run's step 1 finds it.

This is a mechanical pattern, not a policy on _what_ to name things or _when_ to ask the user —
that stays in the calling skill.

**Project URL slugs:** a Linear project URL looks like
`https://linear.app/{workspace}/project/{full-slug-with-id}/overview`. `get_project` needs the
**full slug** (e.g. `blairs-test-project-8-91dabf1d8f7b`), not a shortened or guessed version.
Take the path segment immediately after `/project/` and drop any trailing segment like
`/overview`. Once resolved, use the returned `id` for all subsequent calls, not the slug.

## `labels` — replace semantics

`mcp__linear__save_project` and `mcp__linear__save_issue` both accept a `labels` param that
**replaces the full label set** on that entity — it is not additive/patch semantics.

- **Omit `labels` entirely** (do not pass an empty array or a partial list) whenever a skill is
  not deliberately managing labels on that entity. Passing anything — even `[]` — would strip
  existing labels.
- **Pass the full, resolved set** only when intentionally setting labels. Always read the
  entity's current labels first and merge, rather than appending to what you assume is there.
  This matters most on automation-created checkpoint issues, which already carry `Amplified`
  plus their `Review checkpoint` label — clobbering those breaks the design review queue.
- **Never call a label-creation tool.** If a label named in the `amplified-os` taxonomy does
  not resolve, report it to the user and continue without it. Creating one is a manual,
  out-of-band team decision.

Labels resolve by name or ID. Project and issue labels are separate namespaces —
`list_project_labels` vs `list_issue_labels`. Names:
`../../amplified-os/references/linear-conventions.md`. Stable project IDs:
`amplified-projects.md`.

## Status transitions

Both tools take a free-form `state` string that resolves against a state type, name, or ID.

- **Projects:** `save_project` with `state: "In Progress"` (or `Grooming`, `Backlog`,
  `Planned`, `Launched`, `Done`, `Canceled`). Workspace-level, so the same names work
  everywhere.
- **Issues:** `save_issue` with `state: "In Review"` (or `Triage`, `Backlog`, `Todo`, `In
Progress`, `Done`, `Canceled`, `Duplicate`). Team-level, so a pod may have customized them —
  if a `state` write fails to resolve, call `mcp__linear__list_issue_statuses` for the team,
  match by Linear category (`started`, `completed`, …) rather than by name, and report the
  substitution.

**Never hand-manage the status of an implementation issue that has a branch or PR.** The
GitHub integration moves it In Progress → In Review → Done. Setting it manually fights the
automation.

## `parentId` vs `blocks` / `blockedBy`

`save_issue` supports two different kinds of issue relations — do not conflate them:

- **`parentId`** — a parent/child (sub-issue) relationship. Use this when the child is scoped
  work under the parent, such as splitting a deliverable across pods.
- **`blocks` / `blockedBy`** — a scheduling dependency between otherwise-independent issues.
  Both are **append-only**; use `removeBlocks` / `removeBlockedBy` to retract an edge.

Do not express a dependency as `parentId`, and do not express sub-work as `blockedBy`.

## Users, assignees, and mentions

- **Current user:** `mcp__linear__get_user` with `"me"` returns the authenticated Linear user —
  id, name, `displayName`, and `email`. This is the only source of "who is running this skill".
- **Assignee:** `save_issue` takes `assignee` (not `assigneeId`), accepting a user ID, name,
  email, or `"me"`. There is no `assigneeId` param — passing one is a validation error.
- **Mentions:** in any `description` or comment `body`, mention with `@displayName` (e.g.
  `@johndoe`). Resolve a person to their display name with `mcp__linear__list_users` before
  writing the mention — an unresolved `@name` renders as plain text and the reviewer is never
  notified, which silently breaks a review request.
- **No "my teams" query.** `list_teams` filters only by `query` (a name/key substring), so it
  can never be narrowed to the teams one person belongs to. Resolve a person's team from
  Workday (`../../snowflake-mcp/SKILL.md`) or ask them — never present the unfiltered
  `list_teams` result as if it were their memberships.

- **Never reassign a checkpoint issue to its reviewer.** The DRI keeps ownership; reviewers are
  reached by mention, not by assignment.

## Comments

`mcp__linear__save_comment` starts a thread with `body` plus exactly one parent reference —
for a checkpoint that is `issueId`. Pass `parentId` instead to reply within an existing thread.

Review feedback belongs in Linear comments so the history stays visible. When a skill records
a review outcome, it comments on the issue rather than editing the description out from under
the discussion.

## Markdown, not escape sequences

Every `description` and `body` field takes Markdown with **literal newlines**. Do not send
`\n` escape sequences — they render verbatim and produce an unreadable issue.

## Hard stop on MCP unavailable

Once the probe above fails, or any subsequent write fails with an error indicating the MCP
itself (not just a single bad request) is unreachable, the calling skill stops the entire flow.
Surface the underlying error verbatim alongside the calling skill's own stop message.
