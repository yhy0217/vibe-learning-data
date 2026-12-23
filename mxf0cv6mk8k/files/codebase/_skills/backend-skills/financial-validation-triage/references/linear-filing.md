# Linear filing for SQL validator failures

File or link one Linear issue per **root-cause type** after triage. Do not file per
order, alert, or DAG run.

## Target

| Field   | Value                                                                                                        |
| ------- | ------------------------------------------------------------------------------------------------------------ |
| Project | Ledger: SQL Validator Failures (`79c82837-cf9e-4149-b7a3-9be050caff86`)                                      |
| URL     | [ledger-sql-validator-failures](https://linear.app/faire/project/ledger-sql-validator-failures-80d651f82f1d) |
| Team    | Value Platform (`VALP`, `5314221a-273d-46be-ad08-c79cdcfec2e1`)                                              |

Use Linear MCP `list_issues`, `get_issue`, and `save_issue`. If those tools error or are
missing, stop and tell the user Linear MCP must be authorized — do not invent an issue ID.

| Tool                  | Key parameters                                                                                                                   |
| --------------------- | -------------------------------------------------------------------------------------------------------------------------------- |
| `list_issues`         | `project` (project id), `includeArchived: true`, `limit`, `cursor`; optional `query`                                             |
| `get_issue`           | `id` (issue identifier, e.g. `VALP-42`)                                                                                          |
| `save_issue` (create) | `team`, `project`, `title`, `description`, `priority: 2`, `labels: ["Bug", "Financial Events (Product Area)"]`; optional `links` |
| `save_issue` (update) | `id` (issue identifier) and `patch` only — see [Recording a new occurrence](#recording-a-new-occurrence)                         |

Do not use `save_comment` for new occurrences; they go in the issue description's
Occurrences table.

If a parameter name is rejected, read that tool's MCP schema and adjust. Do not guess
alternate names (`project_id`, `projectId`, etc.).

## When to file

After triage, file **one Linear issue per root-cause type** (one-off, systemic, or
self-healed). Lean toward filing.

**File a new issue when** no project issue already owns this **mechanism** (same
code path / skipped listener / missing event type — not merely the same check
name). That includes:

- still failing now
- a **one-off** with a proposed backfill and no systemic path
- **self-healed / does not reproduce in the window you queried** — still file so a
  later recurrence has a ticket. State that window in Reproduction and Impact.

File every new issue as a **High-priority bug** tagged with the Financial Events product area:
`priority: 2` (High) and `labels: ["Bug", "Financial Events (Product Area)"]`. Team stays
Value Platform.

**Do not file a new issue when** an existing project issue (open or Resolved)
already owns this mechanism. Link it in the report and add a row to its Occurrences
table — see [Recording a new occurrence](#recording-a-new-occurrence).

One validator can have several types. Duplicate = same mechanism, not same check
name.

If the duplicate match is **ambiguous**, do not create. Post to Slack
`#pod-value-platform` with the candidate issue URLs, wrap evidence, and the
decision needed. Do not wait on a specific person. Hold create until that thread
decides.

## Duplicate search (required before every create)

1. Call `list_issues` with `project` set to the project id above,
   `includeArchived: true`, and `limit` 50. Paginate with `cursor` until
   `hasNextPage` is false. Include **Resolved** / completed issues.
2. Also search with `query` set to the validator check name, then again with
   distinctive root-cause terms (event type, endpoint, missing field, admin
   action).
3. Treat a candidate as a duplicate when title or body share this validator
   **and** the same mechanism (code path, skipped listener, missing event type,
   etc.). Matching only the check name is not enough.
4. If duplicate:
   - Do **not** call `save_issue` to create.
   - Link the existing issue in the triage report.
   - Record the new occurrence in the issue description per
     [Recording a new occurrence](#recording-a-new-occurrence).
5. If the match is **ambiguous** (could be the same type or a new one): do not
   create. Post to `#pod-value-platform` with candidate identifiers/URLs and wrap
   evidence. Hold until that thread decides.

## New issue

Call `save_issue` with:

- `team`: `Value Platform`
- `project`: `Ledger: SQL Validator Failures` (or the project id)
- `title` and `description` as below
- `priority`: `2` (High)
- `labels`: `["Bug", "Financial Events (Product Area)"]`
- `links`: Slack alert and/or Jira URL when the input had them

Every new issue MUST carry exactly the labels `Bug` and `Financial Events (Product Area)`
— both, and nothing else. Do not add any other `Product Area` label: the group is
single-select, so a second product area cannot coexist with `Financial Events (Product Area)`
and the issue is misrouted.

`Financial Events (Product Area)` (id `7a287abd-10c1-419c-bb3d-63f18fdd5549`) is a child
of the `Product Area` label group synced from `ProductArea.FINANCIAL_EVENTS`; Faire Autobot
routes on it, so the issue is assigned only within Value Platform. If `save_issue` rejects
the label name, pass the id instead, or check it with `list_issue_labels` (`name` is an
exact match) — do not file without it.

Priority is set through `priority`, not a label — there is no priority label in Linear. Leave
assignee unset unless the user names someone. Do not change status.

### Title

Mechanism-first, not token- or alert-first:

```text
<what is wrong> when <trigger>
```

Good: `Missing RETAILER/BRAND_BRAND_ORDER_SHIPPED financial events when an order is moved straight to DELIVERED via admin`

Bad: `retailer_invoice_event_amount_mismatch failed for bo_abc`

### Description

```markdown
Surfaced by `<check name>` (pod `<pod>`, <cadence>, <threshold or completeness rule>).

## Summary

<one short paragraph: mismatch type, mechanism, ledger vs cash if known>

## Reproduction

<Snowflake evidence from Phase 2: sample keys, sums, diffs. If it did not
reproduce, say so and give the exact window queried.>

## Root cause

<code path and why this path produces the validator failure>

## Impact

Window: <start> to <end> (validator SQL wrapped; interval params only).

- Affected row count: ...
- Amount (only if the validator already emits a discrepancy/diff column): ... grouped by currency if present
- Query: wrap of the live validator `.sql` — not a reconstructed fingerprint
- If self-healed: did not reproduce in this window

## Suggested next step

- Backfill: <existing class> — not executed
- Code fix: <file/module> — not written

## Occurrences

| Detected     | Source       | Window queried  | Sample keys             | Affected rows | Abs diff        | Status   |
| ------------ | ------------ | --------------- | ----------------------- | ------------- | --------------- | -------- |
| <YYYY-MM-DD> | [Slack](url) | <start> → <end> | <key1>, <key2>, +N more | <n>           | <abs diff or —> | <status> |
```

Paste the wrapped impact SQL (or a faithful excerpt) into Impact so later
re-runs use the same structure.

### Occurrence row

One row per triaged alert, kept to a single short line:

| Column         | Value                                                                                     |
| -------------- | ----------------------------------------------------------------------------------------- |
| Detected       | Alert or ticket date, `YYYY-MM-DD`                                                        |
| Source         | `[Slack](<url>)`, `[<JIRA-KEY>](<url>)`, or `manual`                                      |
| Window queried | Substituted `data_interval_start` → `data_interval_end`, dates only                       |
| Sample keys    | Up to 3 failing keys, then `+N more`                                                      |
| Affected rows  | Row count from the wrapped validator SQL                                                  |
| Abs diff       | Sum of the validator's own diff column, with currency if selected; `—` when there is none |
| Status         | `still failing`, `self-healed`, or `not reproduced`                                       |

Never put SQL, row dumps, or multi-line notes in a cell.

## Recording a new occurrence

When a duplicate exists (open or Resolved), record the recurrence by editing that issue's
description, not with a comment. Keep the Summary, Reproduction, Root cause, Impact, and
Suggested next step sections as they are; only the Occurrences section changes.

1. Call `get_issue` and read the current description. Build every `patch` anchor from that
   returned text, not from the template above — Linear may normalize table markdown.
2. Every edit is a `save_issue` call with only `id` and `patch` — never `description`,
   `labels`, `priority`, `state`, or `assignee`, which would overwrite human edits or triage
   fields.
3. If a row with the same Source (or the same Detected date and window) is already in the
   table, `replace` that row instead of adding one, so a rerun does not duplicate history.
   Otherwise add the row:
   - **Section exists**: `insert_after` with the anchor set to the `## Occurrences` heading,
     the header row, and the separator row (exactly as returned), inserting the new row so
     the table stays newest first.
   - **Section missing** (issues filed before this table existed): `append` an
     `## Occurrences` section with the header, the new row, and below it a row for the
     original occurrence built from the issue's created date and its Reproduction/Impact
     sections (`—` for anything they do not state). Leave existing comments in place.
4. Keep at most **10 rows** in the visible table. When adding an 11th, move the oldest
   visible row, in the same `patch`, into the collapsible section shown in
   [Older occurrences layout](#older-occurrences-layout), directly below the table. Rows in
   that section stay newest first. Create the section on the first move; afterwards
   `replace` the moved row with an empty string and `insert_after` the
   `+++ Older occurrences` line plus its header and separator.
5. If the live validator SQL changed since the wrap in Impact, add the new wrap at the end of
   the Occurrences section as a collapsible `+++ Query for <Detected> occurrence` block and
   note `validator SQL changed` in the triage report. Otherwise do not repeat the query.
6. If a `patch` anchor no longer matches (someone edited the issue meanwhile), call
   `get_issue` again and rebuild the patch once. If it still fails, stop and report the
   row you meant to add instead of rewriting the description.

Do not change status when a Resolved issue recurs; call out the recurrence in the triage
report instead.

### Older occurrences layout

```markdown
+++ Older occurrences

| Detected     | Source       | Window queried  | Sample keys     | Affected rows | Abs diff        | Status   |
| ------------ | ------------ | --------------- | --------------- | ------------- | --------------- | -------- |
| <YYYY-MM-DD> | [Slack](url) | <start> → <end> | <key1>, +N more | <n>           | <abs diff or —> | <status> |

+++
```

## Report back

The triage report **Linear** section must be exactly one of:

- **Created** `VALP-n` `<url>` — and which kind: still failing, one-off, or self-healed in `<window>`
- **Linked existing** `VALP-n` `<url>` — occurrence row added: yes/no (and whether the issue was Resolved)
- **Held for Slack** — link to the `#pod-value-platform` message; no new issue yet
