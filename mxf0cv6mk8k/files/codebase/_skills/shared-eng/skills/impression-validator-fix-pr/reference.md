# Reference: implementing Impression Validator fixes

Worked examples and mechanics for closing an impression-validator gap once the root cause (or a
low-traffic classification) is known. Fixes land in whichever repo emits the event (often a client
repo — most regressions are client-side; sometimes the backend) or in `Faire/datascience` for a
threshold tune. This skill intentionally does not hard-code file paths (they drift) — discover them
in the live repo and match the example closest to your case.

## Worked examples

- **Path A — client code fix** (`FD-351559`, web `save_to_board` legacy↔revamp mismatch on `BOARDS`):
  the revamped web logging over-emitted events vs. legacy. Fixed in the client, `Faire/frontend#72807`
  — a draft PR on the frontend, review routed to the surface's author. Path A is not backend-only.

- **Path B — datascience threshold tune** (`FD-353828`, Android `BOARDS` /
  `missing_surface_view_id`): 24 failing / 1,174 total = 2.04%. It only tripped because `BOARDS` is
  low-volume — the same empty `surface_view_id` occurs across Android surfaces at ~0.3–0.5%, under
  threshold everywhere else. Fix: add/raise a **minimum-volume gate** (alert only above ~N events for
  a slice) or exclude the low-traffic slice in the Check SQL, then verify in Snowflake that the slice
  no longer trips and genuinely-failing surfaces still do. Example prior threshold PR:
  `Faire/datascience#43702`. **Gotcha:** the value was an empty string, not `NULL` — match the
  check's `IS NULL OR = ''` semantics.

## Path B mechanics — tuning the Check SQL

Open the ticket's **Check SQL** link (`Faire/datascience`,
`airflow/dags/sql_validation/definitions/<pod_area>/<entity>/sql/<check>.sql`) and find the guard the
slice trips:

- a **minimum-volume gate** — e.g. only alert when `total_events >= N`; raise `N` (or add one).
- a **discrepancy-% threshold** (for `*_match_*` checks) — e.g. `discrepancy_pct > X`; tighten `X`.
- an **allow-list / exclusion** of surfaces/containers — add the specific low-traffic slice.

`<100` events is only a rule of thumb — checks set their **own** thresholds and often scale them by
event volume per container/surface, so read the real cutoff from the Check SQL and match how existing
thresholds/exclusions in that file are written. Never widen a threshold to silence a real regression.

## Watch for guard tests (Path A)

Fields with constrained values are often protected by naming-convention or schema tests (e.g. an enum
value must be prefixed with a valid surface name). If the root-cause report flags such a constraint,
satisfy it and run that test locally before pushing — these commonly fail CI.

## Draft PR + confirming the fix

- Open the PR as a **draft** on the relevant repo (emitting repo for Path A, `Faire/datascience` for
  Path B); the automation does not merge. Link the Jira ticket (and, for Path A, the introducing PR).
- Verification is code-only for Path A (unit tests incl. any guard test, green CI); for Path B, the
  Snowflake re-check above. Note in the PR + ticket comment that the validator should clear once the
  fix deploys and new events carry the field.
