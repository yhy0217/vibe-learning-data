---
name: cut-violation-tickets-from-logs
description: >
  Turn a Datadog log search for a class of violations (warnings or errors carrying
  stack traces) into a set of Linear tickets, one per logical root cause. Use when
  the user wants to "cut tickets for violations", "create tickets from a Datadog
  query", "track violations of a checker/invariant", "break these warnings into
  tickets by root cause", "file issues for each source of these errors", or drive a
  cleanup effort off a Datadog log query. Generic across violation types (HTTP-in-
  transaction, deprecated-API usage, invariant failures, null checks, etc.) — not
  tied to any single checker.
disable-model-invocation: true
metadata:
  id: 8f71e628-fd6c-4bdb-811f-b58c449c3413
  version: 2
  product_area: OBSERVABILITY
---

# Cut Violation Tickets From Logs

Convert a Datadog log query that surfaces a class of violations into a Linear
project (new or existing) plus one ticket per **logical root cause**. Each ticket
describes the overall violation class, the specific root cause it owns, and a
narrow Datadog link scoped to just that root cause — but deliberately does **not**
prescribe a fix. The success criterion for every ticket is simply that its
violations stop appearing.

This skill is intentionally violation-agnostic. It works for any check that emits
a warning/error with an attached stack trace: HTTP calls inside DB transactions,
deprecated API usage, broken invariants, N+1 detectors, and so on.

## When to Use

- The user has (or wants to build) a Datadog query that lists violations and wants
  them tracked as discrete, independently fixable tickets.
- A cleanup/burn-down effort needs to be decomposed by root cause.

Do **not** use this skill when:

- There is no observability signal — if violations are not visible in Datadog
  logs, there is nothing to group or link.
- The user wants a single umbrella ticket (just create one issue directly).
- The user wants the fix implemented — this skill only cuts the tickets; the fix
  is left to whoever picks the ticket up.

## Prerequisites

Requires the **Datadog** MCP tools (`search_datadog_logs`, `analyze_datadog_logs`)
and the **Linear** MCP tools (`list_teams`, `list_projects`, `save_project`,
`save_issue`). If either integration is unavailable in the session, stop and tell
the user it must be authorized first — do not fabricate log data or ticket links.

Load the `datadog/logs` skill (`load_datadog_skill`) before running log queries so
attribute key translation (e.g. `custom.X` → `@X`) is correct.

## Workflow

Work through the steps in order. **Steps 2 and 3 have mandatory user
confirmations — never skip them and never guess.**

### Step 1 — Get the Datadog query

Ask the user for a Datadog log query that exposes the violations as warnings or
errors with attached stack traces. Accept either a raw query string or a full
Datadog logs URL (extract the `query` param and the `from_ts`/`to_ts` window from
the URL if given).

Confirm the query actually returns violations before continuing: run
`search_datadog_logs` over a reasonable window (default 7d) and verify there are
matching logs and that they carry a stack trace (`@error.stack`, `@error.message`,
or an equivalent attribute). If the query is empty or has no stack traces, report
that and ask the user to refine it.

### Step 2 — Determine and confirm the grouping characteristic

The goal is to group violations so that **each group maps to one logical root
cause** that can be fixed independently.

1. Pull several sample logs and read their **full stack traces**
   (`search_datadog_logs` with `extra_fields` for the stack/error attributes, and
   `use_log_patterns=true` to cluster similar messages). Examine enough distinct
   samples (aim for 5+) to see how they differ.
2. Identify candidate grouping attributes. Good candidates are stable,
   root-cause-aligned facets such as a code location (`@transaction.location`,
   class+method), an exception type, an originating resource, or a distinctive top
   stack frame. Prefer an existing Datadog facet you can filter on directly; if the
   best grouping only exists inside the stack text, say so, since the narrow links
   in Step 4 depend on a filterable facet.
3. Preview the grouping with `analyze_datadog_logs`: `SELECT <facet>, count(*)
FROM logs GROUP BY <facet> ORDER BY count(*) DESC`. This is the proposed ticket
   list — it shows how many groups (tickets) and the volume behind each.
4. **Present the proposed grouping facet, the rationale, and the resulting group
   list + counts to the user and ask them to confirm or choose a different
   grouping.** Use `AskUserQuestion` when there are a few reasonable candidates.
   Do not proceed until the user confirms. If the user picks a different facet,
   re-run the preview and re-confirm.

Watch for grouping that is too coarse (one giant bucket hiding several distinct
causes) or too fine (the same cause split across many buckets, e.g. a lambda
suffix like `$lambda$0`, or per-instance IDs baked into the value). Note these
trade-offs to the user when proposing.

### Step 3 — Choose the Linear project

Ask whether to create a **new** project or use an **existing** one.

- **Existing:** get the project name/ID/URL from the user, resolve it with
  `list_projects`, and confirm the match before adding tickets.
- **New:** confirm the target **team** (`list_teams`), then create the project with
  `save_project`. The project description is the shared context every ticket refers
  to — see the project template in
  [references/templates.md](references/templates.md). Include a top-level Datadog
  link to the unfiltered violation query for the whole effort.

### Step 4 — Create one ticket per root cause

For each confirmed group, create a Linear issue (`save_issue`) against the team and
project. Follow the ticket template in
[references/templates.md](references/templates.md). Every ticket must contain:

1. **The violation class (project goal):** a short description of what the check is
   and why these violations matter — the same across all tickets in the effort.
2. **The specific root cause:** the grouping value this ticket owns (e.g. the code
   location / exception / resource), plus any distinguishing detail gathered from
   the samples (volume, the endpoints/contexts it fires from, a code reference if
   you can locate it in the repo).
3. **A narrow Datadog link** scoped to only this group — the user's original query
   AND a filter on the grouping facet for this group's value. See "Building narrow
   Datadog links" below.
4. **Success criterion only — no prescribed solution.** State that the ticket is
   done when this group's violations no longer appear in the linked Datadog view.
   Do **not** recommend a specific fix.
5. **A required first step:** instruct whoever picks it up to begin with further
   investigation to determine the structure of the fix (read the code at the root
   cause, trace how the violation arises, decide the approach) before changing
   anything.

Set priority by relative volume when it is meaningful (highest-volume groups
first), and mention the volume in the ticket. Do not silently drop low-volume
groups — cut a ticket for every confirmed group, or tell the user which you are
omitting and why.

### Step 5 — Report

Summarize back to the user: the project (with link), the grouping facet used, and
the full list of created tickets with their identifiers, the root cause each owns,
and volumes. Flag any groups you collapsed or split versus the raw facet values,
and any that need a code trace to pin down the exact call.

## Building narrow Datadog links

A per-ticket link is the user's original query with an added filter on the
grouping facet:

```text
<original query>  @<facet>:"<group value>"
```

Construct the URL by URL-encoding that query into the `query` param of a
`https://faire.datadoghq.com/logs?query=...` link. Preserve the original time window
if the user supplied one (`from_ts`/`to_ts` in ms); otherwise use a wide window
(e.g. last 30d) so the link is not empty when opened. Quote facet values and encode
special characters (`$`, spaces, `/`). Generate the URLs mechanically (a small
script) rather than hand-assembling them, to avoid encoding mistakes. Attach the
link via the `save_issue` `links` field so it renders as a resource on the ticket.

## Guardrails

- **Never guess the grouping** — Step 2 confirmation with the user is mandatory.
- **Never prescribe a solution** in tickets — success = the violation is gone.
- **Every ticket gets its own narrow link** scoped to exactly one group.
- **Don't fabricate data** — all counts, samples, and links come from real Datadog
  results. If Datadog or Linear access is missing, stop and say so.
- Keep the violation-class description identical across tickets so the effort reads
  as one coherent project.

See [references/templates.md](references/templates.md) for the project and ticket
templates and a worked example.
