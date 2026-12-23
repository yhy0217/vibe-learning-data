---
name: cg-bug-triage
description: >
  Engineer-assisted Brand Catalog Growth bug/CA triage. Process is tracker-agnostic;
  current adapter is Jira. Gather ticket + rotation context, recommend
  priority/assignee/`triaged`, and only apply tracker/Notion changes after
  explicit engineer approval via interactive option questions. Use when the user asks
  to triage CG bugs, walk Needs Triage / Pulse tickets, check priority, draft
  round-robin assignment, or apply an approved triage draft. Not full automation —
  engineer approves every write.
allowed-tools:
  - AskUserQuestion
metadata:
  product_area: AI_TOOLS
  id: 82faea3b-0fb3-4b10-b851-9891f44f605e
  version: 6
---

# CG Bug Triage (assist → approve → apply)

**Goal:** help an engineer triage — not automate triage end-to-end.

The agent researches and recommends. The **engineer decides** ticket set,
priorities, assignees, and what to skip. **No tracker or Notion writes** until
they explicitly approve.

Process truth lives in Notion (see [resources.md](resources.md)). Prefer those
docs over inventing process.

## Active tracker

Default: **`jira`**. Load [adapters/jira.md](adapters/jira.md) for concrete
URLs, queries, and MCP tool mappings.

**Extending later:** add `adapters/<name>.md` implementing the same ops below;
set the active tracker when CG migrates.

## Hard rules

1. **Engineer approval required** for any write. Approval must come via a
   structured question tool (Round C/D apply options) or an explicit apply choice —
   not assumed from chat alone. Still accept chat phrases (“approve”, “go”,
   “apply”, “try now”) as equivalent when no structured tool is available.
2. Follow CG Notion docs; if docs and intuition conflict, surface both and ask.
3. **Shared rotation** (BE+FE one queue) per pod practice — see Ticket assignment / Q&A.
4. **Never downgrade** priority without engineer OK (recommend ↓ only).
5. After P0/P1 assign, remind engineer to **notify** the assignee (Notion callout).
6. Engineer may hold tickets aside (“I’ll look into FD-…”) — leave those alone.

## Interactive walkthrough

At each **decision gate** below, ask interactively using **AskUserQuestion**
(Claude Code), **AskQuestion** (Cursor), or **request_user_input** (Codex). Do
**NOT** print options as plain text when a structured tool is available — **wait
for the user's selection** before proceeding.

**Tool selection (priority order):**

1. `AskUserQuestion` — Claude Code
2. `AskQuestion` — Cursor (Plan Mode; Agent Mode with supported models)
3. `request_user_input` — Codex (`collaboration_modes = true` in `config.toml`)
4. Numbered markdown options — fallback only when no structured tool is available

**Question rules:**

- **1–3 questions per round**; never front-load every gate in one batch
- **2–4 options** per question; lead with **(Recommended)** on the first option
- Each option includes a short trade-off description
- **Wait for answers** before the next research step or write
- Show research **tables first**, then ask at the gate — tables inform the options

For question shape and markdown fallback format, follow the portable pattern in
`plugins/sdd/skills/ask-user-question/SKILL.md` (inline — no SDD plugin install
required).

## Where tickets come from

Default when the engineer is doing pod triage: **Needs Triage** view (see active
adapter for board/filter IDs).

Also common:

| Source              | Agent role                                                                         |
| ------------------- | ---------------------------------------------------------------------------------- |
| Needs Triage view   | Load candidates; show list for engineer to confirm                                 |
| Needs Info view     | Only if engineer asks                                                              |
| Pulse Slack thread  | Summarize buckets; **engineer picks** which tickets (bugs vs pre-release vs epics) |
| Explicit issue keys | Use that list                                                                      |

If the primary triage view isn't readable via API, use the adapter's query
fallback and **say it's approximate** — engineer confirms the set (screenshot OK).

## Tracker adapter ops

Use these abstract operations in the main flow. The active adapter file maps each
op to concrete MCP calls.

| Op                  | Purpose                                                                        |
| ------------------- | ------------------------------------------------------------------------------ |
| `list_needs_triage` | Fetch unresolved CG bugs/CA awaiting triage                                    |
| `get_issue`         | Load fields + comments for one issue key                                       |
| `resolve_ownership` | Research page/API → ProductArea → owning pod (no writes)                       |
| `resolve_assignee`  | Map rotation email → tracker user ID                                           |
| `apply_triage`      | Set assignee, add `triaged` label (preserve others), optional priority change  |
| `apply_redirect`    | After approval: retag Product Area + pod, post redirect comment (no CG assign) |

## Assist flow

### 1. Orient with Notion

Open process docs (links in [resources.md](resources.md)):

- [Triaging Tickets](https://app.notion.com/p/03fa593d493d4dd5a6145a4ed93ae165) — overall steps
- [Issue Triage, Prioritization & SLAs](https://app.notion.com/p/8580a679a344469a8287aef3da4ef208) — priority
- [Definition of Ready](https://app.notion.com/p/422c36fd548b4e91810d97662e605f8b) — ready vs needs-info
- [Bug Assignment Rotation](https://app.notion.com/p/2882efb5c25a804383f9e612187e9b6b) + [Q&A](https://app.notion.com/p/2882efb5c25a8088afeae37ec98e29f8) — who gets what

### 2. List candidates → **Round A — Ticket set**

Run `list_needs_triage` (or equivalent for Pulse / explicit keys). Present the
candidate list (key, summary, source). Then **stop** — **Round A**:

Ask interactively using AskUserQuestion (Claude Code), AskQuestion (Cursor), or
request_user_input (Codex). Do NOT print as plain text — wait for user response.

```yaml
header: "Ticket set"
question: |
  Which tickets should we triage this session?
  {numbered list of candidates}
multiSelect: true
options:
  - label: "All listed (Recommended)"
    description: "Triage every candidate shown above"
  - label: "Select subset"
    description: "Reply with issue keys to include (e.g. FD-123, FD-456)"
  - label: "Add more keys"
    description: "Include listed tickets plus additional keys you provide"
  - label: "Skip triage this session"
    description: "Stop here; no ownership research or writes"
```

**WAIT** for the engineer's selection before §3. Do not run ownership research on
unconfirmed tickets.

### 3. Ownership gate (before priority / rotation)

For each Round A–confirmed ticket, run `get_issue` then `resolve_ownership`.

**Extract from ticket** (description, comments, attachments):

- Affected **page** / UI route / surface
- Root **API** endpoint(s) (path + method when known)

**Resolve ProductArea with evidence** (see [resources.md](resources.md) ownership sources):

| Surface          | Lookup path                                                                                                                                                                                                                                   |
| ---------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Backend API      | Handler → `@TagProductArea` → enum in `product_area.proto` → `(pod)` → Jira pod name (see below)                                                                                                                                              |
| Frontend page    | Route/component → `faire blame <file> --why` / `.productarea.yml` → ProductArea enum name → `(pod)` in backend `product_area.proto` (offline fallback: generated `packages/web-api/types-observability-api/src/faire/logging/ProductArea.ts`) |
| Code unavailable | [who-owns-what](https://dev.faire.team/tools/who-owns-what) + ticket Product Area / pod fields; mark confidence **low** and ask engineer                                                                                                      |

**Jira `pod[dropdown]` name** (`pod.proto` `(jiraNameOverride)` exists on only 6 of
220 pods; CG has none — it uses `(linearNameOverride) = "Catalog Growth"` instead):
use `jiraNameOverride` when present; otherwise title-case the pod enum with
`FAIRE_POD_` stripped (per `Pod.friendlyName` in
`build-logic/faire-product-areas/.../product_area/Pod.kt`). Example:
`FAIRE_POD_BRAND_CATALOG_GROWTH` → `"Brand Catalog Growth"`.

**Classify:**

- **CG-owned** — pod is Brand Catalog Growth / `FAIRE_POD_BRAND_CATALOG_GROWTH` → continue to §4
- **Not CG** — do **not** deep-triage for CG rotation; draft redirect package (§4b) instead

Present the **ownership table** (see §5), then **Round B — Ownership**:

**Non-CG or low-confidence tickets** — ask per ticket or batched (≤3 questions
per round). Example options per ticket:

```yaml
header: "Ownership"
question: |
  {Ticket key}: resolved pod = {pod} (confidence: {low|medium|high})
options:
  - label: "Redirect to {recommended pod} (Recommended)"
    description: "Include in redirect draft; no CG rotation"
  - label: "Keep as CG"
    description: "Continue CG triage despite ownership signal"
  - label: "Hold aside"
    description: "Skip this session; engineer will revisit"
  - label: "Skip"
    description: "Drop from this session entirely"
```

**Clear CG-owned tickets** — batch-confirm when practical:

```yaml
header: "CG confirm"
question: |
  Continue CG triage for: {comma-separated keys}?
multiSelect: true
options:
  - label: "All listed CG tickets (Recommended)"
    description: "Proceed to priority/rotation research for all"
  - label: "Drop some"
    description: "Reply with keys to exclude from CG triage"
```

**WAIT** before priority/rotation research on the CG set and before building
redirect packages that will be applied later.

### 4. Research tickets (CG-owned only)

For Round B–confirmed CG-owned tickets only, recommend:

- Priority (cite SLA matrix / ZD / HVHP cues — see [resources.md](resources.md))
- Ready vs `needs-information`
- Round-robin assignees from rotation (**Next up**, then wrap; shared queue)

### 4b. Draft redirect (not CG)

Present for engineer approval — no writes:

- Ticket key
- Page + root API found
- Resolved ProductArea + target pod (confidence + evidence)
- Proposed Jira changes: Product Area field, `pod[dropdown]`, optional labels
- Proposed comment body (why not CG, page/API, recommended owner)

### 5. Draft for engineer

Table only — no writes.

**Ownership (all tickets):**

| # | Ticket | Page / API | ProductArea | Pod | Ownership | Confidence | Evidence |

**CG triage (CG-owned only):**

| # | Ticket | Current pri | Suggested pri | Suggested assignee | Notes |

Call out skips, needs-info, P0/P1 notify, proposed Notion **Next up** (CG path only).

Then **Round C — Draft approval**. Separate or combined questions (≤3 per round):

**CG triage draft** (when CG-owned tickets remain):

```yaml
header: "CG draft"
question: |
  Approve CG triage draft for {keys}?
options:
  - label: "Apply as drafted (Recommended)"
    description: "Use suggested priority, assignee, and triaged label"
  - label: "Edit first"
    description: "Reply with per-ticket edits before any writes"
  - label: "Skip CG applies"
    description: "No CG tracker or Notion changes this session"
```

**Redirect draft** (when non-CG redirects remain):

```yaml
header: "Redirect"
question: |
  Approve redirect draft for {keys}?
options:
  - label: "Apply redirects as drafted (Recommended)"
    description: "Product Area, pod field, and comment as shown"
  - label: "Edit comment/fields first"
    description: "Reply with edits to comment body or field values"
  - label: "Skip redirects"
    description: "Leave redirect tickets untouched"
```

**WAIT** — no writes until an affirmative apply choice (Round C or explicit chat
approval when no tool is available). Engineer may still reply with free-form
edits (drop tickets, reassign, change pri) in lieu of or after selecting "Edit
first".

### 6. Apply only after approve → **Round D — Final apply confirm**

When Round C (or equivalent chat approval) confirms applies, **stop once more**
before any MCP write — **Round D**:

Ask interactively using AskUserQuestion (Claude Code), AskQuestion (Cursor), or
request_user_input (Codex). Do NOT print as plain text — wait for user response.

```yaml
header: "Apply now"
question: |
  Ready to write approved changes to Jira/Notion?
options:
  - label: "Apply approved writes now (Recommended)"
    description: "Run apply_triage, apply_redirect, and Notion Next up as approved"
  - label: "Cancel"
    description: "Abort all writes; drafts remain for a later session"
```

Only after **Round D** affirmative choice, execute writes:

**CG-owned (approved):**

1. `resolve_assignee` for each approved assignee email
2. `apply_triage` per approved ticket (assignee + `triaged`; priority only if approved)
3. Notion: advance **Next up**
4. Verify and summarize

**Redirect (approved, not CG):**

1. `apply_redirect` per approved ticket (Product Area + `pod[dropdown]` + comment)
2. Do **not** assign CG rotation or advance Notion **Next up**
3. Verify and summarize

Leave unapproved tickets untouched.

## Tools

- **Notion + Slack** MCPs — always available for process docs, rotation, Pulse
- **Tracker MCPs** — from the active adapter file (e.g. Atlassian for Jira)
- **Structured questions** — AskUserQuestion / AskQuestion / request_user_input per Interactive walkthrough
- Re-auth the tracker MCP if stuck before claiming apply failed

## Resources

Full catalog: [resources.md](resources.md) (Notion docs, rotation SQL, Pulse/Mode, priority cheat sheet).
Tracker specifics: [adapters/jira.md](adapters/jira.md).

## Out of scope

- Silent auto-triage / auto-assign without engineer approval
- Auto-RCA or code fixes
- Epic/pre-release Pulse hygiene unless the engineer explicitly includes those tickets
