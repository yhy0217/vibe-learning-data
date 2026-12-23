---
name: recommend-ticket-assignee
description: >
  Recommend the best-fit engineer for a Linear ticket or issue using the Product
  Area mapping, the owning pod's Snowflake roster, and a vacation/OOO check.
  Use whenever someone asks who should own a ticket, who to assign a Linear
  issue to, who is the right engineer for a bug or customer-assistance ticket,
  how to pick an assignee, who owns this product area, or wants an assignment
  recommendation for unassigned Brand (or other team) tickets. Trigger on
  "who should this go to", "recommend an owner", "find an assignee", "who on
  the pod should take this", "route this ticket", and similar phrasing even
  when they do not say "assignee". Do not use for PR reviewer suggestions
  (suggest-reviewers) or experiment-assignment debugging.
metadata:
  product_area: AI_TOOLS
  id: 351620eb-ac94-4f31-b8fe-a6a4e9f18543
  version: 1
---

# Recommend a ticket assignee

Pick the engineer who should own a Linear issue **in principle**: product-area
fit, then vacation. Never use workload or sprint capacity. Default output is a
recommendation in chat. This skill does not score priority and does not post to
Slack.

## Read-only contract

Do not modify Linear, Notion, or Calendar.

- Do not assign the ticket, change team/project/status/priority/labels/SLA, set
  `duplicateOf`, add comments, or create/edit/archive issues, documents, or
  projects.
- Never call `save_issue`, `save_comment`, `save_document`, `save_project`, or
  any other mutating Linear tool — even if the mapping looks obviously wrong or
  the user says "just assign it". Tell them to apply the recommendation in
  Linear themselves.
- Allowed Linear tools: `get_document`, `list_teams`, `list_issues`,
  `get_issue`, `list_comments`, `list_issue_labels`, `list_issue_statuses`,
  `list_users`.
- Notion and Calendar, if used, are read-only. Do not DM anyone.

## Inputs

Need a Linear issue identifier (`BRAND-123`, UUID, or issue URL). If the user
did not provide one, ask once. This skill is Linear-native; a Jira key is out
of scope.

Optional: several issue ids (run the same pipeline per ticket, up to 4 in
parallel, and spread owners). Optional batch discovery is at the end of this
file.

Read [`references/product-area-mapping.md`](references/product-area-mapping.md),
[`references/roster-and-availability.md`](references/roster-and-availability.md),
and [`references/recommendation-output.md`](references/recommendation-output.md)
as you hit those steps.

## Step 0 — Load the Product Area mapping

`get_document` id `product-area-mappings-1f78528f78e4`. Pipe the markdown
through:

```bash
python3 "${CLAUDE_SKILL_DIR}/scripts/parse_product_area_mapping.py" mapping.md
```

Hold `lookups` and `validProductAreas` in memory. If `stale` is true, stop and
say the mapping is unavailable — do not invent teams.

## Step 1 — Load the issue

In parallel:

- `get_issue` with `includeRelations: true`
- `list_comments` with `issueId`

Read the title, description, labels, team, project, assignee, platform labels
(`ios`, `Android`, `web`), `triageIntel`, relations, and every comment
(including SamurAI / Faire Chatbot triage or RCA). Do not recommend from the
title alone.

## Step 2 — Resolve Product Area and owning team

Follow the resolution order in `references/product-area-mapping.md`.

When no area resolves, infer from title, description, comments, labels, team,
project, and `triageIntel` against the **closed** `validProductAreas` list
(enum + label + pod + pillar). Return strictly:

- `productArea`: one enum from that list, or `UNKNOWN`
- `confidence`: `high` | `medium` | `low`
- `rationale`: one or two sentences citing the signals used
- `alternates`: up to 2 runner-up enums

Never invent an area. Prefer `UNKNOWN` over a guess when signals are thin or
conflicting. High or medium confidence may be used for routing and must be
labelled `(inferred, <confidence>)` everywhere. Low confidence or `UNKNOWN` →
**Needs Routing** (still show the top candidate).

Look up the resolved or inferred area. Routable → that row's `linear_team` /
`pod_enum` / `pillar` / `slack_channel`. Otherwise **Needs Routing**. If the
mapped team is not the issue's current team, recommend a team move in text
only.

## Step 3 — Roster, vacation, and pick

For the mapped pod, follow `references/roster-and-availability.md` (Snowflake
pod discovery, active engineers, optional pillar mobile query, OOO window).

Then rank with `references/recommendation-output.md`. Record a one-line
rationale (which rule fired). Carry `(inferred)` on the product area when it
applies.

## Step 4 — Report

Use the template in `references/recommendation-output.md`. Markdown-link the
issue identifier. State clearly that nothing was assigned in Linear.

## Batch discovery (only if asked)

If the user wants unassigned Brand (or another team's) Bug / Customer
Assistance tickets:

1. `list_teams` to confirm the team name/id; `list_issue_statuses` so
   exclusions match real names.
2. `list_issue_labels` (page until exhausted). Type group: `Bug` and
   `Customer Assistance` (parent `Type`). Product Area group:
   `<Name> (Product Area)`.
3. `list_issues` with `assignee: null`, `includeArchived: false`, `limit: 50`,
   `orderBy: createdAt`; page until complete.
4. Keep tickets that carry Type `Bug` or `Customer Assistance`. Ignore Task.
   Do not treat `classification:bug` as the Type label.
5. Drop status Duplicate, Done, Canceled/Cancelled, In Progress, and anything
   whose `statusType` is `completed`, `canceled`, or `duplicate`. Every other
   status stays in scope. Do not filter on priority.
6. Run Steps 1–4 per remaining ticket. Spread recommendations. If none remain,
   stop — do not invent work.

## Degradation

| Missing piece        | What to do                                                           |
| -------------------- | -------------------------------------------------------------------- |
| Mapping stale/empty  | Stop. Do not guess teams.                                            |
| Linear issue fetch   | Stop for that ticket.                                                |
| Product area unknown | Needs Routing; show inference candidate if any.                      |
| Snowflake roster     | Recommend the owning **team**, not a person; say roster unavailable. |
| Calendar unavailable | Recommend the engineer; flag availability unverified.                |
