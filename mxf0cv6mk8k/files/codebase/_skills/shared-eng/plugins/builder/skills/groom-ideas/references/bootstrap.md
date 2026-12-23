# Project bootstrap (reference for `/groom-ideas`)

Called on **Accept** during `/groom-ideas`. Not a standalone skill — `/idea` never runs it.

Creates a `Backlog` Amplified project from the accepted Idea: confirm tier, type, and Project
DRI; write `spec-meta`; link the Idea as a project resource; close the Idea. Does not fill
checkpoint issues. **Linear is the only store** — no `.specs/` or local artifacts.

**Read first:** `../../amplified-os/references/tiers.md`,
`../../amplified-os/references/project-types.md`,
`../../amplified-os/references/people-and-ownership.md`,
`../../snowflake-mcp/SKILL.md` (when naming a person),
`../../linear-mcp/references/amplified-projects.md` (labels + Autobot).

**Requires** the Idea just Accepted in this walkthrough (still `Triage` or `Backlog` until
Step 12). Do not bootstrap from `/idea`, free-form text, or an Idea that was not Accepted here.

## Inputs from `/groom-ideas`

| Flag                    | Effect                                                                                                                       |
| ----------------------- | ---------------------------------------------------------------------------------------------------------------------------- |
| `--name <kebab>`        | Title override                                                                                                               |
| `--owner <email>`       | Project DRI override (else confirm in Step 5)                                                                                |
| `--tier <1\|2\|3>`      | Skip the tier question when already confirmed this turn                                                                      |
| `--project-type <name>` | Skip the type question when already confirmed; names in [`project-types.md`](../../amplified-os/references/project-types.md) |
| `--edd`                 | Mark an engineering design doc as required                                                                                   |
| `--learning-xp`         | Mark as a Learning XP fast track                                                                                             |
| `--yes`                 | Skip the confirmation dialog (Step 6)                                                                                        |

## Execution Flow

1. Get description
2. Improve description
3. Confirm tier and project type
4. Decide whether an EDD is required
5. Generate title + get owner
6. Confirm with user
7. Dedupe (`../../idea/references/dedupe.md`)
8. Generate spec-meta (script)
9. Link Slack channel (into spec-meta)
10. Create Linear project + checkpoint issues
11. Save spec-meta on the project
12. Close the source Idea
13. Report

---

### Step 1: Get Description

Fetch the Idea. Pull customer problem, why now, hypothesis, supporting evidence, and routing.
Scan for a Slack channel URL (`*.slack.com/archives/{channel_id}`) for Step 9.

Missing or non-Idea → stop and return to `/groom-ideas`.

---

### Step 2: Improve Description

If already clear, skip. If improvable, present a comparison (ask-user-question pattern):

```yaml
question: |
  I can improve the description for clarity. Which version do you prefer?

  **Original:**
  {user's original description}

  **Improved:**
  {improved version}
header: "Description"
options:
  - label: "Use improved version"
    description: "Use the clearer, more specific description"
  - label: "Keep original"
    description: "Use my original wording as-is"
  - label: "Edit manually"
    description: "I'll provide a different description"
```

Guidelines: more specific and actionable, fix grammar, add context if vague, 1–2 sentences,
preserve intent.

---

### Step 3: Confirm Tier and Project Type

Propose a tier ([`tiers.md`](../../amplified-os/references/tiers.md)) and project type
([`project-types.md`](../../amplified-os/references/project-types.md)) with reasoning. Confirm
both (ask-user-question). Never assign silently.

`--tier` / `--project-type` → treat as confirmed and skip that question. Missing either after
this step → return to `/groom-ideas`.

---

### Step 4: Engineering Design Doc

EDD is a **technical-risk** call, separate from tier. Propose one for a new service/module
boundary, data model change or migration, cross-service contract, new external dependency, or
security/privacy surface.

**If `--edd` was passed, set it and skip.** Otherwise ask:

```yaml
question: |
  Does this need an engineering design doc?

  {One sentence on why — e.g. "It adds a new table and changes the order write path."
   or "It's a contained change to one component with no new contracts."}

  This is a technical-risk call, not a tier call — a Tier 1 project can need an EDD, and a
  Tier 3 project might not.
header: "Design doc"
options:
  - label: "{Yes / No, per the recommendation above} (Recommended)"
  - label: "{the other option}"
  - label: "Decide at kickoff"
    description: "Leave it open; the tech lead calls it during Project Alignment"
```

"Decide at kickoff" → `edd_required: false` for now; note in the summary that Project Alignment
should resolve it.

---

### Step 5: Generate Title + Get Owner

**Title:** if `--name` was provided, validate kebab-case and offer to fix if needed. Otherwise
extract 2–4 key words and kebab-case them (lowercase, hyphens, action-noun where possible, no
special characters, 50-char max).

- `"Revamp brand onboarding to increase completion"` → `revamp-brand-onboarding`
- `"Add guest checkout feature"` → `guest-checkout`

**Owner:** use `--owner` when provided. Otherwise `get_user("me")` → `email`, then confirm
the Project DRI with the pod leads (ask outright if Linear has no email). That email is the
Linear project `lead` for Tier 1/2. Resolve via Snowflake worker lookup
(`../../snowflake-mcp/SKILL.md`) on **first and last name** (email is masked) — probe first,
**STOP** with its recovery message if absent — to confirm they are active and record team/pods.
For Tier 3, the Project DRI is the owning pod's **PM**: take the pod from that lookup, read
`Product` from the Notion Pod Roster
(`../../amplified-os/references/people-and-ownership.md`), and confirm before Step 6.

---

### Step 6: Confirm with User

**If `--yes`:** print details and go to Step 7.

**Otherwise:**

```text
I'll create a new Amplified project with these details:

**Title:** {generated-title}
**Description:** {description}
**Spec id:** {YYYYMMDD}-{generated-title}
**Owner:** {email}
**Tier:** {Tier N — Name}
**Project type:** {agreed type}
**Engineering design doc:** {Required | Not required}
{**Learning XP:** yes — commits to rollback + a Solution pass before permanent launch}

Ready to proceed?
```

- **Confirmed** → Step 7.
- **Change requested** → apply (including tier/type) and re-present.
- **Cancelled** → exit: _"Project creation cancelled. The Idea is unchanged."_

---

### Step 7: Dedupe

**Read** and execute [`dedupe.md`](../../idea/references/dedupe.md). Stop if the user chooses
reuse, comment, or cancel; otherwise continue.

---

### Step 8: Generate spec-meta

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/spec_init.py \
  --name "{short-name}" \
  --description "{full description}" \
  --owner "{email}" \
  --tier {1|2|3} \
  [--edd] [--learning-xp] \
  --json
```

Parse `spec_meta`. Validate `version` is `"2.0"`, `tier` is 1–3, `spec.name` /
`spec.description` are set, and `linear` is present (project filled in Step 10). Hold until
Step 11. Shape: `../../linear-mcp/references/amplified-projects.md`.

---

### Step 9: Link Slack Channel

**Fast path — URL found in Step 1:** extract ID, resolve name, confirm (_"Found Slack channel
**#{name}** — linking it."_), write `slack_channel: { id, name }` into in-memory spec-meta.

**Otherwise:** ask _"What's the Slack channel for this work? (e.g. `#f-my-project`) — or type
'skip'."_ Parse and write, or leave `null`.

Never blocks.

---

### Step 10: Create Linear Project + Checkpoint Issues

**Linear MCP** — probe per `../../linear-mcp/references/patterns.md`. Unavailable → **STOP**.

Skip create if re-running and the user points at an existing project with `spec-meta` already
populated.

1. **Resolve team** — ask with `list_teams` when unknown.
2. **Re-check exact name** — `list_projects` on team, match `spec.name`. Exact match → confirm
   reuse; do not create a second project.
3. **Create** with `save_project`: `name`, `addTeams`, `lead` (Tier 1/2: owner from Step 5;
   Tier 3: owning pod PM), `description`, `state: "Backlog"`, labels per
   [`amplified-projects.md`](../../linear-mcp/references/amplified-projects.md) (tier + type +
   `Amplified`, prefer IDs), and
   `links: [{ url: "{idea url}", title: "Source Idea" }]`.
4. **Poll** for checkpoint issues. **Never hand-create** them.
5. **Merge** `linear.team`, `linear.project`, and `linear.checkpoints` into spec-meta.
6. **Correct DRI** on checkpoint issues if Autobot stamped someone else (`save_issue`
   `assignee`). Do **not** fill reviewer slots.

On reuse, append the Idea `links` entry if missing.

**Do not** fill Project Alignment or move any checkpoint to `In Review`.

---

### Step 11: Save spec-meta document

`save_document` on the project, title **`spec-meta`**, content = JSON from Step 8 (updated in
Steps 9–10). Update in place on re-run. Mechanics:
`../../linear-mcp/references/amplified-projects.md`.

---

### Step 12: Close the Source Idea

Only after project + `spec-meta` succeed:

1. Comment with tier, type, reasoning, DRI, and project URL.
2. Move the Idea to `Done`.

---

### Step 13: Report

```text
✅ Amplified project bootstrapped
🔗 Linear project: {url}
📄 spec-meta: {document url}
🏷️  Tier {N} · {Project type}
📍 Backlog
📎 Source Idea: {idea url} (closed, linked as project resource)

Checkpoint issues:
  kickoff    → {id} {title}
  …
```

---

## Error Handling

| Condition                 | Message                                                 | Recovery                               |
| ------------------------- | ------------------------------------------------------- | -------------------------------------- |
| User cancelled            | "Project creation cancelled."                           | Idea unchanged                         |
| Project already exists    | "A Linear project with this name already exists."       | Reuse or pick a different name         |
| Invalid name              | "Could not generate a valid spec name."                 | Clearer description, or use `--name`   |
| Script failed             | "Failed to generate spec-meta. Details: {error}"        | Retry                                  |
| Linear MCP unavailable    | Hard stop per linear-mcp patterns                       | Connect MCP and retry                  |
| Snowflake MCP unavailable | Hard stop per `../../snowflake-mcp/SKILL.md`            | Authenticate via `/mcp`, retry         |
| Problem definition vague  | "The problem isn't defined clearly enough to kick off." | Return to `/groom-ideas` for Need info |
