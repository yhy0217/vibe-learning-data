---
name: idea
description: >-
  Submit an idea to the correct Linear team's Idea backlog. Captures a short problem brief,
  checks for duplicates, and researches ownership via Surface Inventory / Pod Roster before
  filing one unassigned, untiered Type:Idea issue. Use when someone says "I have an idea",
  "/idea", "file this idea", "submit an idea", "where should this idea go", or "should I own
  this or send it to another team". Never creates a Linear project; use /groom-ideas to
  summarize the backlog, choose ideas, and create projects (tier and type confirmed then).
allowed-tools:
  - Read
  - AskUserQuestion
  - mcp__linear__list_teams
  - mcp__linear__list_projects
  - mcp__linear__list_issues
  - mcp__linear__list_issue_labels
  - mcp__linear__list_issue_statuses
  - mcp__linear__save_issue
  - mcp__linear__save_comment
  - mcp__linear__get_user
  - mcp__notion__notion-fetch
  - mcp__notion__notion-search
  - mcp__snowflake-oauth__sql_exec_tool
metadata:
  product_area: AI_PLATFORM
  id: acbfde8a-9a63-4824-8695-1eac6a92fa56
  version: 9
---

# Idea Skill

Captures a short idea brief, researches which pod owns the customer problem, explains the
recommendation, and files a `Type: Idea` Linear issue on that team's backlog.

**This skill only submits ideas. It never creates or bootstraps a Linear project**, even when
the submitter owns the surface, supplies a tier, asks to "start a project", or provides an
existing Idea URL. Project creation happens only on Accept during `/groom-ideas`.

**Linear is the only store.** Do not create `.specs/` or local artifact files.

**Read first:**

- `../amplified-os/references/people-and-ownership.md` — source order for people lookups
- `../snowflake-mcp/SKILL.md` — MCP probe + Workday worker lookup (submitter → team / pods)
- `../amplified-os/references/linear-conventions.md` — Idea label / issue statuses
- Follow the `ask-user-question` skill pattern for every user choice
- `references/dedupe.md` — before creating an Idea (shared with `/groom-ideas`)

**Upstream OS:** [Amplified Product Development
OS](https://app.notion.com/p/faire/Amplified-Product-Development-OS-3812efb5c25a81bcb373f9e80afe6142)
§ Idea submission. Ideas belong with the pod that owns the customer problem, not the pod
that thought of them. Amplified is not a license to build wherever you want.

## Usage

Invoked by the `/idea` command.

**Input:** Feature / idea description (natural language); optional, and prompted for when
missing.

```bash
/idea "Retailers can't tell which brands ship fast"
/idea "Add a brand nudge to the discovery feed"
```

If the user asks `/idea` to start or bootstrap a project, explain that ideas first enter the
backlog, file the Idea through this flow, and point them to `/groom-ideas`. Do not accept
bootstrap flags or dispatch another skill.

---

## Execution Flow

1. Capture the idea brief
2. Resolve the submitter (name → pod)
3. Research owning pod / surface
4. Explain routing recommendation
5. Confirm the target team
6. File the Idea issue

---

### Step 1: Capture the idea brief

An idea brief is deliberately short. Ask for what is missing in one round; accept "I don't
know" for everything except the customer problem.

- **Customer problem** — who is affected and what is hard today. **Required.**
- **Why now** — what makes this worth doing at this moment.
- **Hypothesis** — what you believe will change if it is solved (optional).
- **Supporting evidence** — data, tickets, research, Slack thread (optional).
- **Surfaces / product area** — if the user names one, keep it for Step 3.

If the user gave a rich description up front, extract it, show what you extracted, and ask
only about genuine gaps. Do **not** ask for a tier; pod leads assign it when creating a
project during `/groom-ideas`.

**Reframe solutions as problems.** If the title is a solution (`"Add a shipping-speed
badge"`), reflect it back as a problem (`"Retailers can't tell which brands ship fast"`)
and confirm before continuing.

---

### Step 2: Resolve the submitter

Call `mcp__linear__get_user` with `"me"` and use the returned `name` — the Linear account is
the identity of record.

No name on the Linear user → derive first and last name from the `email` local part per
`../snowflake-mcp/SKILL.md`, or ask for the submitter's full name.

**Snowflake MCP** — probe per `../snowflake-mcp/SKILL.md`. Unavailable → **STOP** and print
that skill's recovery message; the submitter's team comes from Workday, not from a guess.

Then run the worker lookup from `../snowflake-mcp/SKILL.md` on the submitter's **first and last
name** — email is masked in the Workday table and never matches — and store from the returned
row:

- `submitter_team` — `TEAM`
- `submitter_pods` — the non-empty `POD_ASSIGNMENT_1..3` values (may be more than one —
  common for Design)
- `submitter_pillar` — context for routing

Zero rows → retry on the last name alone, then ask for their name as it appears in Workday, then
which pod they sit on if it still does not resolve. Several rows → ask which person they are.
Never guess: Linear team membership is **not** pod membership.

Confirm each pod name against the Notion Pod Roster (`people-and-ownership.md`) so Step 3 can
match it to a surface owner; ask when a Workday pod has no roster match.

---

### Step 3: Research owning pod / surface

Goal: name the pod that owns the **customer problem**, using the Surface Ownership Map —
not the pod that invented the idea.

1. Infer candidate **surfaces** or JTBD domains from the brief (search keywords, product
   nouns, flows). Prefer surfaces the user named.
2. Fetch / search Notion per `people-and-ownership.md`:
   - Surface Ownership Map page `3532efb5c25a8155991ac2c489ce36df`
   - Surface Inventory `collection://7825985c-98f5-4a38-8433-476fcabcfaf7`
3. For each plausible surface, record: owning pod, ownership Status (Clean / Contested /
   Fragile / Orphaned), and any Contested notes.
4. Map owning pod → likely Linear team via `list_teams` (name match; ask on ambiguity).
   Known alias: `Ads Growth` (Ownership Map) → `Advertiser Growth` (Pod Roster).

**Routing outcomes to compute:**

| Outcome                  | When                                                                                 |
| ------------------------ | ------------------------------------------------------------------------------------ |
| **Ownable by submitter** | Owning pod ∈ `submitter_pods` (or Contested but submitter's pod is a named owner)    |
| **Route to another pod** | Clear owning pod outside `submitter_pods`                                            |
| **Ambiguous — ask**      | No surface match, Contested without confirmation, or multiple pods equally plausible |

Do **not** invent an owner. Ambiguous → say so and ask; escalate framing: "If disputed, the
owning pod's PM decides" (OS decision-rights table).

---

### Step 4: Explain the recommendation

Present a short, evidence-backed recommendation — then stop for the decision in Step 5.

```text
## Routing recommendation

**Idea:** {problem statement}
**Your pod:** {submitter_pods}
**Owning pod (recommended):** {pod} — via surface "{surface}" ({status})
{One sentence on why — e.g. "Discovery feed / brand merchandising maps to Retailer Discovery."}

**Recommendation:** File this on {pod}'s Idea backlog for pod-lead grooming.

{If Contested / Fragile / Orphaned: one sentence on the implication.}
```

Keep it to that — no tier speculation, no prioritization advice.

---

### Step 5: Confirm the target team

Follow the ask-user-question pattern. Lead with the recommended option.

```yaml
question: |
  This looks like it belongs on **{owning pod}**'s Idea backlog.

  {One sentence restating the surface evidence.}
header: "File idea?"
options:
  - label: "File on {owning pod}'s backlog (Recommended)"
    description: "Their pod leads will groom; Accept creates the project"
  - label: "Pick a different owning team"
    description: "I'll choose where to file"
  - label: "Cancel"
```

**When ambiguous:**

```yaml
question: |
  I couldn't confidently map this to one owning pod.
  {What I checked / what was Contested or missing.}
header: "Owning pod?"
options:
  - label: "{candidate A}"
  - label: "{candidate B}"
  - label: "Cancel"
```

If the user picks "different team", ask which Linear team / pod, then continue to Step 6.

---

### Step 6: File as a Type: Idea issue

Keep filing cheap — short brief, problem-framed title, no tier.

1. **Dedupe** — execute the Idea-filing path in
   [`references/dedupe.md`](references/dedupe.md) before `save_issue`.
2. **`save_issue`:**
   - `team` — owning pod's Linear team from Step 3/5
   - `title` — customer problem, not a solution
   - `description` — brief format below
   - `labels: ["Idea"]`
   - `state` — `Triage` if the team has it, else `Backlog`
   - `assignee` — leave unset
3. Confirm:

```text
💡 Idea filed on {team}: {url}

Routed because: {one-line ownership reason}
Tier is assigned when that pod's leads create a project during `/groom-ideas`.
Run /groom-ideas when the pod is ready to review its backlog and create projects.
```

**Brief format:**

```markdown
### Customer problem

{who is affected, what is hard today}

### Why now

{what makes this worth doing at this moment}

### Hypothesis

{what changes if we solve it — or "none yet"}

### Supporting evidence

{data, tickets, research, links — or "none yet"}

### Routing

Owning pod: {pod} (surface: {surface}, status: {status})
Submitted by {submitter name}. Tier is assigned when the pod creates a project.
```

## Error Handling

| Condition                      | Action                                                                 |
| ------------------------------ | ---------------------------------------------------------------------- |
| No customer problem            | Ask once; refuse to route without it                                   |
| Linear MCP unavailable         | **STOP** — backlog and projects live in Linear                         |
| Snowflake MCP unavailable      | **STOP** — print the message from `../snowflake-mcp/SKILL.md`          |
| Submitter not in Workday data  | Retry on last name alone, then ask for their Workday name and pod      |
| Notion MCP unavailable         | Say ownership research is blocked; ask the user to name the owning pod |
| No `Idea` label on target team | Report it; ask whether to file unlabeled — do not create the label     |
| No `Triage` state              | Fall back to `Backlog` silently                                        |
| User cancelled                 | Exit: "Idea submission cancelled."                                     |
| Contested ownership unresolved | Ask; do not silently pick a side                                       |

---

## Success Criteria

- [ ] Captures a short brief; only the customer problem is required
- [ ] Probes the Snowflake MCP before Step 2 and stops with the recovery message when absent
- [ ] Resolves submitter team / pods from the Workday worker lookup (not Linear team
      membership, not Notion search)
- [ ] Researches owning pod via Surface Inventory / Ownership Map and cites the signal
- [ ] Explains the recommendation before acting
- [ ] User confirms the target backlog before filing
- [ ] Runs `references/dedupe.md` before creating an Idea
- [ ] Filing uses `Type: Idea`, unassigned, untiered, problem-framed title
- [ ] Never creates a project, applies a tier, or accepts a project-bootstrap shortcut
- [ ] Directs project-start requests to Idea filing followed by `/groom-ideas`
- [ ] Does not create `.specs/` or local files
