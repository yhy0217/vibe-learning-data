---
name: financial-validation-triage
description: >
  Triage a failing SQL validator from the datascience repo's sql_validation financial-events /
  financial-invoice suite — an amount mismatch, missing event, or duplicate event alert posted to
  #pod-value-platform-alerts or a Jira ticket. Use whenever the user pastes such an alert or
  ticket, or asks to investigate a "financial event mismatch", "invoice/event amount mismatch",
  "missing financial event", or similar validator failure — even without naming the check or
  saying "triage", e.g. "brand payout invoice doesn't match the financial events for this order"
  or "why did the retailer invoice validator fire for these brand orders". Covers reproducing the
  mismatch and sizing impact in Snowflake by wrapping the live validator SQL, classifying it,
  distinguishing a one-off data issue from a systemic code gap, and filing or linking a Linear
  issue on Ledger: SQL Validator Failures per root-cause type. Reads both the datascience repo
  (validator definitions) and the backend repo (event/invoice-emitting code).
disable-model-invocation: true
metadata:
  product_area: FINANCIAL_EVENTS
  id: d55b8660-0ac2-416b-bdf2-276e2b5bfd23
  version: 11
---

# Financial Validation Triage

Turn a failing `sql_validation` financial-events/financial-invoice check into a root-caused,
actionable finding: confirm the mismatch is real, classify what kind of mismatch it is, decide
whether it is a one-off data issue or a code gap, size impact by wrapping the validator's own
SQL, and file or link one Linear issue per new root-cause type.

This skill does not write backfills, open PRs, or push fixes — it produces the evidence and a
recommendation, and asks before taking any action that changes data or code. Creating Linear
issues on the Ledger: SQL Validator Failures project, or adding an occurrence row to an existing
one, is in-skill after duplicate search (Phase 5). See `snowflake-investigation` for generic
Snowflake/ECL conventions and [prod-issue-bisect](../prod-issue-bisect/SKILL.md) for the commit-bisection mechanics referenced
in Phase 4.

## Requires both repos

This skill lives in `backend` but every run touches **two repos**: `datascience` (owns the
validator SQL that fired) and `backend` (owns the code that emits the events/invoices being
validated). Confirm both are available before starting:

- **`datascience`** — Phase 1 reads the validator definition and SQL from
  `airflow/dags/sql_validation/definitions/financial_events/**`.
- **`backend`** — Phase 4 reads the emitting/comparing code from the modules listed in
  `references/backend-code-map.md`, and Branch B traces commit history there with `git log`.

Confirm repo access in Phase 1 step 0 before reading files, and use the matching access mode
throughout — do not classify a mismatch or call it "one-off vs. code gap" having read only one
side.

| Repo state          | Read files with                                    | Search with                                |
| ------------------- | -------------------------------------------------- | ------------------------------------------ |
| Checked out locally | `Read`                                             | `Grep` / `Glob`                            |
| Remote only         | `mcp__GitHub_Internal__fetch_github_file_contents` | `mcp__GitHub_Internal__search_github_code` |

Both repos are Faire-internal, so always prefer the `mcp__GitHub_Internal__*` tools. Fall back to
`mcp__github__get_file_contents` / `mcp__github__search_code` only if the internal server is
unavailable, and do not mix the two families in one session.

## Hard boundaries

- **Allowed**: read-only Snowflake queries, reading backend/datascience source and git history,
  reading Jira/Slack/Datadog for context, drafting a triage report, creating Linear issues on
  Ledger: SQL Validator Failures or adding occurrence rows to existing ones after the
  duplicate search in Phase 5,
  and posting to Slack `#pod-value-platform` when a duplicate match is ambiguous.
- **Never**: run a backfill, open a PR, edit financial-events/invoices code, or post to Slack/Jira
  except `#pod-value-platform` for that ambiguous-duplicate case.
- **Never** reconstruct impact (row counts or $) from emission logic, a hypothesized fingerprint
  query, or a copied diff formula from another check. Impact is an aggregate over the wrapped
  live validator SQL — see `references/snowflake-queries.md`.
- **Never** treat a mismatch as "tolerance noise" without checking the validator's own threshold
  (see `references/validator-index.md`) — a diff under threshold wouldn't have fired at all.

## Inputs this skill expects

Any of:

- A Slack alert from `#pod-value-platform-alerts` (or another `sql_validation` channel) — extract
  the check name (task/DAG id), sample rows, and count from the message.
- A Jira ticket with an `idempotence_key` matching `<dag_id>|<run_id>|<task_id>`.
- A raw ask with a check name or table (e.g. "brand_payout_invoice_event_amount_mismatch") and/or
  a list of affected keys (brand_order_token, payment_token, etc.).

If given only a vague symptom ("financial events look wrong for order X"), ask which validator
fired, or search `references/validator-index.md` for the check whose target table/description
matches, before proceeding.

## Phase 1 — Identify the validator

0. **Confirm repo access.** Before reading any files, determine which of `datascience` and
   `backend` are available locally (`ls` or `Glob` on the expected checkout paths). Use the
   tool families in the table under "Requires both repos" for that repo for the rest of the
   run. If a repo is missing locally and MCP cannot reach it either, stop and tell the user
   which repo is unavailable. Do not mix `mcp__GitHub_Internal__*` with `mcp__github__*` in
   one session.
1. Locate the validator definition in the datascience repo:
   `airflow/dags/sql_validation/definitions/financial_events/<pod>/__init__.py` (the `Validator`
   entry) and its SQL at `.../sql/<check>.sql`.
2. Read the validator SQL in full from the live file — `references/validator-index.md` is a
   snapshot for orientation only, never a substitute for the real SQL and threshold. Note:
   - The **failure condition** (a diff threshold, or a `LEFT JOIN ... IS NULL` completeness check).
   - The **data_interval window** the validator ran over (`{{ data_interval_start }}` /
     `{{ data_interval_end }}`) — this is only the window IT scanned, not necessarily when the
     underlying records were created.
   - The **grain** of the output (the failing key: brand_order_token, payment_token, ir_token…).
   - Any **discrepancy / diff column** the final SELECT already emits (the quantity compared
     to the threshold). Phase 4 may sum only that column. Gross amounts (invoice, event,
     payment) are not impact.

## Phase 2 — Reproduce in Snowflake

Re-run the validator's own SQL wrapped as a CTE/subquery, filtered down to the specific failing
key(s) from the alert, using whichever Snowflake SQL query tool is available in your environment
(e.g. a Snowflake MCP server's query tool). If no Snowflake tool is available, stop and tell the
user Snowflake access must be configured. Substitute interval params and add a grain-key filter
only — do not rewrite the logic from scratch.

- If the mismatch **no longer reproduces** (e.g. a late-arriving event since backfilled the gap),
  say so plainly and check whether it's still failing as of the _validator's_ last run — it may
  already be self-healed. Still file or link in Phase 5; record the window you queried.
- If it reproduces, pull the source rows for **this validator's grain** (brand order,
  payment, IR, return, membership, etc.) — every matching event/invoice/item/source row,
  not just the aggregate — so Phase 3 can classify. Do not default to brand-order dumps
  when the grain is something else. See `references/snowflake-queries.md`.
- Query templates for this are in `references/snowflake-queries.md`.

## Phase 3 — Classify the mismatch

Using the raw rows from Phase 2, bucket the failure into one of:

1. **Amount mismatch** — events/invoices exist on both sides but the signed sums disagree. Check:
   currency mismatch, a missing/extra event item, a sign-convention error (wrong `inverse_sign` /
   `DEBT_DIRECTION` interpretation), a rounding/currency-conversion difference, or a legitimate
   value that's simply outside the validator's tolerance (rare — tolerances already account for
   rounding, so don't default to this explanation).
2. **Missing event/invoice** — the source-of-truth side has a record with no counterpart at all
   (`LEFT JOIN` producing NULL). Check whether the emitting code path was ever invoked (consumer
   skipped, listener not registered for this order type, job never enqueued) vs. invoked but
   failed partway (exception swallowed, idempotence check short-circuited).
3. **Duplicate/extra event** — more financial events exist than expected for a given
   idempotence key (e.g. the `issue_reports` completeness check's `COUNT(...) <> 1`). Check for a
   retried job without idempotence, or two code paths both emitting the same event.
4. **Timing artifact** — the compared record legitimately existed only outside the validator's
   scan window relative to its counterpart (e.g. event landed a few seconds after the invoice
   inside the same interval boundary) — confirm this isn't systemic before dismissing.

State which bucket applies and why, citing the specific rows.

## Phase 4 — One-off vs. systemic code gap

Search the backend repo for the code that produces/consumes the side of the mismatch that's
wrong (missing, duplicate, or miscalculated). Use `references/backend-code-map.md` to jump
straight to the owning module instead of searching broadly — it maps validator pods to backend
packages (financial event emission, financial invoice publishing/comparison, consumers). Search
using the access mode from Phase 1 step 0: `Grep`/`Glob` over the code map's paths if
`backend` is local, otherwise `mcp__GitHub_Internal__search_github_code` scoped to the
`backend` repo and those same paths.

- **Read the emission/comparison code path** for the specific event type or invoice type
  involved. Is there a code branch that would produce exactly this symptom given the order/
  payment state you saw in Phase 2 (e.g. a state transition the emitter doesn't handle, a
  condition under which the listener is skipped)?
- **Check how many other keys are affected right now.** Wrap the full validator SQL (do not
  rewrite it) over a wider window in Snowflake by substituting only the interval params (see
  `references/snowflake-queries.md`) to see if this is an isolated key or part of a cluster. A
  single affected key with no reproducible code path is the strongest signal for "one-off"; a
  cluster sharing a state/order-type/date range is the strongest signal for "code gap."

### Branch A: One-off data issue

If you cannot find a code path that would systemically reproduce this, and the affected key count
is small/isolated:

- State this conclusion and the evidence for it.
- Look for an existing backfill class in the owning module that reissues/corrects the missing or
  wrong event, and suggest reusing or extending it rather than writing a new one from scratch.
  Backfill layout differs per package — some keep a `backfills/` subpackage, others put backfill
  classes directly alongside the emitters — so do not assume a path.
  `references/backend-code-map.md` gives the layout per package. Search the owning package using
  the access mode from Phase 1 step 0: `Glob` with `**/*Backfill*.kt` scoped to that path if
  `backend` is local, or `mcp__GitHub_Internal__search_github_code` with query `Backfill` and
  that path if remote. Confirm against the live tree — completed backfills are deleted and the
  code map may be stale. Do not write or run the backfill — propose it and ask before
  proceeding, per the hard boundaries above.

### Branch B: Systemic code gap

If a code path clearly explains the symptom, or the cluster of affected keys shares a common
trigger:

1. **Find when it started.** Wrap the validator SQL over Snowflake data in progressively earlier
   windows (substitute `data_interval_*` only) to bracket the first affected record — see
   `references/snowflake-queries.md` for the bisecting-window pattern.
2. **Trace to a commit.** Once you have an approximate start date/time, use `git log` on the
   owning backend file(s) (from `references/backend-code-map.md`) around that window, or read
   and follow [prod-issue-bisect](../prod-issue-bisect/SKILL.md) with the narrowed SHA range and the symptom description if the
   window is wide or the diff isn't obviously the cause.
3. **Size the impact.** Wrap the full live validator SQL from the suspected start date to now
   (interval params only). Report affected row count and date range from that wrap. Sum
   `ABS(<diff_column>)` only when the validator already SELECTs an explicit discrepancy/diff
   column — not invoice amount, event amount, or any other gross value. Group by currency
   only when the validator already selects currency. Do not reconstruct a dollar figure from
   invoice vs event math, a fingerprint of the suspected trigger, or a formula copied from
   another check. State the substituted window and note if some rows may have since
   self-healed.

A fingerprint query that encodes the suspected trigger (order state, endpoint, missing
idempotence token) may support the root-cause write-up. Label it as the root-cause population,
never as the impact number.

## Phase 5 — File or link a Linear issue

After the triage report is drafted, follow `references/linear-filing.md`. Lean toward
filing. Search the project first.

- **New mechanism** (still failing, one-off, or self-healed in the queried window):
  `save_issue` on Ledger: SQL Validator Failures / Value Platform, as a High-priority bug:
  `priority: 2` (High) and
  `labels: ["Bug", "Financial Events (Product Area)"]`.
- **Existing mechanism** (open or Resolved): do not create or comment; link it and add a row to
  the Occurrences history table in its description with `save_issue` (`id` + `patch`).
- **Ambiguous duplicate**: do not create. Post to Slack `#pod-value-platform` with
  candidates and evidence; hold until that thread decides.

## Report structure

Always close with this template (fill in only the sections that apply to the branch taken):

```text
## Financial Validation Triage: <check name>

**Verdict**: [reproduced / not reproduced] — [one-off data issue / systemic code gap / self-healed]

### Validator
- Pod / table / cadence / threshold: ...
- Affected key(s) from the alert: ...

### Reproduction
- Snowflake evidence (rows, sums, diffs): ...

### Classification
- Mismatch type: amount mismatch / missing event / duplicate event / timing artifact
- Why: ...

### Root cause
- One-off: ... OR
- Code gap: <file:line>, introduced ~<date/commit>, because ...

### Impact
- Window (substituted data_interval_* only): ...
- Affected key count and date range from the wrapped validator SQL: ...
- Amount (only if the validator already emits a discrepancy/diff column): ...
- Wrapped query used: ...

### Suggested next step
- Backfill: point at <existing backfill class> to reuse/extend — NOT executed, awaiting confirmation
- Code fix: point at <file/module> — NOT written, awaiting confirmation
- No action: self-healed / within expected tolerance

### Linear
- Created <VALP-n> <url> (still failing | one-off | self-healed in <window>)
  OR linked existing <VALP-n> <url> (occurrence row added: yes/no; was Resolved: yes/no)
  OR held for Slack: <#pod-value-platform message>

### Open questions
- ...
```

## References

- `references/validator-index.md` — every known pod/check under `sql_validation/definitions/financial_events/`, its target table, threshold/completeness logic, and notifier channel.
- `references/snowflake-queries.md` — wrap-the-validator templates for reproduction, cluster, window-bisect, and impact sizing.
- `references/backend-code-map.md` — backend module map from validator pod to owning package, plus existing backfill classes to reuse.
- `references/linear-filing.md` — Ledger: SQL Validator Failures project, duplicate search, when to file, issue title/body, and the occurrence history table.
