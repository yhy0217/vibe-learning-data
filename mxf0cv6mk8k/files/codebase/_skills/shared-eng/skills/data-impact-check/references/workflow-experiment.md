# Workflow — Experiment mode

Features are frequently **ramped via the experiment-platform UI**, decoupled from —
and sometimes hours before or after — the PR that merges the code. The actual ramped
% is set in the UI and often differs from any number written in a PR. A PR-only check
structurally misses this. This workflow targets the ramp itself.

## When to run

- Someone is about to launch/ramp an XP that touches signup / onboarding / session /
  event logging / retailer identity, OR
- PR mode found an experiment-gated change (the XP definition or rollout PR).

## 1. Identify what the XP changes

From the XP name, definition PR, and rollout PR, establish:

- Which user-facing/server flow it alters (does it introduce a pending state, reorder
  signup steps, defer retailer creation/promotion, change session token timing?).
- Which population + rollout % (and note: **stated % in a PR often != actual ramped %**;
  the ramp is set in the experiment platform UI, not the code).

## 2. Map to the impact cards

Run the same card-matching as PR mode (`workflow-pr.md` steps 2–3). The key question:
**does the treatment arm change when/whether `user_retailer_id` attaches to a new
signup's early events, or when a RETAILER row/`created_at` exists?** If the
answer is only "the treatment uses a pending-retailer flow," that is a
candidate HIGH, not HIGH+high — current `visits_fill` uses `ignore nulls`, so
early NULL ids do not poison a visit that later attaches. Confirm with
`references/high-confidence-confirmation.md`.

If the XP is **already assigning** in production, prefer arm-vs-arm on the
gated metric (`scratch_metrics.raw_assignments` ⋈ the readiness features)
over a code-level inference. A rollout PR that lands after the UI has been at
100% for days is a measurement problem.

(Backtest run mode: use the **ramp date** as `TS` and pin downstream code to it per
SKILL.md "Run mode" / `workflow-pr.md` step 1. Live mode: read latest.)

## 3. Emphasize ramp-specific risks in the report

- The blast radius scales with the **ramp %**, and the ramp is adjustable in real time
  independent of any merge — so "the PR looked small / said 10%" is not reassurance.
- Behavioral data effects are **volume-dependent** and won't show in staging (employee-
  only traffic, wiped sandbox analytics). Call this out.
- Recommend: notify the downstream owners from the cards **before ramping past a small
  %** — **primary:** paste into `#data-alerts-retailer-growth` and @ the current
  RG DS on-call (PagerDuty `PTMH80H`); **fallback:** `@daniel.gleason` (do not DM
  the DRI first); plus any directly-impacted table owner. Faire Review cannot post
  to Slack itself. Suggest starting the ramp small and watching the LTV readiness
  gate (`perc_has_engagement`) for the treatment cohort.

## 4. Report

Use the output contract in `SKILL.md`; set Risk based on the treatment-arm mechanism,
and always fill "Why this might not fire in staging / per-PR CI" (ramp, volume-
dependence, stated-vs-actual %).
