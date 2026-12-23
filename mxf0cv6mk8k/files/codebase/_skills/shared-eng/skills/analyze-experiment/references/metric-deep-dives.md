# Metric-Level Deep Dives (Phase 5.7)

Mandatory **data-backed packet** for every **down** in-scope decision metric **before**
outcome classification and hypothesis scoring. See `workflow-phases.md` Phase 5.7 and the
`run_metric_deep_dives` operation in `faire_xp_analyze`.

## Purpose

- Turn Eppo’s top-line lift into a **factual story**: numerator vs denominator vs rate,
  per-arm counts, and whether tracking volume supports the read.
- Produce stable **`evidence_id`s** so `collect_hypothesis_evidence` / `generate_hypotheses`
  can require: **no HIGH on a down-metric explanation without citing a metric deep-dive id**.

## When to run

After `lookup_metric_definitions`, `validate_metric_tracking`, and loading `raw_results`
from `resolve_experiment_identity`. **Before** `validate_mechanism_chain` and
`classify_outcome_shape`.

## Which metrics get an entry

Phase 5.7 runs **before** `classify_outcome_shape`, so use **pre-classification** triggers
below (do not wait for a final `outcome_shape`). A metric qualifies when it is **in scope**
and a **primary**, **guardrail**, or intended **mechanism chain** metric, and matches **any**
trigger. Apply polarity before comparing lifts and CI bounds.

**Always:** emit one row for every in-scope metric with `tracking_validation.status:
tracking_gap` — regardless of lift.

| Trigger ID               | Condition (after polarity)                                                                                                                                                                                                     |
| ------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `stat_sig_bad`           | `statisticallySignificant == true` **and** the lift is bad for the metric (`higher_is_better` / `score_higher_is_better`: negative lift; `lower_is_better`: positive lift).                                                    |
| `material_negative_flat` | **Not** required to be stat-sig. `higher_is_better` / `score_higher_is_better`: `percentChange ≤ -1%` **or** `confidenceIntervalLower ≤ -3%`. `lower_is_better`: `percentChange ≥ +1%` **or** `confidenceIntervalUpper ≥ +3%`. |

Emit when **`stat_sig_bad` OR `material_negative_flat`** (or `tracking_gap` above). This
covers `STAT_SIG_DOWN` / `TRADEOFF` / `MIXED` (via `stat_sig_bad`), and `FLAT` /
`DIRECTIONAL` / early reads (via `material_negative_flat` without waiting for significance).

**Why these thresholds:** ±1% point and ±3% on the bad CI bound catch meaningful pain and
wide-CI downside tails that still deserve a Snowflake-backed story before the readout ships.

If **no** metric matches (and no `tracking_gap` rows), emit `metric_deep_dives: []`.

## Snowflake applicability

| Case                                                      | Action                                                                                                                                              |
| --------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------- |
| Discrete event-backed metric with resolvable `event_name` | Run decomposition SQL (below). Set `snowflake_applicable: true`.                                                                                    |
| `tracking_validation.status: tracking_gap`                | Still emit row; set `metric_moved_because: tracking_gap`, `reliability_flags` includes `tracking_gap`. Snowflake may still show numerator collapse. |
| RUM **score** metrics (UPLT/CLS/INP **Score**)            | Set `snowflake_applicable: false`, `snowflake_skip_reason: rum_score_metric_use_datadog`. Add optional Datadog blob id if run in this phase.        |
| Composite / SQL numerator not isolatable in-window        | Set `snowflake_applicable: false`, `snowflake_skip_reason: composite_or_unmapped` and explain in `data_story`.                                      |

## Schema (`metric_deep_dives[]`)

Each element:

```yaml
metric_name: string
metric_id: string | number
role: primary | guardrail | mechanism
polarity: higher_is_better | lower_is_better | score_higher_is_better | unknown
eppo_read:
  lift_pct: number | null
  ci_lower_pct: number | null
  ci_upper_pct: number | null
  p_value: number | null
  significant: boolean | null
  cuped_applied: true | false | unknown
  assignment_count_control: number | null
  assignment_count_treatment: number | null
metric_definition:
  definition_path: string | null
  event_name: string | null
  numerator_summary: string
  denominator_summary: string | null
  source_tables: [string]
  owning_team: string | null
  last_modified: string | null
snowflake_decomposition:
  applicable: boolean
  skip_reason: string | null
  evidence_id: string # required when applicable; stable id e.g. mdd-<metric>-sf-001
  raw_result_id: string | null
  query_summary: string
  per_arm:
    control:
      assigned_subjects: number | null
      total_events: number | null
      distinct_eventers: number | null
      numerator: number | null
      denominator: number | null
      rate: number | null
    treatment:
      assigned_subjects: number | null
      total_events: number | null
      distinct_eventers: number | null
      numerator: number | null
      denominator: number | null
      rate: number | null
  treatment_vs_control_delta: string
tracking_evidence:
  evidence_id: string # e.g. mdd-<metric>-trk-embed
  status: ok | tracking_gap | inconclusive
  event_per_assignment_ratio_by_arm:
    control: number | null
    treatment: number | null
  call_site_count: number | null
reliability_flags: [string]
metric_moved_because: numerator_down | denominator_up | both_moved | outlier_driven | tracking_gap | rate_down_unknown | unknown
data_story: string # 1–3 factual sentences, no causal product claims
optional_surface_evidence:
  tool: posthog:run_hogql_query | datadog:get_datadog_event_aggregation | null
  evidence_id: string | null
  raw_result_id: string | null
  summary: string | null
```

`reliability_flags` may include: `wide_ci`, `low_base_rate`, `definition_changed_in_window`,
`cure_truncated` (from Phase 2 warnings), `composite_inconclusive`, `outlier_concentration`.

## SQL templates (adapt identifiers)

Use `analysis_scope.subject_type` to pick join keys (`retailer_token`, `user_token`,
`session_token`, `visitor_token`). Use `setting_name` and experiment window from Eppo.

### A) Event volume + distinct eventers (extends `tracking-integrity.md` Step 3)

Per arm: assignments, total events, distinct eventers, `events_per_assignment`.

### B) Numerator proxy from events

When the metric is a **count of events** and the definition maps 1:1 to `event_key`, use the
same event stream as numerator proxy:

- `numerator` ≈ count of qualifying events per arm in window.
- `denominator` = assigned subjects with exposure if defined; else assignments.

### C) Ratio metric

Report **three** arms-side facts: numerator, denominator, computed rate — and which leg
moved vs control.

### D) GMV / value metrics

When the SQL definition references order/GMV facts tables, run a lightweight per-arm sum /
count and flag **top-decile concentration** if a small share of orders drives the delta
(`outlier_concentration` in `reliability_flags`).

## Linking to hypotheses

- `metric_deep_dives[].snowflake_decomposition.evidence_id` and
  `tracking_evidence.evidence_id` must be listed under
  `hypothesis_evidence[<name>].metric_deep_dive_evidence_ids` for any hypothesis that
  explains **that** metric’s movement.
- `generate_hypotheses`: **HIGH** on such a hypothesis requires those ids **and**
  hypothesis-specific tool ids per `evidence-collection.md`.
