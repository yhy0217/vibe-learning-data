# Templates & Worked Example

Templates for the Linear project and the per-root-cause tickets, plus a worked
example. Fill the `{{placeholders}}`; keep the violation-class text identical
across every ticket in one effort.

## Project description template

Used with `save_project` when creating a new project (Step 3).

```markdown
## Goal

Fix violations of {{check / invariant name}} — {{one line on what the violation is}}.

## Background

{{What the check is, where it lives, and how it fires. Why the violation matters
(the concrete risk it creates).}}

## Reference: production violation logs (Datadog)

[Datadog — all violations]({{unfiltered Datadog query link}})

## Approach

Each distinct root cause (grouped by `{{grouping facet}}`) is tracked as its own
ticket so it can be fixed and verified independently.
```

## Ticket description template

Used with `save_issue` for each confirmed group (Step 4). Attach the narrow link
via the `links` field.

```markdown
{{One line naming the violation class, flagged by {{check name}}.}}

- **Root cause / group:** `{{grouping value for this ticket}}`
- **Distinguishing detail:** {{e.g. originating resource(s), exception type}}
- **Volume ({{window}}):** ~{{count}} occurrences
- **Code (if located):** `{{path/to/File.kt}}`

### First step (required)

Start by investigating this specific root cause to determine the structure of the
fix: read the code at the location above, trace how the violation is produced, and
decide the approach **before** making changes. The right fix is not assumed here.

### Success criterion

This ticket is done when violations for this `{{grouping facet}}` no longer appear
in the linked Datadog view. No particular solution is prescribed — any change that
eliminates the violation without regressing behavior is acceptable.

Part of the project **{{project name}}**.
```

Notes:

- Do **not** add a "recommended solution" section — that is intentional.
- Set `priority` by relative volume when meaningful (Urgent/High for the largest
  groups, Low for long-tail groups).
- The link title should read like `Datadog — violations for this root cause`.

## Worked example: HTTP calls in transactions

An example run of this skill against the SHIP (Shipping & Receiving) team.

- **Query the user supplied:**
  `"Should not make http call within transaction" env:production @faire.pod:shipping`
  (violations logged by `HttpCallInTransactionChecker.checkIfInTransactionAndLog`).
- **Grouping chosen (confirmed with user):** `@transaction.location` — the
  code location that opened the transaction. It maps cleanly to one fixable call
  site per value. Preview via:

  ```sql
  SELECT "@transaction.location" AS location, count(*) AS cnt
  FROM logs GROUP BY "@transaction.location" ORDER BY count(*) DESC
  ```

  This produced ~16 groups; the team confirmed the facet before any tickets were
  cut. Note a trade-off surfaced to the user: values carrying a `$lambda$0` suffix
  are still the same logical call site, and one location fired from two different
  resources — collapsed into one ticket rather than split.

- **Narrow link per ticket:** the original query plus
  `@transaction.location:"com.faire.shipments.CartsCalculateCartShippingCostEstimationJobHandler.handle"`,
  URL-encoded into an `faire.datadoghq.com/logs?query=...` link with a 30d window.
- **Tickets:** one per location, priority set by volume (the >100k/week locations
  as High, the long tail as Low), each stating only the success criterion (the
  warning for that location drops to zero) and requiring investigation first — no
  fix prescribed.
