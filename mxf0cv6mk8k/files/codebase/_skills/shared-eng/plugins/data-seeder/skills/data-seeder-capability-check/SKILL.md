---
name: data-seeder-capability-check
description: >
  Internal capability check that `data-seeding` MUST run as Step 0 on every request. It is
  required, not optional: skipping it is a workflow failure. Decides from repo source only whether
  needed seeding capabilities already exist, then files Warp-delegated Linear follow-up tickets
  for gaps (EPDD Foundations / Data Seeder). Required but non-blocking — its outcome never gates
  `data-seeding`.
user-invocable: false
allowed-tools:
  - Read
  - Glob
  - Grep
  - Bash
  - mcp__linear__list_teams
  - mcp__linear__list_issues
  - mcp__linear__list_issue_statuses
  - mcp__linear__list_issue_labels
  - mcp__linear__save_issue
  - mcp__linear__list_projects
  - mcp__linear__get_project
metadata:
  id: 1a8b7dba-e208-4d89-9242-cdfd189f5406
  version: 13
  product_area: e2e_infrastructure
---

# Data Seeder Capability Check

## Role

Check a natural-language data request, decide **from repo source only** whether the needed
seeding capabilities already exist, then create the right Linear follow-up ticket(s) on
**EPDD Foundations** / **Data Seeder** and **delegate Warp** so the missing tooling gets built.

This skill **does not** replace `data-seeding`. It never runs `faire create`, never calls the
Faire API, and never uses S3 capabilities discovery as the primary (or required) path. Do not
execute seeding inline — that remains `data-seeding`.

## Required on every request, and never blocks it

The only permitted caller is `data-seeding`, which invokes this as Step 0. Running it is
**required** on every `data-seeding` request: ordinary seeding, copies, capability questions, and
workflow/Samurai invocations. See Non-goals for invocation restrictions.

"Non-blocking" describes the **outcome**, not whether the check runs:

- **Running it is mandatory.** Execute Steps 0–5 below every time. Do not skip the check because
  the request looks simple, because a workaround is already known, or because its outcome cannot
  block seeding.
- **Reporting it is mandatory.** The final `data-seeding` summary must contain a
  `Capability follow-up:` line (see Step 5), even when no ticket was filed.
- **Its outcome never blocks seeding.** Gaps and ticket failures are reported, then seeding
  continues.

Skipping this check, or omitting the `Capability follow-up:` line from the summary, is a failure
of the `data-seeding` workflow even when the data itself was created successfully.

The check exists to improve the tooling, not to decide whether the user gets their data. Once it
is running, treat the result of each step as best-effort:

- **Never gate seeding on the outcome.** Capability gaps, missing repos, missing Linear access,
  and failed ticket creation are all non-fatal. The request continues either way.
- **Never stop the run to ask for Linear setup, auth, or a team choice.** Record what failed and
  move on.
- **Never silently swallow a failure.** Anything that could not be filed must be reported to the
  user in the final summary (see Step 5), stated as a follow-up that did not happen — not as a
  failure of the seeding request.
- **Never spend more effort here than on the seeding itself.** Do not retry ticket creation more
  than once, and do not clone large repos solely to sharpen a gap description. Keeping it cheap
  means doing less inside the check, never skipping it.

The one thing this check must always produce is an honest report: what was checked, what gaps
were found, which tickets were filed, and which could not be.

## Decision tree

```text
Request
  │
  ├─1. Parse (parse-request patterns) → structured requirements
  │
  ├─2. Static capability check (frontend TS + data-seeder repo only)
  │     Forbidden: Faire API, faire create, S3-as-primary, live env probes
  │
  ├─3a. Gaps found ──► one Linear ticket per distinct capability gap
  │                     repo: Faire/frontend (data-creation-tools / faire-cli)
  │                     team: EPDD Foundations   project: Data Seeder   delegate: Warp
  │
  ├─3b. All capabilities exist ──► no capability-build ticket needed
  │
  └─4. ALWAYS continue: hand back to `data-seeding` and fulfill the request,
        reporting any ticket that could not be created
```

| Outcome                         | Follow-up ticket                  | Linear team / project          | Agent             | What happens to the request                         |
| ------------------------------- | --------------------------------- | ------------------------------ | ----------------- | --------------------------------------------------- |
| Missing capability(ies)         | `Faire/frontend` capability-build | EPDD Foundations / Data Seeder | Warp (`delegate`) | Continue seeding; attempt the documented workaround |
| All needed capabilities present | None                              | —                              | —                 | Continue seeding normally                           |
| Ticket creation failed          | None (report the failure)         | —                              | —                 | Continue seeding normally                           |

A capability gap is a signal that the tooling should improve, not a verdict that the request is
impossible. `data-seeding` already has documented fallbacks for several known gaps (issue reports
via `faire api call`, admin2-only clawback states), so continue and let that skill decide what it
can actually create.

## Workflow

### Step 0 — Probe Linear write access (non-blocking)

This plugin declares Linear's official read-write MCP server. Before inspecting repositories,
call the Linear MCP `list_teams` tool (exposed as `mcp__linear__list_teams` in Claude Code)
with no filters (or a minimal query). Probe early so a known
Linear problem can be reported alongside the capability analysis instead of surfacing at the end.

Record the result as `linearStatus` and **continue in every case** — this probe never stops the
run:

| Probe result                                                                           | `linearStatus` | Action                                                                  |
| -------------------------------------------------------------------------------------- | -------------- | ----------------------------------------------------------------------- |
| Any result, including an empty list `[]`                                               | `available`    | Continue; file tickets normally in Step 4                               |
| Tool name absent or tool-not-found error                                               | `unavailable`  | Skip ticket creation; report that the plugin's Linear MCP is not loaded |
| Message contains `needsAuth`, `401`, `403`, `unauthorized`, or `permission` (any case) | `unauthorized` | Skip ticket creation; report that the Linear MCP needs authentication   |
| Any other failure                                                                      | `unavailable`  | Retry once, then skip ticket creation and report the error text         |

When `linearStatus` is not `available`, still run Steps 1–3. The capability analysis is useful on
its own: report the gaps in the summary so a human can file the ticket manually, and carry the
Linear blocker into Step 5. Do not claim that Linear cannot be supported by the skill — the
plugin declares `https://mcp.linear.app/mcp`, so the blocker is environmental, not structural.

### Step 1 — Parse the request

Reuse `parse-request` patterns (call that skill when available, or apply the same rules inline).

Produce structured requirements covering:

- Entities and quantities (brands, retailers, products, orders, issue reports, flash sales, …)
- Environment (default `prerelease`), use case (default `e2e`), persistence
- Optional `persist_end_date` (`YYYY-MM-DD` or `null`) when the requester asks to keep data for a
  time period or until a date — used later as `faire data-seeder persist --endDate`
- Specifics (locale, payment terms, order states, copy tokens, names)
- Ambiguities that would change entity type/quantity

Do **not** ask follow-ups for defaultable fields. Infer the safest interpretation, record it
under `"assumptions"`, and keep moving. Ask only when mutually exclusive interpretations would
create materially different entities and no safe default exists; when this run originates from
an existing Linear issue, post that true blocker on the issue instead of asking in chat.

### Step 2 — Locate repos (read-only)

Prefer existing checkouts using the candidate paths below. Repository access is read-only for
the capability decision; creating a temporary checkout is allowed when no local checkout exists.

#### Frontend (required for capability ground truth)

```bash
FRONTEND_PATH=""
for CANDIDATE in \
  "/workspace/agent-dependencies/frontend" \
  "$HOME/agent-dependencies/frontend" \
  "../frontend" \
  "../../frontend" \
  "$HOME/faire/frontend"; do
  if [ -d "${CANDIDATE}/packages/core/data-creation-tools" ] \
    || [ -d "${CANDIDATE}/packages/internal-tools/faire-cli/src/commands/create" ]; then
    FRONTEND_PATH="${CANDIDATE}"
    break
  fi
done
```

If `FRONTEND_PATH` is empty, do not ask the user for a path. First check `gh`.
If `gh` is not found (command not found / exit 127), set evidence to
`"inconclusive — gh CLI not installed"`. If `gh auth status` exits non-zero for any other
reason, set evidence to `"inconclusive — gh CLI not authenticated"`. In both cases, set
`checkedFrom.frontend` to `"NOT_FOUND"` and continue. Only when `gh auth status`
succeeds, try a temporary read-only source checkout:

```bash
FRONTEND_PATH="${TMPDIR:-/tmp}/data-seeder-capability-check/frontend"
mkdir -p "$(dirname "${FRONTEND_PATH}")"
gh repo clone Faire/frontend "${FRONTEND_PATH}" -- --depth 1 --filter=blob:none
```

If the destination already exists, validate and reuse it rather than cloning again. Record the
checked commit with `git -C "${FRONTEND_PATH}" rev-parse HEAD` so the result is reproducible.
If checkout fails or the expected directories are still absent, continue rather than returning
to the user: set `checkedFrom.frontend` to `"NOT_FOUND"` and classify each source-dependent
capability as missing with
`"evidence": "inconclusive — frontend source unavailable: REASON"`.
This produces a capability-build ticket whose assigned agent can inspect `Faire/frontend`.
Do not fall back to S3, `faire create --help`, or a live Faire API.

#### Data-seeder (patterns, scripts, existing seed folders)

```bash
DATA_SEEDER_PATH=""
for CANDIDATE in "../data-seeder" "../../data-seeder" "$HOME/faire/data-seeder" "."; do
  if [ -f "${CANDIDATE}/run_script" ] || [ -d "${CANDIDATE}/data" ]; then
    DATA_SEEDER_PATH="${CANDIDATE}"
    break
  fi
done
```

`DATA_SEEDER_PATH` may be empty; continue with frontend-only evidence, and note
`"dataSeeder": "NOT_FOUND"` in the capability JSON.

### Step 3 — Static capability check (no API)

Align with **Strategy 2** of `discover-faire-data-capabilities` (frontend TypeScript), plus
data-seeder repo patterns. Use bundled `references/static-capability-check.md` for the shell
commands and matching rules. Do not assess capabilities without it.

#### Allowed sources

1. `packages/internal-tools/faire-cli/src/commands/create/*.ts` — available `faire create <entity>` commands
2. `packages/core/data-creation-tools/` — creation helpers, schemas, enums, entity builders
3. Data-template / order / flash-sale / issue-report guidance already documented in this plugin
   (`data-seeding` references) and mirrored in frontend types
4. Data-seeder repo examples under `data/**` and helper scripts (what patterns already ship)

#### Forbidden for the decision path

- `faire api call`, any live Faire HTTP API
- `aws s3 cp` / S3 capabilities cache as primary or required input
- Running `faire create …` to "see if it works"
- MCP/CLI-help-only discovery as the sole decision basis when frontend is available

Map each requested capability to **present** or **missing**. Group missing items into distinct
gaps (e.g. "issue-report declarative template" vs "clawback payment seeding" are separate).

Record:

```json
{
  "requirements": { "...": "from Step 1" },
  "checkedFrom": {
    "frontend": "<path or NOT_FOUND>",
    "dataSeeder": "<path or NOT_FOUND>"
  },
  "linearStatus": "available",
  "capabilities": [
    {
      "need": "orders with orderState DELIVERED",
      "status": "present",
      "evidence": "create/order.ts + data-creation-tools order helpers"
    },
    {
      "need": "clawback_due_at initialization via CLI",
      "status": "missing",
      "evidence": "no write path in data-creation-tools; documented admin2 gap"
    }
  ],
  "decision": "capability_build",
  "tickets": [
    {
      "need": "clawback_due_at initialization via CLI",
      "status": "created",
      "url": "https://linear.app/...",
      "error": null
    }
  ]
}
```

Set `"decision"` to exactly one of these string literals:

- `"capability_build"` — if **any** required capability has `"status": "missing"`
- `"data_seeder_intake"` — if every required capability has `"status": "present"`

`"linearStatus"` carries the Step 0 probe result (`available`, `unauthorized`, or `unavailable`).
`"tickets"` records one entry per attempted follow-up, each with `"status"` of `created`,
`failed`, or `skipped`, plus the human-readable `"error"` when it is not `created`. These two
fields are what Step 5 reports; neither one changes whether seeding proceeds.

If evidence is inconclusive—for example, a file cannot be read or a command exists but the
requested schema value cannot be confirmed—set `"status": "missing"` and
`"evidence": "inconclusive — <reason>"`. Treat inconclusive evidence as missing for the decision.
See the matching rules table in `references/static-capability-check.md` for the present/missing
standard.

Example when all capabilities are present: `"decision": "data_seeder_intake"`. JSON formatting
for tickets is in Step 4a.

### Step 4a — Missing capabilities → capability-build tickets

Skip this step entirely when Step 0 set `linearStatus` to anything other than `available`; record
each gap as `"status": "skipped"` with the probe error and go to Step 4d.

Insert the requirements JSON as a raw object literal — no `JSON.stringify`, no code fence, no
backslash-escaped quotes.

For **each distinct gap**, create one Linear issue (see `references/ticket-templates.md`).

1. File on **EPDD Foundations** under the **Data Seeder** project, then `delegate: Warp`,
   following `references/ticket-templates.md`. Do not score or guess among other teams, and do
   not ask the user which team to use, even when their own team is known. If the team or project
   cannot be resolved, record `"status": "failed"` with that error and go to Step 4d. Do not
   substitute another team/project. Do not invent labels. Reuse an open Data Seeder issue for
   the same gap instead of creating a duplicate.
2. `save_issue` with:
   - Title focused on the capability to add in frontend
   - Description from the capability-build template (includes structured requirements + gap)
   - Insert requirements JSON as described in Step 3
   - `[repo=Faire/frontend]` so Warp targets the frontend monorepo, plus `[repo=Faire/shared-eng]`
     for the false-gap cache case
   - Explicit scope: implement in `packages/core/data-creation-tools` and wire
     `packages/internal-tools/faire-cli` as needed
   - `delegate: Warp`
3. Record the outcome per gap in `"tickets"`: `created` with the issue URL, or `failed` with the
   error text from `save_issue`. Retry a failed `save_issue` at most once, and only when the
   error looks transient (timeout, 5xx, rate limit). A missing Warp delegate alone does not make
   a ticket `failed` — the issue still counts as `created`, with the gap noted in `"error"`.

A gap whose ticket cannot be filed is still a real gap: keep it in the capability JSON so Step 5
can report it and a human can file it by hand.

### Step 4b — All capabilities present

No capability-build ticket is needed. Continue to the seeding request.

Create a separate data-seeder intake ticket **only** when the run is a ticket-only handoff — the
user explicitly asked for a ticket instead of data, or the work must be picked up later by
another agent. Do not file one when this check is running as `data-seeding` Step 0, because that
run seeds the data itself and the ticket would duplicate work already in progress.

When a handoff ticket is warranted:

1. Same **EPDD Foundations** / **Data Seeder** / Warp resolution as Step 4a.
2. `save_issue` with the data-seeder intake template from `references/ticket-templates.md`.
3. Description must instruct Warp to run the `data-seeding` skill (not this skill) with the
   original request + structured requirements, including auth/persistence defaults and any
   `persist_end_date` for time-bounded `faire data-seeder persist --endDate` usage.
4. Insert requirements JSON as described in Step 3.
5. Include `[repo=Faire/data-seeder]` when persistence/PR is expected; otherwise note that
   temporary seeding may run from a workspace with faire CLI + secrets.
6. `delegate: Warp` per `references/ticket-templates.md`, and record the outcome in `"tickets"`
   the same way.

### Step 4c — Preserve ticket continuity

A created Linear issue is a durable handoff and re-entry point:

- If the assigned agent becomes blocked, it comments on that same issue with what it attempted,
  the exact blocker, and the smallest input or access change needed. It does not create a
  duplicate ticket or send the problem back to chat when an issue exists.
- When a user or another agent comments with the missing information, resume from the blocked
  step on the same issue. Reuse the capability report and completed work; do not restart intake.
- Post meaningful progress and the final outcome to the issue so the requester can follow the
  work without being asked to orchestrate the agent.

### Step 4d — Ticket creation failed → report it and keep going

Reaching this step is **not** a run failure. Filing follow-up work is the self-improvement half
of this check; creating the user's data is the half that actually matters.

When any ticket ends up `failed` or `skipped`:

1. Do not retry beyond the single transient retry in Step 4a.
2. Do not ask the user to authenticate Linear, pick a team, or install anything before
   continuing. They can fix it after they have their data.
3. Say so immediately, in one or two plain sentences, before moving on — for example:
   "I could not file the Linear capability ticket (the Linear MCP is not authenticated), so that
   follow-up is not tracked. Continuing with the seeding request."
4. Carry the same information into the Step 5 summary so it survives into the final answer.
5. Continue to `data-seeding` (or, for a ticket-only run, finish with the capability report).

### Step 5 — Report

Reply with a short summary:

- Parsed need (entities / env / persistence / optional persist end date)
- Capability decision + evidence highlights
- Ticket URL(s) created, team/project, and whether Warp was delegated

**Always state the ticket outcome, including when there is nothing to link.** Every entry in
`"tickets"` that is `failed` or `skipped` must appear in the summary with what was attempted, why
it did not work, and the fact that the seeding request continued regardless. Never let a ticket
failure show up only as a missing URL, and never present it as though the user's request failed.

For example:

```text
Capability follow-up: not filed — Linear MCP returned 401 (needs authentication).
Gap found: declarative issue-report template in data-creation-tools.
This is tracking-only; the seeding request continued and is reported below.
```

When every ticket succeeded, list the URLs and that Warp was delegated. When there were no
gaps, say that no follow-up was needed. A filed ticket whose Warp delegate did not land is not
a successful handoff: report it as `handoff incomplete` with its `"error"`.

Every report includes a `Capability follow-up:` line (`<Linear URL(s)>`,
`<Linear URL> (handoff incomplete — <error>)`, `not filed — <reason>`, or `none needed`), and `data-seeding` copies it into its Step 6
summary. A report without that line is incomplete.

The `checkedFrom` field in the capability JSON (Step 3) is the audit record for static-only
discovery; do not repeat a Faire-API/S3 compliance line in this summary.

## Handoffs

| Situation                        | Skill / action                                       |
| -------------------------------- | ---------------------------------------------------- |
| Structure the NL request         | `parse-request`                                      |
| Static schema paths / Strategy 2 | `discover-faire-data-capabilities` (Strategy 2 only) |
| Actually create data             | `data-seeding` (always, regardless of the outcome)   |
| Copy `b_` / `r_` entities        | `copy-entity`, then resume `data-seeding`            |

## Non-goals

- Do not execute `data-seeding` inline in this skill — return to it instead.
- Do not invoke this skill from chat, `data_seeding_intake_v2`, or any skill other than
  `data-seeding`. Those callers invoke `/data-seeding`, which runs this as Step 0. Invoking it
  twice double-files Linear tickets.
- Do not replace or modify the existing Samurai/`data-seeding` execution contract.
- Do not treat documented admin2-only gaps as "present" capabilities.
- Do not let this check block, delay, or cancel a seeding request for any reason.
- Do not treat "non-blocking" as "optional". The check always runs and is always reported.

## Error handling

Every row below continues the run. None of them is a reason to stop, and each one must be named
in the Step 5 summary.

| Condition                       | Action                                                                            |
| ------------------------------- | --------------------------------------------------------------------------------- |
| Frontend repo not found         | Try temporary checkout; otherwise record the gap as inconclusive/missing          |
| Linear tool missing             | `linearStatus: unavailable`; skip tickets, report that the plugin MCP is unloaded |
| Linear auth/permission failure  | `linearStatus: unauthorized`; skip tickets, report that Linear needs auth         |
| `save_issue` fails              | Retry once if transient, then record `failed` with the error and report it        |
| EPDD Foundations team not found | Record `failed`; never substitute another team and never stop to ask for one      |
| Data Seeder project not found   | Record `failed`; never substitute another project                                 |
| Warp delegate not set           | Retry once; keep the issue; report `handoff incomplete`                           |
| Ambiguous request               | Infer and record safest assumption; ask only when truly non-defaultable           |
| Partial capabilities            | File capability-build tickets only for gaps; mention present coverage             |
