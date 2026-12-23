---
name: spec-linear-sync
description: >-
  Thin sync of SDD planning docs (PRD/FRD/EDD) into a Linear project with sequential
  Draft/Approve gates — creates a Linear project + Planning milestone, then for each doc on
  the initiative path creates a "Draft {DOC}" parent issue + linked project document and an
  "Approve {DOC}" subtask, stopping after each doc until the gate is marked Done. Use when
  users say "sync planning to Linear", "set up Linear planning gates", "create the Linear
  project for this spec", or want to start the pre-execution planning flow for a product or
  technical initiative. Does NOT publish the code-task DAG — see /spec-apply for that.
allowed-tools:
  - Read
  - Write
  - Glob
  - Bash(ls:*)
  - Bash(mkdir:*)
  - AskUserQuestion
  - mcp__linear__list_teams
  - mcp__linear__get_project
  - mcp__linear__list_projects
  - mcp__linear__save_project
  - mcp__linear__list_milestones
  - mcp__linear__save_milestone
  - mcp__linear__save_issue
  - mcp__linear__save_document
  - mcp__linear__list_documents
  - mcp__linear__get_issue
  - mcp__linear__list_issues
metadata:
  product_area: AI_PLATFORM
  id: 2a66621d-d4ea-4b90-a233-7082e0fd8e22
  version: 4
---

# Spec Linear Sync Skill

**Purpose:** Thin sync of the SDD pre-execution planning flow into Linear — a Linear
**project**, a **Planning** milestone, and per-doc `Draft {DOC}` / `Approve {DOC}` gate
issues, one doc at a time. This is the **planning** flow only.

**Canonical spec:** [`analysis/sdd-planning-gates.md`](https://github.com/Faire/project-docs/blob/ramchaik/docs/ipb-sdd-planning-gates/projects/vs-integrated-product-builder/analysis/sdd-planning-gates.md)
— this doc lands on `main` when project-docs PR [#419](https://github.com/Faire/project-docs/pull/419)
merges; until then the link above points at the PR's branch. This skill implements its
"Linear Planning milestone (primary)" section exactly. Do not diverge from that algorithm
without updating both places.

**Invocation:** `/spec-linear-sync`

**Before any Linear MCP write below:** Read `../linear-mcp/SKILL.md` — the shared reference for
the MCP-availability probe, resolve/create idempotency, `labels` replace semantics, and
`parentId` vs `blocks`/`blockedBy`. This skill layers its own gate algorithm on top of those
mechanics; it does not restate them.

---

## Non-goals (do not implement)

- **No code-task DAG publish.** This skill never reads or publishes `tasks.md`, never
  creates `task:code` issues, and never creates `blocks` relations between issues.
- **No Linear label creation.** Labels (including the `task:*` taxonomy) are pre-seeded
  per-team and resolved by name only — see `resolveOrcaTaskTypeLabels` in
  `frontend/packages/autobots/autobots-shared/src/autobots/bots/LinearApi/orca/`. This
  skill's issues are either unlabeled or carry non-dispatch labels the user explicitly asks
  for — **never** `task:code`, and never a newly-created label. Never call a label-creation
  tool.
- **No full SDD→Linear publisher.** No IPB markers, no `spec.json` Linear-ID map, no Autobots
  scheduler interaction. That is the separate (larger, currently-optional per the locked
  plan) publisher effort — see `plan.md` Phase 2, tasks 10–17.
- **No Notion registry writes.** If the team uses the
  [SDD Spec registry](https://app.notion.com/p/faire/SDD-Spec-registry-39c2efb5c25a80e88b6be1a1a30a2c73)
  fallback, this skill only reminds the user to paste the Linear project URL in at the end —
  it never creates or edits Notion pages itself.

---

## Step 0: Verify Linear MCP

Run the probe in `../linear-mcp/SKILL.md`'s `references/patterns.md` (`mcp__linear__list_teams`
with no filters). If it fails, report this skill-specific stop message and **STOP**:

```text
Linear MCP is not available (cannot read teams). Per plan.md Phase 1 task 5 fallback,
planning sync requires Linear MCP write access — there is no HTTP fallback implemented in
this skill. Install/connect the Linear MCP and re-run /spec-linear-sync.
```

---

## Step 1: Gather Inputs (ask once)

**Resolve `spec_dir` first (optional, no asking):**

```bash
ls -dt .specs/*/ 2>/dev/null | head -1
```

- Found → set `spec_dir` to the result. This is where `{doc}.md` source files are looked up
  in Step 5, and where sync state (`.local/linear/planning-sync.json`) is persisted for
  resume.
- Not found → `spec_dir` is unset. The skill still works; Step 5's "mirror local file"
  branch is simply skipped (nothing to mirror), and resume-dedup falls back to querying
  Linear directly by title (see Step 5a) since there's no local file to cache state in.

**If `spec_dir` was found, check for prior sync state:**

```bash
ls {spec_dir}/.local/linear/planning-sync.json 2>/dev/null
```

- Found → read it and store as `sync_state` (schema in Step 5a). This is what makes re-runs
  idempotent — Step 3–5 check `sync_state` before creating anything.
- Not found → `sync_state = {}` (first run).

**Then collect, asking only for what's missing:**

- **`initiative_type`** — `product` or `technical`. If not already stated, ask (follow the
  ask-user-question skill pattern):

  ```text
  Question: "What kind of initiative is this?"
  Header: "Initiative type"
  Options:
    1. "Product" — doc path: PRD → FRD → EDD
    2. "Technical" — doc path: EDD only (FRD optional, no PRD)
  ```

- **`project_name`** — if not supplied, ask for the Linear project name to use/create.
- **`existing_linear_project_url`** — ask whether a Linear project already exists for this
  initiative (optional). If `sync_state.project` is already populated, skip this question and
  use it directly instead.

---

## Step 2: Resolve Doc Path

Set `doc_path` from `initiative_type` (exact mapping from `sdd-planning-gates.md`):

| `initiative_type` | `doc_path` (in order) |
| ----------------- | --------------------- |
| `product`         | `[PRD, FRD, EDD]`     |
| `technical`       | `[EDD]`               |

**Technical only:** ask once whether to opt in to FRD as well (follow the ask-user-question
skill pattern):

```text
Question: "Technical initiatives default to EDD only. Include an FRD too?"
Header: "Doc path"
Options:
  1. "EDD only (Recommended)"
  2. "EDD + FRD"
```

If opted in, `doc_path = [FRD, EDD]` unless the user specifies a different order — preserve
whatever order they confirm. Only docs on `doc_path` get gates; never add PRD to a technical
path.

---

## Step 3: Resolve or Create the Linear Project

**If `sync_state.project` is already populated (resume):** use its `id`/`url` directly as
`project`. Then resolve `team`:

- If `sync_state.team` is already populated → use it.
- Otherwise call `mcp__linear__get_project` with `sync_state.project.id`, set `team` from
  `project.teams[0]` (ask the team question below only if the project has more than one team
  and it's ambiguous which to use), then persist `{team: {id, name?}}` into `sync_state`.

Go to Step 4.

**Else if `existing_linear_project_url` was given:**

1. Extract the slug: take the path segment immediately after `/project/` and drop any
   trailing segment like `/overview` — a Linear project URL looks like
   `https://linear.app/{workspace}/project/{full-slug-with-id}/overview`, and `get_project`
   needs that **full slug** (e.g. `orca-state-test-a80ea0baadb0`), not a shortened or
   guessed version. If in doubt, pass the whole path segment verbatim rather than truncating
   it.
2. Call `mcp__linear__get_project` with that slug.
3. **Found** → use the response's returned `id` (not the slug) as `project` for all
   subsequent calls in this run. Set `team` from the project's own team association
   (`project.teams[0]` when the tool result includes it) — only ask the team question below
   if the project has more than one team and it's ambiguous which to use. Persist
   `{project: {id, url}, team: {id, name?}}` into `sync_state`. Skip to Step 4.
4. **Not found** → tell the user the slug didn't resolve, then fall through to "create"
   below.

**Otherwise (create a new project):**

1. If the team to associate wasn't already clear from context (and wasn't resolved from an
   existing project above), ask (follow the ask-user-question skill pattern):

   ```text
   Question: "Which Linear team should this project belong to?"
   Header: "Team"
   ```

   (Use `mcp__linear__list_teams` results as candidate options if there are only a few.)

2. Call `mcp__linear__save_project` with `name: project_name` and `addTeams: [team]`. Do
   **not** pass `labels` (leave unset — never touch project labels here).
3. Share the returned project URL with the user and confirm before continuing (follow the
   ask-user-question skill pattern):

   ```text
   Question: "Created Linear project: {project_url}. Continue setting up Planning gates in it?"
   Header: "Confirm project"
   Options:
     1. "Yes, continue" (Recommended)
     2. "Stop here"
   ```

   "Stop here" → **STOP**.

4. Persist `{project: {id, url}, team: {id, name?}}` into `sync_state` (see Step 5a for the
   write mechanics) so a later resume never re-asks for the project or team.

---

## Step 4: Ensure the `Planning` Milestone

1. If `sync_state.milestone` is already populated → use it as `milestone` and skip to Step 5.
2. Otherwise call `mcp__linear__list_milestones` for `project`.
3. If a milestone named exactly `Planning` exists → use it.
4. Otherwise call `mcp__linear__save_milestone` with `project` and `name: "Planning"`.
5. Persist `{milestone: {id, name: "Planning"}}` into `sync_state`.

Linear milestones are reporting/progress groupings only in this flow — nothing here treats
milestone membership as an execution gate beyond the sequential Draft/Approve steps below.

---

## Step 5: Per-Doc Loop (sequential gate — the core algorithm)

### Sync state schema (idempotency / resume)

`sync_state` (loaded in Step 1, mutated throughout, written to
`{spec_dir}/.local/linear/planning-sync.json` after every create — this is what makes
re-invoking the skill safe instead of minting duplicate issues/docs each time):

```json
{
  "project": { "id": "...", "url": "..." },
  "team": { "id": "...", "name": "..." },
  "milestone": { "id": "...", "name": "Planning" },
  "docs": {
    "PRD": {
      "draft_issue": { "id": "...", "url": "..." },
      "document": { "id": "...", "url": "..." },
      "approve_issue": { "id": "...", "url": "...", "state": "pending" }
    }
  }
}
```

If `spec_dir` is unset (Step 1 found no `.specs/*/` directory), there is nowhere to persist
this file — fall back to the **Linear-side lookup** described in (a)/(b) below on every run
instead of trusting a cache. Either way, never create a second `Draft {DOC}`, `{DOC}` doc, or
`Approve {DOC}` for the same project once one already exists.

**Write mechanics:** `mkdir -p {spec_dir}/.local/linear` once, then re-read the existing
`planning-sync.json` (if any), merge in the new/changed keys, and `Write` the whole file back
— never a partial/appending write, so a run that dies partway through still leaves valid JSON
for the next resume to load.

For each `doc` in `doc_path`, **in order**:

#### (a) Create the draft parent issue + link/create its project document — idempotently

1. **Check before creating.** If `sync_state.docs[doc].draft_issue` is already populated,
   reuse it — skip straight to the document check below. Otherwise, call
   `mcp__linear__list_issues` filtered to `project` and title `"Draft {DOC}"`; if a match
   exists (e.g. from a prior run that created the issue but crashed before persisting state),
   reuse it instead of creating a new one.
2. **Create if still missing.** Call `mcp__linear__save_issue` with `title: "Draft {DOC}"`
   (e.g. `"Draft PRD"`), `team`, `project`, `milestone` (the id from Step 4). Do **not** pass
   `labels` — leave the issue unlabeled unless the user explicitly names a non-dispatch label
   to add. Never pass `task:code` or any `task:*` label here.
3. **Document — check before creating.** If `sync_state.docs[doc].document` is already
   populated, reuse it. Otherwise call `mcp__linear__list_documents` filtered to `project`
   and title `"{DOC}"`; if a match exists, reuse it (update its content in place rather than
   creating a sibling).
4. **Document — content policy (no extra question).** If a local spec artifact exists at
   `{spec_dir}/{doc}.md` (lowercased, e.g. `{spec_dir}/prd.md`), mirror its content
   automatically — call `mcp__linear__save_document` with `title: "{DOC}"`, `project`, and
   `content` from the local file (frontmatter stripped). If no local artifact exists (or
   `spec_dir` is unset), create/reuse an empty placeholder document titled `"{DOC}"` for the
   team to fill in directly in Linear. Don't ask the user which behavior they want — the
   presence or absence of the local file decides it.
5. Attach the document's URL back onto the draft issue via `save_issue`'s `links` field
   (`[{url, title: "{DOC} doc"}]`) so the issue and doc are cross-referenced — only needed the
   first time the link is created, skip if already attached from a prior run.
6. Persist `sync_state.docs[doc].draft_issue` and `.document` (id + url) to the state file.

#### (b) Create the `Approve {DOC}` subtask (gate) — idempotently

1. If `sync_state.docs[doc].approve_issue` is already populated, reuse it and skip to (c).
   Otherwise call `mcp__linear__list_issues` filtered to `project` and title
   `"Approve {DOC}"`; reuse a match if found.
2. Otherwise call `mcp__linear__save_issue` with `title: "Approve {DOC}"` (e.g.
   `"Approve PRD"`), `team`, `project`, `milestone` (explicit, even though Linear would infer
   both from the parent — being explicit here keeps this call self-contained and easy to
   verify), `parentId: <draft issue id from (a)>`. Do not set `labels`, `blocks`, or
   `blockedBy` — this is a plain subtask, not a code-task DAG edge.
3. Persist `sync_state.docs[doc].approve_issue` (id + url + `state: "pending"`) to the state
   file.

#### (c) Gate check — before stop/ask

Prefer the cached `sync_state.docs[doc].approve_issue.state` — only fall back to calling
`mcp__linear__get_issue` on the stored issue ID when there's reason to think the cache is
stale (e.g. resuming after enough time that the user may have marked it Done in Linear
without re-running the skill).

- If state is `"Done"` or `"overridden"` → update the cache if needed, persist, and **continue
  to the next doc** (skip (d) entirely).
- If state is `"pending"` or unknown → continue to (d).

#### (d) STOP — ask the user

Ask (follow the ask-user-question skill pattern):

```text
Question: "Created Draft {DOC} + Approve {DOC} in Planning. Mark Approve {DOC} Done yourself
in Linear, or would you like me to mark it Done now?"
Header: "Approve {DOC}"
Options:
  1. "I'll mark it Done in Linear myself" (Recommended)
  2. "Mark Approve {DOC} Done now"
  3. "Skip the gate and continue anyway (explicit override)"
```

- Option 1 → do not poll or auto-continue; end this turn's loop here and wait for the user to
  come back (they can re-invoke the skill later to resume from the next doc — Step 1's
  `sync_state` load plus this step's idempotency checks are what make that resume safe rather
  than a duplicate-creating footgun).
- Option 2 → call `mcp__linear__save_issue` with `id: <approve issue id>`, `state: "Done"`;
  update `sync_state.docs[doc].approve_issue.state` to `"Done"` and persist → continue to the
  next doc.
- Option 3 → explicit override; proceed to the next doc even though `Approve {DOC}` is not
  Done. Persist `state: "overridden"` and note the override in the final report (Step 6).

---

## Step 6: Record and Report

Summarize for the user:

```text
Linear project: {project_url}
Planning milestone: {milestone_id / url}

{for each doc processed}
  {DOC}: Draft issue {draft_issue_url} · doc {doc_url} · Approve subtask {approve_issue_url} — {Done | pending | overridden}

{if any doc's gate is still pending}
Stopped before {next_doc}: waiting on Approve {last_doc} to be marked Done.
```

Remind the user, once:

```text
If your team also tracks this in the Notion SDD Spec registry, paste the Linear project URL
into that row now — this skill does not write to Notion.
```

---

## Error Handling

| Condition                                                | Action                                                                                                                                                                                                                             |
| -------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Linear MCP unavailable (Step 0)                          | Report MCP-unavailable blocker → **STOP** (no HTTP fallback in this skill)                                                                                                                                                         |
| `existing_linear_project_url` does not resolve           | Tell user the slug didn't resolve, fall through to project creation (Step 3)                                                                                                                                                       |
| `sync_state`/`planning-sync.json` is corrupt/unparseable | Warn: "sync state appears corrupt — falling back to Linear-side lookup by title." Treat as `sync_state = {}` and rely on `list_issues`/`list_documents` checks in Step 5 to avoid duplicates; rewrite a fresh file on next persist |
| `save_project` fails                                     | Surface the Linear error verbatim → **STOP**                                                                                                                                                                                       |
| `save_milestone` fails                                   | Surface the Linear error verbatim → **STOP**                                                                                                                                                                                       |
| `list_issues` / `list_documents` lookup fails (Step 5)   | Warn, then proceed to create — a possible duplicate is safer than blocking entirely; note in Step 6 report                                                                                                                         |
| `save_issue` (draft or approve) fails                    | Surface the Linear error verbatim; do not create the paired subtask/next doc → **STOP**                                                                                                                                            |
| `save_document` fails                                    | Warn, keep the draft issue without a linked doc, let the user attach one manually; continue                                                                                                                                        |
| Approve gate not Done and no override requested          | Stop the loop after Step 5(d); do not create the next doc                                                                                                                                                                          |
| User requests explicit override                          | Proceed to next doc; note override in Step 6 report                                                                                                                                                                                |

---

## Notes on Linear MCP Tool Usage

See `../linear-mcp/SKILL.md`'s `references/patterns.md` for the shared `labels` replace-semantics,
no-label-creation, and `parentId` vs `blocks`/`blockedBy` rules that apply to every
`save_project`/`save_issue` call above. In this skill specifically: never pass `labels` on any
call (issues stay unlabeled unless the user names a non-dispatch label), and `Approve {DOC}` is
always a `parentId` subtask under `Draft {DOC}` — never a `blocks`/`blockedBy` edge.

---

## Example Flow

**Product initiative, fresh project:**

1. Step 1: `spec_dir = .specs/20260710-brand-nudge/` found, no prior
   `.local/linear/planning-sync.json` → `sync_state = {}`. `initiative_type = product`,
   `project_name = "Brand False OOS Nudge"`, no existing URL.
2. Step 2: `doc_path = [PRD, FRD, EDD]`.
3. Step 3: no existing URL → ask team → create project → confirm with user → persist
   `sync_state.project` and `sync_state.team`.
4. Step 4: no `Planning` milestone → create it → persist `sync_state.milestone`.
5. Step 5, doc = PRD: neither `sync_state` nor a `list_issues` check show an existing `Draft
PRD` → create `Draft PRD` + `PRD` project document (mirrored from `prd.md` since it exists)
   - `Approve PRD` subtask → persist all three into `sync_state.docs.PRD` → stop, ask user →
     user marks Done in Linear themselves → run ends here for this turn.
6. Re-invoking later: Step 1 loads `sync_state` and sees `docs.PRD` fully populated with
   `approve_issue.state: "pending"` (the cached last-known state) → Step 5(c) gate check calls
   `get_issue` to see it's now Done in Linear, updates the cache to `"Done"`, skips (d), and
   continues to doc = FRD **without recreating anything for PRD or re-asking the Approve
   gate**.

**Technical initiative, existing project:**

1. Step 1: `initiative_type = technical`, `existing_linear_project_url` provided.
2. Step 2: ask FRD opt-in → user says EDD only → `doc_path = [EDD]`.
3. Step 3: extract the full slug from the URL, `get_project` resolves it → use the returned
   `id` directly, take `team` from `project.teams[0]` without asking, persist both to
   `sync_state`.
4. Step 4: `Planning` milestone already exists → reuse it.
5. Step 5, doc = EDD: create gate, ask user, user chooses "mark Done now" → gate closes
   immediately → report shows all docs on path complete.

**Re-running after a crash mid-create (no `spec_dir`):**

1. A prior run created `Draft EDD` in Linear but crashed before finishing — and there's no
   `.specs/*/` directory, so there was never a `planning-sync.json` to persist to anyway.
2. Step 5(a) finds no `sync_state.docs.EDD.draft_issue` (state is always empty without
   `spec_dir`), so it calls `mcp__linear__list_issues` filtered to the project and title
   `"Draft EDD"` — finds the existing one from the crashed run and reuses it instead of
   creating a duplicate.
