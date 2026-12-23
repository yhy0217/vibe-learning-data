---
name: groom-ideas
description: >-
  Summarize a team's Linear Idea backlog, walk pod leads through every idea, and on Accept
  create a Backlog Amplified project (tier, type, and DRI confirmed then). Use for "groom the
  backlog", "groom ideas", "tier these ideas", "triage ideas", "what ideas are waiting", "turn
  this idea into a project", or an Idea URL to promote. Not for submitting ideas — use /idea.
allowed-tools:
  - Read
  - Bash(python3 ${CLAUDE_SKILL_DIR}/scripts:*)
  - AskUserQuestion
  - mcp__linear__list_teams
  - mcp__linear__get_project
  - mcp__linear__list_projects
  - mcp__linear__save_project
  - mcp__linear__list_project_labels
  - mcp__linear__get_issue
  - mcp__linear__list_issues
  - mcp__linear__list_issue_labels
  - mcp__linear__list_issue_statuses
  - mcp__linear__save_issue
  - mcp__linear__list_comments
  - mcp__linear__save_comment
  - mcp__linear__list_documents
  - mcp__linear__save_document
  - mcp__linear__list_users
  - mcp__linear__get_user
  - mcp__notion__notion-fetch
  - mcp__notion__notion-search
  - mcp__snowflake-oauth__sql_exec_tool
metadata:
  product_area: AI_PLATFORM
  id: 2252901e-f990-4ceb-ae67-5746ba021292
  version: 10
---

# Groom Ideas Skill

Walk a team's `Type: Idea` backlog with pod leads. The only Builder entrypoint that creates an
Amplified project — and it does so on **Accept**, via [`references/bootstrap.md`](references/bootstrap.md).

**Read first:**

- `../amplified-os/references/tiers.md`
- `../amplified-os/references/project-types.md`
- `../amplified-os/references/people-and-ownership.md`
- `../amplified-os/references/linear-conventions.md`
- `../snowflake-mcp/SKILL.md`
- `references/bootstrap.md` — Accept path
- Follow the `ask-user-question` skill pattern for every user choice

**Not this skill:** filing a new idea → `/idea`.

## Usage

```bash
/groom-ideas
/groom-ideas --team RETAILER
/groom-ideas https://linear.app/faire/issue/RET-123/...
```

| Input / flag    | Effect                                     |
| --------------- | ------------------------------------------ |
| `--team <name>` | Groom one team's Idea backlog only         |
| Linear Idea URL | Groom that idea after showing team context |

## Execution Flow

1. Resolve team
2. Pull the Idea queue
3. Summarize the backlog
4. Decide every idea (Accept → bootstrap immediately)
5. Report

---

### Step 1: Resolve team

If a Linear Idea URL was passed, fetch it and use its team. If `--team` was passed, match it
via `list_teams`. If both are present and disagree, stop and ask which to groom.

Otherwise, Workday is the only source of a suggested team:

1. Call `get_user` with `"me"` and run the worker lookup from `../snowflake-mcp/SKILL.md` on the
   returned **name** — email is masked in Workday and never matches. Read the non-empty
   `POD_ASSIGNMENT_1..3` values: a pod is the specific team someone works on, which is what a
   Linear team represents. Ignore `TEAM` — it is a broad org grouping (`Engineering`) that maps
   to no single backlog — and do not infer a team from a surface.
2. Match each Workday pod against `list_teams`. Matches become the discovered choices, and a
   single match is the primary/recommended one. Offer several matches rather than picking
   between them — someone sitting on more than one pod is a reason to ask, not to guess.
3. Anything else — the worker lookup returns no row, the row has no pod assignments, or no
   Linear team matches any pod — leaves the discovered choice list empty. Linear cannot list the
   teams a person belongs to, so there is nothing to fall back to: say why nothing was
   discovered and have the user name the team.

Then present the discovered choices, if any, and wait for the user to select one or type a
different Linear team. Resolve typed names via `list_teams`; ask on ambiguity, retry on no
match. Never silently choose a team, including the primary option. Groom **one** confirmed
team.

---

### Step 2: Pull the queue

`list_issues` on the team with the `Idea` label, in `Triage` or `Backlog`. Include a passed
Idea URL even if the list query omitted it; stop if it is not an active `Idea`. Empty queue →
say so and stop.

---

### Step 3: Summarize the backlog

Present **before** deciding:

```text
## {team} Idea backlog

{N} ideas: {Triage count} in Triage, {Backlog count} in Backlog

| # | Idea | State | Brief readiness | Evidence | Related work |
|---|------|-------|-----------------|----------|--------------|
| 1 | {problem-framed title} | Triage | Ready / Needs info | Data / Links / Assertion only | {project or idea / None found} |
```

- **Brief readiness:** customer and hardship must be clear — do not silently fill gaps.
- **Evidence:** data or linked research vs unsupported assertion.
- **Related work:** search active Ideas and Amplified projects by customer problem; list only
  plausible overlap.
- Large backlog: pages of 20; continue through every page in Step 4 unless the user ends.

If a direct Idea URL was passed, still show counts and that idea's row.

---

### Step 4: Decide every idea

For each idea, present the brief, gaps, related work, and a **proposed** tier and project
type (links above). Proposals only — pod leads decide.

| Outcome       | Action                                                                                                        |
| ------------- | ------------------------------------------------------------------------------------------------------------- |
| **Accept**    | Run [`references/bootstrap.md`](references/bootstrap.md) with the Idea URL and team, then continue the queue. |
| **Need info** | Comment with the gap and @mention the submitter. Leave in `Triage`.                                           |
| **Not now**   | Comment with the reason. Keep in `Backlog`.                                                                   |
| **Close**     | Comment with the rationale and move to `Canceled`. Never close silently.                                      |

On bootstrap failure, leave the Idea unchanged, report, and ask whether to continue the queue.
If the user ends early, summarize decisions so far and how many ideas remain ungroomed.

---

### Step 5: Report

```text
Groomed 7 ideas for RETAILER:
  Accepted → Backlog projects: 3
  Need info: 2 — submitters @mentioned
  Not now: 1
  Closed: 1

Created:
  • Retailers can't tell which brands ship fast — Tier 2 · Feature — {project url}
  • Bulk-edit product tags — Tier 1 · Feature — {project url}
```

Include bootstrap failures and ungroomed leftovers.

---

## Error Handling

| Condition                     | Action                                                      |
| ----------------------------- | ----------------------------------------------------------- |
| Linear MCP unavailable        | Report and **STOP**                                         |
| No `Idea` label on the team   | Report; do not create the label                             |
| No `Triage` state on the team | Include `Backlog`-only Ideas; do not invent Triage          |
| Team ambiguous                | Show matches and ask                                        |
| No discovered teams           | Let the user type a Linear team                             |
| Queue empty                   | Say so and stop                                             |
| Project bootstrap fails       | Idea unchanged; continue the queue only if the user chooses |

## Invariants

- Walks through every active Idea and acts on each decision before moving to the next
- Accept immediately creates a `Backlog` project via bootstrap — no end-of-queue batch
- Suggests teams only from the user's Workday pod assignments, then waits for the user to
  confirm one or name another
- Does not file new ideas (`/idea`)
