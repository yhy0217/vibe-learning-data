---
name: impression-validator-fix-pr
description: >
  Use when a logging validator failure from the sql_validation_daily DAG has been diagnosed and
  needs a fix opened as a draft PR — either a confirmed code regression in the emitting repo, or a
  low-traffic/spoofed slice that needs its threshold tuned in the datascience Check SQL. E.g.
  "implement the fix for this impression validator ticket", "open a draft PR for this logging
  regression", "tune the threshold on this validator". Step 3 of 3, after
  triage-impression-validator-surfaces and impression-validator-root-cause-analysis.
metadata:
  id: 7827a6c0-c29f-49eb-8833-95518997f762
  version: 2
  product_area: PRODUCT_TILE
---

# Implement and draft the fix PR for a logging validator regression

This is **step 3 of a three-skill workflow** for event-logging data-quality alerts ("impression
validator" in these skill names is historical — the workflow covers every logging check in
`sql_validation_daily`):

1. `triage-impression-validator-surfaces` — finds the affected surfaces/containers and missing field.
2. `impression-validator-root-cause-analysis` — finds the introducing PR and the exact gap.
3. **impression-validator-fix-pr** (this skill) — implement the fix, open a draft PR, and report
   back on the ticket.

This skill handles two fix flavors, depending on how step 1 classified the failure:

- **Real regression** (has a root cause from step 2) → fix the emitting code, draft PR on the
  emitting repo (Path A).
- **Low-traffic / spoofed false positive** (classified in step 1, skips step 2) → tune the linked
  datascience Check SQL, draft PR on `Faire/datascience` (Path B).

Do not invent a code fix without a confirmed root cause, and do not widen a threshold to silence a
real regression — Path B is only for slices step 1 established are genuinely low-traffic/spoofed and
eligible for a monitor configuration change.

This skill runs as a **Jira automation**: the deliverable is a **comment on the ticket** that
presents the analysis together with a **draft PR** on the relevant repo (see Output). It opens the
PR as a draft so a human owner reviews and finishes it — the automation does not merge.

## Prerequisites

- **Write access to the repo you'll draft the PR against** — the emitting repo (`Faire/backend` or a
  client repo) for Path A, or `Faire/datascience` for Path B — via a **GitHub MCP** server or a local
  checkout. Without it, produce the diagnosis + proposed change in the ticket comment and flag that
  the PR still needs to be opened.

## Inputs you need

- **Path A (real regression):** the **root-cause location** (file/function) and **specific gap** from
  step 2, the **introducing PR** (number, author, reviewers) for routing review, and any
  **constraints** to respect (naming-convention/schema guard tests, allowlist intake, etc.).
- **Path B (low-traffic/spoofed):** the affected surface/container + failing count/% from step 1, and
  the linked **Check SQL** (the ticket's Check SQL link, in `Faire/datascience`), plus the
  recurrence history and proposed guard-validation evidence from the monitor-configuration change
  gate.

## Confidence gate

Only **auto-draft a code fix (Path A) when step 2's root-cause confidence is high.** At medium/low
confidence, don't write speculative code — post the diagnosis to the ticket and recommend a human
implement it. Path B (threshold tune) requires step 1's low-traffic classification **and** a passed
monitor-configuration change gate: the same slice must have failed in at least **three independent
monitor runs within 14 days**, have no regression evidence, and have a narrowly scoped rule validated
against representative real failures. If a slice is borderline or has fewer than three failures, post
the evidence and reassessment date but do not open a monitor-change PR. The check owner must approve
the change, and do not request another configuration change for the same check within **30 days**
unless a new failure mode is separately evidenced. When in doubt, diagnose and hand off rather than
draft.

## Workflow

### Phase 1 — Implement the fix

#### Path A — Real regression: fix the emitting code

Apply the change that makes the required field non-null for the affected surface, following the
specifics in the root-cause report (see `reference.md` for the general patterns). Match the fix to
the failure reason:

- **Missing surface/container field** — add the new surface or event name to the mapping/converter
  that derives the field, and add any missing enum value it depends on.
- **Missing identifier** (e.g. `request_id`, a data-fetch id) — thread the identifier through the new
  surface's impression-recording path, establishing it at the request entry point if needed.
- **Missing client context** (e.g. context / visit id) — pass the attribution context into the new
  component's impression recording, and confirm the backend response carries the field.
- **Mismatch check** — add the surface to the matching allowlist (coordinate with its owner) or fix
  the client to emit the matching events.

Discover the concrete files/symbols in the live emitting repo rather than assuming names. If the
root-cause report flags a guard test (e.g. an enum naming-convention or schema test), satisfy it.
Keep the change minimal and scoped to the identified gap. Do not refactor unrelated code.

#### Path B — Low-traffic / spoofed: tune the datascience Check SQL

When step 1 classified the failing slice as spoofed / low-traffic (roughly <100 events, or under the
check's own threshold) **and the monitor-configuration change gate passed**, the failure is a monitor
false positive, not app code — adjust the linked check so the low-volume slice no longer trips it
(see `reference.md` for details):

1. Open the linked **Check SQL** in `Faire/datascience` (the ticket's Check SQL link),
   `airflow/dags/sql_validation/definitions/<pod_area>/<entity>/sql/<check>.sql`.
2. Find the guard the row trips: usually a **minimum-volume gate** (e.g. `HAVING total_events >= N`),
   a **discrepancy-% threshold**, or an **allow-list / exclusion** of surfaces or containers.
3. Make the minimal change that clears the recurring low-traffic slice — prefer a per-slice
   minimum-volume gate or specific documented exclusion over a global threshold increase or broad
   mute. Match how existing entries are written.
4. **Coordinate with the check owner** (the "Check author" on the ticket, e.g. via the ticket comment
   / `#discovery-logging`) — thresholds are Discovery's call, so the PR is a draft for their sign-off.

Only tune when step 1 established the slice is genuinely low-traffic/spoofed and the recurrence,
validation, owner-approval, and 30-day cooldown requirements passed. Never widen a threshold to
silence a real regression.

### Phase 2 — Verify and get CI green

- **Path A:** build and run the **relevant unit tests** for the files you touched, including any
  naming-convention / converter / schema guard tests that protect the field you changed. Ensure CI is
  green before requesting review.
- **Path B:** re-run the check's logic (or the impact query) in Snowflake with the proposed
  threshold/allow-list applied to confirm the recurring low-traffic slice no longer trips it — and
  that representative real failing surfaces still would. Capture the query link, three-run/14-day
  recurrence evidence, and check-owner approval for the ticket comment.

### Phase 3 — Open a draft PR and report back on the ticket

1. Open a **draft** PR against the relevant repo — the emitting repo (usually `Faire/backend`) for
   Path A, or `Faire/datascience` for Path B — with a description that links the Jira ticket and
   names the affected surface(s)/field. Keep it a draft — a human owner reviews and marks it ready;
   the automation does not merge.
2. **Route review** to the right owners: Path A → the introducing PR's author and reviewers (most
   context on the surface); Path B → the check author / Discovery (thresholds are their call).
3. **Post a comment on the Jira ticket** (via the Jira/Atlassian MCP or the automation's comment
   action) combining the analysis and the draft PR, using the template below. Name owners in plain
   text only — **do not `@`-mention/tag anyone in the comment**. If step 2 already posted a
   root-cause comment, prefer updating it (`update_jira_comment`) rather than adding a second one.

## Jira comment format (the deliverable)

Post a comment shaped like this — the root-cause analysis followed by the draft PR:

```markdown
**Impression Validator triage — <check name> (<table> / <failure reason>)**

**Root cause**

- Affected surface(s): <path/surface> (<platform>)
- Missing field: <field>
- Classification: real regression — <failing count/% and Snowflake run link from step 1>
- Introduced by: <#introducing PR> (author: <name>) — <one-line description of the gap>
- Location: <file/function or mapping> in <repo>

**Proposed fix — draft PR**

- Draft PR: <link to the draft PR>
- Change: <one-line summary, e.g. register <surface/event> in the mapping that derives <field> and
  add the missing enum value>
- Guard tests satisfied: <naming-convention / schema test, or "n/a">
- Validation: <unit tests run / CI status>

_Automated triage. The PR is a **draft** for the introducing PR's author and reviewers to review and
finish; the validator/monitor should clear once it deploys and new events carry <field>._
```

**Do not `@`-mention or tag individuals in the ticket comment.** Name the relevant owner in plain
text (e.g. "author: Jane Doe", "check author: John Roe") for context only — routing review happens on
the PR, not by tagging people on the Jira ticket.

Adapt to the path: for **Path B (low-traffic tune)** the "Proposed fix" section links the draft PR on
`Faire/datascience` and describes the threshold/allow-list change (with the Snowflake link showing the
slice no longer trips the check), and review is routed to the check author instead of the introducing
PR's author. Impersonation-only slices get a monitor-mute note instead of a PR.

## Output

A **draft PR** on the relevant repo — the emitting repo (code fix, CI green) for a real regression,
or `Faire/datascience` (threshold/allow-list tune) for a low-traffic false positive — plus a **Jira
ticket comment** combining the analysis and a link to that draft PR (per the template above), with
review routed to the right owner (the introducing PR's author for code fixes, the check author for
threshold tunes). The automation stops at a draft — a human takes it from review to merge.
