# Ticket templates for capability-gated intake

Create Linear issues using the Linear MCP `save_issue` tool (called `mcp__linear__save_issue`
in Claude Code). Every issue from this skill goes on the **EPDD Foundations** team under the
**Data Seeder** project (`https://linear.app/faire/project/data-seeder-d9597aeec730/issues`).
**Delegate Warp** (`delegate: Warp`) so Warp does the work.

**File, in order:**

1. Resolve team from Step 0 `list_teams`: name/key case-insensitively matches
   `epdd foundations` / `epdd-foundations` / `epddfoundations`. If missing, record
   `"error": "EPDD Foundations Linear team not found"` — do not substitute another team.
2. Resolve project: `get_project` with slug `data-seeder-d9597aeec730`, else `list_projects`
   query `Data Seeder`. Pass the returned id as `project`. If missing,
   `"error": "Data Seeder Linear project not found"`.
3. Dedup: `list_issues` on that project. If an open issue covers the same gap, reuse its URL;
   do not create another.
4. `save_issue` with `delegate: Warp` (agent name). Retry once if unset. If still unset, record
   `"error": "Warp not delegated"`. If Linear requires an `assignee` to set `delegate`, assign
   Andrew Zeitler (`andrew.zeitler@faire.com`).
5. Never invent labels. Prefer existing team `Type: Task` / `Feature` via `list_issue_labels`;
   omit rather than creating. If `save_issue` fails on an unknown label, retry once with labels
   omitted.

Include literal newlines in Markdown descriptions (not `\n` escapes). Pass the bodies below to
`save_issue` as-is. Ticket creation is best-effort: one transient retry, then Step 4d.

---

## Capability-build ticket (frontend)

When: Step 4a — one issue per distinct missing capability.

Fields:

- `team`: EPDD Foundations
- `project`: Data Seeder (`data-seeder-d9597aeec730`)
- `title`: `[data-seeder] Add <capability> to data-creation-tools`
- `delegate`: Warp
- `state`: `Triage` if available, else `Backlog`

**Description body to pass to `save_issue`:**

### Goal

Add seeding capability so data-seeder / faire-cli can satisfy this request without admin2 UI.

[repo=Faire/frontend]
[repo=Faire/shared-eng] (only for the false-gap cache case below)

### Original request

{raw user request}

### Structured requirements

<!-- Insert requirements JSON as described in Step 3 (raw object literal, no stringify/fence). -->

### Capability gap

- Need: {capability need}
- Evidence it is missing: {paths / notes from static check}
- Suggested implementation area:
  - `packages/core/data-creation-tools/` (primary)
  - `packages/internal-tools/faire-cli/src/commands/create/` (wire CLI / data template if needed)

### Acceptance criteria

- [ ] Capability is implementable via faire-cli / data template (or documented post-step with automation hooks)
- [ ] Types/schemas updated; no reliance on manual admin2 for the happy path described above
- [ ] Brief note in PR on how data-seeder should invoke the new capability
- [ ] Open a PR in `Faire/frontend` (or `Faire/shared-eng` for a false-gap cache case)

### Agent instructions

Implement the missing capability in `Faire/frontend`. Keep the change focused on data-creation-tools
and faire-cli wiring. Do not invent Faire production API behavior; match existing create-tool patterns.
When evidence is marked inconclusive, verify whether the capability already exists before editing.
If blocked, comment on this issue with attempts, evidence, and the smallest missing input. Resume
on this same issue when a user or agent supplies that input; do not create a duplicate ticket.

If this is **not** a real capability gap:

- **Repeatable knowledge miss** (a future agent with the same tools would likely make this mistake
  again): make no `Faire/frontend` change. Instead open a PR in **Faire/shared-eng** adding a
  case to the data-seeding plugin's cache
  (`plugins/data-seeder/skills/data-seeding/references/request-rewrite-cache.md`), following
  that file's Match / Set / Avoid conventions.
- **Nonsensical / bad-context / missing-tools mistake:** cancel this ticket; do no extra work.
- **Duplicate** of an existing Data Seeder issue: close this ticket.

---

## Data-seeder intake ticket

When: Step 4b — all capabilities present.

Fields:

- `team`: EPDD Foundations
- `project`: Data Seeder (`data-seeder-d9597aeec730`)
- `title`: `[data-seeder intake] {short request summary}`
- `delegate`: Warp
- `state`: `Triage` if available, else `Backlog`

**Description body to pass to `save_issue`:**

### Goal

Create the requested Faire test data using the existing data-seeder workflow.

[repo=Faire/data-seeder]

### Original request

{raw user request}

### Structured requirements

<!-- Insert requirements JSON as described in Step 3 (raw object literal, no stringify/fence). -->

### Capability check

Static repo inspection confirmed required capabilities are **present** (no Faire API / S3 used).

{bullet list of present capabilities + evidence}

### Agent instructions

1. Use the `data-seeding` skill (not `data-seeder-capability-check`).
2. Honor environment / persistence from the structured requirements (defaults: prerelease, temporary unless persistence was requested).
3. If `persist_end_date` is a `YYYY-MM-DD` string, pass it through when calling
   `persist-data-seeder` / `faire data-seeder persist --endDate`. If it is `null` or absent,
   omit `--endDate` (CLI default: 4 weeks from creation).
4. Execute data creation; return credentials and any PR URL in the thread / issue comment.
5. Follow data-seeder auth rules (local SSO confirm vs cloud E2E secrets).
6. If blocked, comment on this issue with attempts, evidence, and the smallest missing input.
   Resume on this same issue when a user or agent supplies that input; do not create a duplicate.
7. Duplicate of an existing Data Seeder issue → close this ticket.

If the request is explicitly temporary and should not touch the data-seeder repo, replace the
`[repo=…]` line with guidance to run in a workspace that has faire CLI access, and still
`delegate: Warp`.

---

## Optional: link capability tickets to a deferred intake

When the requester wants a tracking intake issue while capabilities are built:

1. Create capability-build issues first.
2. Create a **blocked** intake issue whose description matches the intake template but states
   that seeding must wait.
3. Set `blockedBy` to the capability-build issue id(s) when the Linear MCP supports it.
4. Put the blocked intake on EPDD Foundations / Data Seeder, but do **not** `delegate: Warp`
   until blockers clear (delegate Warp only on the capability-build issues in that case).
