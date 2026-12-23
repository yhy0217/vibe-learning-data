# Workflow Phases

Use this reference after reading `../SKILL.md`. The main skill defines the contract; this
file contains the detailed phase mechanics.

## Phase 2: Pre-Analysis Sanity Checks

Run **gating checks 1, 3–6, and 8** before interpreting metrics. If any
gating check fails, stop and emit `outcome_shape: SANITY_FAIL`. **Checks 2 and
7 are warnings / decision limitations** — populate `sanity_check_warnings` but
do not emit `SANITY_FAIL` for either alone. Underpower affects whether the
track permits a call; it does not make otherwise valid observations corrupt.

| #   | Gating? | Check                   | Method                                                                                                                                                                                                                                                                         | Failure / warning code                                     |
| --- | ------- | ----------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | ---------------------------------------------------------- |
| 1   | Yes     | Assignments exist       | Every variation's `assignmentCount` > 0.                                                                                                                                                                                                                                       | `assignments_zero`                                         |
| 2   | No      | Sample / power status   | Compare `min(assignmentCount)` with the pre-registered MDE / precision target when known. Record `underpowered_sample` and feed `readiness_assessment`; never use the ≥1000 heuristic as proof that a null is powered.                                                         | `underpowered_sample` (warning)                            |
| 3   | Yes     | No SRM                  | Assignment ratios match FSL bucket ratios within ±2pp.                                                                                                                                                                                                                         | `srm_detected`                                             |
| 4   | Yes     | Instrumentation healthy | No event-schema or metric-definition PRs merged in-window; cross-check `eventName` from `search_eppo_metric` vs GitHub history.                                                                                                                                                | `tracking_change_in_window`                                |
| 5   | Yes     | No confounding launch   | No overlapping XP on same audience/surface in-window (`search_eppo_experiments` + GitHub).                                                                                                                                                                                     | `confounding_xp`                                           |
| 6   | Yes     | Eppo metric freshness   | Latest metric refresh in Eppo payload/metadata is **≤ ~2 calendar days** behind the expected refresh boundary: `min(analysis cutoff, actual assignment end)` (2-day lookback silently drops broken upstream pipelines — see `eppo-metric-conventions.md`).                     | `stale_eppo_metrics`                                       |
| 7   | No      | Curing-window awareness | If metric curing/attribution **>** Eppo lookback (e.g. ads orders curing up to 14d), warn `cure_truncated` + affected metric names; downstream mark those metrics **inconclusive** for strict in-window decisions unless refreshed post-cure.                                  | `cure_truncated` (warning JSON in `sanity_check_warnings`) |
| 8   | Yes     | Under-bucketing         | **Distinct from SRM.** Snowflake: compare distinct assigned subjects in `analytics.kinesis.setting_assignments` for this `setting_name` in-window vs subjects firing the **raw bucketing event** in-window. If ≫5% of eligible eventers never receive assignment, fail gating. | `under_bucketing_detected`                                 |

MDE means Minimum Detectable Effect, the effect size the experiment was powered to detect.
Use `discovery-decision-rules.md` to decide whether an underpowered result must
extend, escalate, or can still be called through a valid sequential result.

## Phase 3: Locate Implementation Code

Use `setting_name` as the search anchor across `Faire/frontend`, `Faire/backend`,
`Faire/ios`, and `Faire/android`. Capture rollout PRs as `(repo, pr_number, pr_url,
files_touched)`. If an FSL file exists under
`packages/*-settings-fsl/src/<SETTING_NAME>.fsl.ts`, fetch it and capture production
`trafficBps` and targeting filters.

For each rollout PR, also fetch the **full diff** via
`github-remote:fetch_github_pull_request`. Phase 7 enrichment (see
`code-grounded-hypotheses.md`) needs the added/removed lines, not just the file
list, in order to grep for locale conditionals, removed `track()` calls,
async/lazy paths, and removed components. Cache the diff alongside
`implementation_prs` for downstream phases.

## Phase 4: Derive Analysis Scope

Before interpreting metrics, capture:

- `platform`: web, mweb, ios, android, backend, or cross-platform.
- `surface`: the product surface changed by treatment.
- `audience`: entity, geo, login state, lifecycle segment, and device/platform limits.
- `assignment_event`: where assignment is recorded; broad assignment can dilute effects.
- `track`: `STANDARD`, `DNH`, `CONTROLLED_ROLLOUT`, or `UNKNOWN`. Resolve from
  the pre-registered XP doc first, then Eppo protocol / metadata. Never infer
  track from the observed result.
- `track_source`: `notion_prd`, `eppo_protocol`, `eppo_metadata`, or `unknown`.
- `pod_name` and `xp_tier` (`1`, `2`, `3`, or `unknown`) for the review template.
- `user_visible_treatment`: `true`, `false`, or `unknown`, derived from the
  PRD and rollout diff; drives the screenshot requirement.
- `xp_type`: legacy descriptive type (`DNH_INFRA`, `LOW_LIFT`, `FULL_FEATURE`,
  `BIG_BET`, or `LEARNING_XP`). Preserve for compatibility, but never use it
  instead of `track` for the recommendation.
- `decision_rule`: pre-registered criteria if available; otherwise say it was inferred.
- `subject_type`: `brand` | `retailer` | `visitor` — drives Snowflake join column in Phase 5.5.
- `decision_metric_count`: count of `isPrimary: true` metrics in Eppo; warn when **>5** (FPR).
- `eppo_protocol`: protocol / analysis template from Eppo metadata when exposed.
- `confidence_methodology`: `sequential_hybrid_80` | `fixed_sample_80` | `fixed_sample_90` |
  `unknown` — map per `eppo-metric-conventions.md`.
- `coverage_adjusted_lift_pct` / `globalization_factor`: numeric or `null` from Eppo when
  exposed for banking math.

Follow `discovery-decision-rules.md` for track resolution and metric
eligibility. For Discovery:

- OV decision metrics must be Marketplace + Confirmed.
- Validate the two universal review guardrails (`Brand Orders Marketplace
Confirmed` and `Gross USD Marketplace Confirmed`), then query the live
  Guardrail Metrics Repo for every row applicable to the surface/platform.
  Emit `guardrail_validation`; missing applicable guardrails make
  `guardrail_summary: incomplete` and block a clean ship/ramp call.
- Initialize `guardrail_validation.decision`; after classification, resolve
  each regressed guardrail against the live Section 6b / Guardrail Metrics Repo
  rule. An unavailable rule is `unresolved`, not implicitly blocking or safe.
  If the live repo rows themselves cannot be retrieved, set
  `live_playbook_checked: false` and `guardrail_summary: incomplete`.
- If a proxy/segment metric could drive decisioning or banking, fetch the live
  canonical playbook and verify that the metric is pillar-approved. If the
  page is unavailable, use the static fallback list in
  `discovery-decision-rules.md` and take the conservative no-bank branch.
  Populate `analysis_scope.approved_alternate_decision_metrics`; a row
  qualifies only when it is powered, statistically significant positive,
  live-approved, and backed by a cited mechanism.

Metric relevance:

- `in_scope`: matches platform/surface/audience, is pre-registered, or has a cited causal
  path from treatment to movement.
- `diagnostic_only`: useful context but not a decision guardrail.
- `out_of_scope`: wrong platform, wrong population, or no plausible causal path.
- For web-only XPs, app metrics such as `Visits On App` are usually out of scope unless
  app/shared code changed or the docs explain a cross-platform mechanism.
- Require Marketplace Confirmed metrics when the XP claims Discovery
  Marketplace OV impact; all-order/unconfirmed variants are diagnostic unless
  the pre-registered rule explicitly says otherwise.

## Phase 5: Metric Definitions and Polarity

For each Eppo metric, use `search_eppo_metric` for metadata and GitHub search in
`Faire/datascience` for the canonical SQL/YAML definition. Capture file path,
last-modified commit date, owner, and polarity.

Polarity defaults:

- `higher_is_better`: orders, GMV, clicks, ATCs, conversions, engagement.
- `lower_is_better`: raw latency durations, errors, crashes, refunds, cancellations,
  complaints, timeouts.
- `score_higher_is_better`: speed score metrics such as `UPLT Score`, `CLS Score`, and
  `INP Score`, unless metric metadata says otherwise.
- `unknown`: ambiguous metrics; keep neutral/diagnostic until metadata confirms.

## Phase 5.5: Validate Metric Tracking

This is the most common false-positive source on STAT_SIG_DOWN results: a
treatment that simply stopped firing the metric's underlying event. Run this
phase BEFORE Phase 6 classifies the outcome. Full procedure in
`tracking-integrity.md`.

In short, for each in-scope metric:

1. Resolve the underlying `eventName` from `eppo:search_eppo_metric` metadata or
   from the Faire/datascience SQL definition captured in Phase 5.
2. Find tracking call sites in `Faire/frontend`, `Faire/backend`, `Faire/ios`,
   `Faire/android` via `github-remote:search_github_code`.
3. Query Snowflake for per-arm event volume vs. per-arm assignments and compute
   `events_per_assignment` for each variant.
4. Classify status as `ok`, `tracking_gap`, or `inconclusive` and store in
   `tracking_validation`.

If any in-scope metric has `status: tracking_gap`:

- Do NOT classify it as a regression in Phase 6.
- Recommend `HOLD_AND_FIX`. The treatment may be neutral or even positive on the
  product; we just can't measure it until tracking is fixed.
- Score `tracking_gap` HIGH only when the Phase 5.5 evidence is embedded in
  `hypothesis_evidence.tracking_gap` and satisfies the Phase 7.5
  `can_reach_high` gate.

Speed-score metrics (`UPLT Score`, `CLS Score`, `INP Score`) are computed from
RUM, not a discrete event — skip Phase 5.5 for them and rely on Datadog RUM in
Phase 7.4.

## Phase 5.6: Mechanism Chain Validation

After tracking is validated but **before** Phase 6 classification, build the intended
**mechanism chain** (e.g. impressions → clicks → visits → orders) from the PRD / Notion /
metric family, then check each step in `variations[].metrics[]` for directionally coherent
movement (respect polarity).

Emit `mechanism_chain_validation` (`chain_steps[]`, `chain_coherent`, `mechanism_risk_flags[]`).
An incoherent chain on an otherwise `CLEAN_WIN` does **not** automatically flip the shape —
it feeds hypothesis **`mechanism_not_validated`** in Phase 7 / 7.5.

## Phase 5.7: Metric-Level Deep Dives

Before Phase 6 classification, build one `metric_deep_dives[]` entry per in-scope **primary**,
**guardrail**, or **mechanism** metric that matches the **pre-classification** triggers in
`references/metric-deep-dives.md` (`stat_sig_bad`, `material_negative_flat`, or always when
`tracking_validation` is `tracking_gap`). Do **not** wait for a final `outcome_shape`.

Each entry must include:

- Eppo read (lift, CI, significance, CUPED flags, assignments when available).
- Metric definition summary (path, event, numerator/denominator narrative, owner, last modified).
- Snowflake decomposition when applicable (per-arm counts, rates, deltas) with stable `evidence_id`.
- Embedded `tracking_validation` evidence for the same metric.
- Reliability flags and a factual `data_story` / `metric_moved_because`.

**Invariant:** any hypothesis that explains why that metric moved must cite the entry's
`evidence_id`s in Phase 7.5 (`metric_deep_dive_evidence_ids`). No `HIGH` on such a hypothesis
without them.

## Phase 6: Outcome Classification

Classify using only in-scope primary and guardrail metrics. Out-of-scope diagnostics may
appear in the readout but must not determine the outcome.

| Shape           | Definition                                                                    |
| --------------- | ----------------------------------------------------------------------------- |
| `CLEAN_WIN`     | Primary stat-sig positive and all guardrails neutral or positive.             |
| `TRADEOFF`      | Primary stat-sig positive and at least one in-scope guardrail regresses.      |
| `STAT_SIG_DOWN` | Primary stat-sig negative. Run `hypothesis-taxonomy.md`.                      |
| `DIRECTIONAL`   | Primary is not stat-sig, effect is non-trivial, and CI is meaningfully tight. |
| `FLAT`          | Primary is not stat-sig, absolute lift is small, and CI is wide.              |
| `MIXED`         | Multi-variant XP where variants disagree in direction or significance.        |

Apply metric polarity before assigning good/bad semantics. Use `mechanism_chain_validation`
as **context only** — it never overrides tracking gates.

`outcome_shape` describes metric behavior; it is not the final action. Apply
the track-aware recommendation overlay from `discovery-decision-rules.md` in
Phases 8–12. If either required Discovery guardrail is absent, emit
`guardrail_summary: incomplete`.

## Phase 6.5: Property-Analysis Discovery

Run this phase BEFORE Phase 7 hypothesis taxonomy. Property analysis is a
**discovery** step: it enumerates which segments are driving each regressed
metric so Phase 7 can form `heterogeneous_audience_effect`, the code-grounded
enrichment can grep the rollout PR diff for the right conditional, and the
agent can avoid recommending KILL on a single-segment regression. It is not a
post-hoc validation of hypotheses, so it does NOT belong in Phase 11.

For every regressed in-scope metric — the regressed primary in
STAT_SIG_DOWN/TRADEOFF/MIXED, large-effect DIRECTIONAL primaries, AND any
in-scope guardrail that regressed inside an otherwise CLEAN_WIN — call
`eppo:search_eppo_properties` once to enumerate the available properties for
the experiment's entity, then call `eppo:get_eppo_property_analysis` per
high-value property. Always include the canonical defaults when present:
country/geo, platform/app_os, retailer-lifecycle, insider/membership,
first-30d/new-vs-existing. Add properties highlighted by the experiment's
audience (PRD, FSL targeting).

Capture results in `property_analysis_findings`. Full procedure and gotchas
(no CUPED — every lift is unadjusted; 409 dedupe conflicts on duplicate
dimension names; minimum cell size; interpretation rules) live in
`property-analysis.md`. Hand the surfaced top divergent segments to Phase 7
enrichment so the rollout PR diff is grepped for code paths conditional on
that segment (locale, currency, country, platform).

Skip this phase only when the regressed-in-scope-metrics set is empty AND
outcome_shape is CLEAN_WIN, FLAT, or SANITY_FAIL.

## Phase 6.6: Decision-Rule Reconciliation

After classification and before property analysis in the current operation
graph, fetch the PRD / design Notion page when it was resolved from Eppo or
provided through `notion_doc_id`.
Compare the documented **pre-registered decision rule** to the observed
`outcome_shape`, primary significance, and `guardrail_summary`.

Emit `decision_rule_alignment`: `aligns` | `deviates` | `not_specified` plus short
`decision_rule_notes`. This is **informational** for the readout — it does not override
metric-based classification.

Also emit `readiness_assessment`:

- `ready_for_review`, `call_basis`, and source.
- Planned runtime / MDE and `power_target_metric` from the XP doc when available
  (for Controlled Rollout, this must identify the guardrail being powered).
- Actual runtime from assignment dates.
- `powered_for_declared_mde`, kept distinct from ready-for-review.
- Required owner actions: refresh before every call; switch to Sequential
  Testing 90% and refresh again before concluding an early call; for target-precision or
  scheduled-end calls, refresh and report the resulting fixed-sample view /
  tighter CI; add missing power inputs.

Use `discovery-decision-rules.md` and `eppo-metric-conventions.md`. A raw
`assignmentEndDate` alone is not proof of a pre-registered scheduled-end call.

## Phase 7: Hypothesis taxonomy, code enrichment, and evidence collection

For `STAT_SIG_DOWN` / tradeoff guardrail paths, walk `hypothesis-taxonomy.md` top-to-bottom.
Run **Phase 5.7 metric deep dives** for every metric matching `metric-deep-dives.md` triggers
so material negatives and tracking gaps have grounded evidence before scoring.
Run code-grounded enrichment per `code-grounded-hypotheses.md`. **Before scoring HIGH**, run
Phase 7.5 per `evidence-collection.md` — attach `hypothesis_evidence` (including
`metric_deep_dive_evidence_ids` for down-metric hypotheses) and enforce the `can_reach_high` gate.

## Phase 8: Directional Handling

Compute days to power when the pre-registered MDE sample is known:

`ceil((MDE_sample - current_assignment_count) / current_daily_rate)`

If the result is not ready for review, recommend `EXTEND` with the estimated
days remaining. If it is ready but non-significant, apply the track overlay:

- `STANDARD`: first check the playbook's approved-alternate-metric path. A
  powered, statistically-significant-positive, live-approved proxy/segment
  with a cited mechanism may support `SHIP` and banking despite a neutral
  wider primary. Otherwise this is a powered-neutral candidate: run the
  canonical neutral-neutral checklist before `SHIP_NO_BANK`.
- `DNH`: powered neutral/positive with complete guardrails and no
  blocking/unresolved escalation may `SHIP_NO_BANK`; an underpowered null
  must extend/escalate.
- `CONTROLLED_ROLLOUT`: use the current-stage guardrail check to `RAMP` or
  `PAUSE_RAMP`.
- `UNKNOWN`: do not make a neutral ship/ramp call until the owner confirms the
  track.

### Sequential hybrid early-call rules (when Eppo view is sequential / sequential_hybrid)

Before any sequential early call:

1. Every primary required by the pre-registered decision rule must reach
   significance under the sequential view.
   Required guardrails must be present and any regression resolved through its
   live escalation rule; do not require every neutral guardrail to reach its
   own precision target unless the pre-registered rule says so.
2. Runtime **≥2 weeks** generally; **≥1 week** only when the playbook exception applies
   (e.g. primary or guardrail regression forcing a faster read — document which).
3. Report **sequential** intervals / p-values from the active Eppo view — point estimates may
   match fixed-sample, but CIs differ.
4. Treat **`sequential_hybrid`** as the default analytics view for early directional calls
   when Eppo exposes it.

See `eppo-metric-conventions.md` for CI methodology mapping (`sequential_hybrid_80` ≈ 90%
effective vs fixed-sample 80%).

## Phase 9: Flat Handling

`FLAT` means the primary is not statistically significant with a small point estimate and/or
wide CI — **not** "no work left." Follow this tree before a track-aware
`SHIP_NO_BANK`, `DO_NOT_SHIP`, `RAMP`, `PAUSE_RAMP`, or `EXTEND` call.

### 1. Exposure / mechanism (unchanged intent)

Verify the treatment actually rendered or the intended DNH/infra mechanism fired (events,
impressions, scroll, PostHog, or code paths). If the mechanism is unproven, recommend `RE_RUN`,
better instrumentation, or pause — not `EXTEND` on blind faith.

### 2. Precision target (Faire MDE calculator — no API)

The current Eppo MCP payload does not reliably expose the team's sample-size /
precision target. Resolve it in this order:

1. Scan `get_eppo_experiment_results` / raw payload for any precision / MDE / required-N field
   (future-proof). If present → `precision_target_source: eppo`.
2. Else if the resolved/provided XP doc documents the calculator output
   (required N per arm, target CI half-width, MDE %) →
   `precision_target_source: notion_prd`.
3. Else → `precision_target_source: unknown_tbd` and **do not invent** a target from pillar
   heuristics. This workflow has no enabled power-analysis calculator — state
   the missing input explicitly in the readout.

MDE and Eppo target precision are different. Prefer a retrieved precision
target. If the only available value is a pre-registered MDE, use the playbook
conversion `target precision = MDE / 1.4` and label it as derived in
`precision_target_context.notes`; never derive it from the observed lift.

### 3. `power_assessment` (required for every FLAT readout)

On the **declared primary** (or the metric you infer as primary when every `isPrimary` is
false — say which):

| Field                       | How to compute                                                                                                                                                                                                                                                     |
| --------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `current_ci_half_width_pct` | Half of `(CI_upper_pct - CI_lower_pct)` from Eppo on the primary.                                                                                                                                                                                                  |
| `current_assignment_count`  | Minimum of control vs treatment `assignmentCount` on that metric.                                                                                                                                                                                                  |
| `required_n_per_arm`        | From `precision_target_context` when known; else `null`.                                                                                                                                                                                                           |
| `ci_half_width_target_pct`  | From `precision_target_context` when known; else `null`.                                                                                                                                                                                                           |
| `target_progress_pct`       | `current_assignment_count / required_n_per_arm * 100` when `required_n_per_arm` is known; else `null`.                                                                                                                                                             |
| `daily_assignment_rate`     | `current_assignment_count / elapsed_calendar_days` since `assignmentStartDate` only — **never** use `assignmentEndDate` or "planned experiment length" (owners often mis-set end dates).                                                                           |
| `days_to_required_n`        | `ceil((required_n_per_arm - current_assignment_count) / daily_assignment_rate)` when `required_n_per_arm` is known; else `null`.                                                                                                                                   |
| `precision_target_met`      | `true` only when the target is known **and** (`current_ci_half_width_pct <= ci_half_width_target_pct` **or** `current_assignment_count >= required_n_per_arm`). `null` when `precision_target_source` is `unknown_tbd`. `false` when known but thresholds not met. |

Emit these fields inside `top_hypothesis.supporting_evidence[]` (and mirror the headline numbers
in `*Setup*` / `*Learnings & Next Steps*` per Phase 13).

### 4. Recommendation mapping

First respect an independently established `readiness_assessment.call_basis`
(including a documented scheduled end). Do not use a raw Eppo
`assignmentEndDate` as that basis.

- Not ready, or known precision target not met → `EXTEND` with
  `target_progress_pct` and `days_to_required_n` when computable.
- Readiness/precision unknown → do not call a null a success. State that the
  owner must add the power target / call basis.
- Ready `STANDARD` + neutral wider primary + a qualifying
  `approved_alternate_decision_metrics` row → `SHIP`; Phase 12 may bank the
  widest qualifying metric. Cite the live approval and mechanism.
- Ready + powered neutral `STANDARD` → evaluate the five
  `discovery-decision-rules.md` neutral-neutral criteria. At least 3 evidenced
  passes permits `SHIP_NO_BANK`; otherwise `DO_NOT_SHIP` / owner escalation.
- Ready + powered neutral/positive `DNH` + complete guardrails and no
  blocking/unresolved escalation → `SHIP_NO_BANK`. Underpowered DNH →
  `EXTEND` / `ESCALATE`.
- `CONTROLLED_ROLLOUT` → `RAMP` only when the current-stage required
  guardrails have an adequate read and are clear or explicitly
  non-blocking-with-mitigation; otherwise `PAUSE_RAMP` / `EXTEND`.

For `CONTROLLED_ROLLOUT`, `readiness_assessment` must name the guardrail power
target (metric, MDE/precision, and planned runtime). Missing power analysis
becomes an owner action and blocks an assertion that a neutral guardrail proves
no harm.

For DNH infrastructure/platform migrations, test power on the declared direct
proxy when that proxy is the primary. Neutral incidental product metrics do
not substitute for a powered declared DNH primary.

## Phase 10: Mixed Handling

Pick a dominant winner by primary metric lift plus guardrail health. If one exists,
recommend `PARTIAL_SHIP`. If no dominant winner exists, kill the loser arm and recommend a
follow-up two-arm test between the strongest variant and control.

## Phase 11: Cross-Cutting Checks

These are post-hypothesis validations of the candidate recommendation. Property
analysis is NOT here — it is a discovery step in Phase 6.5 that feeds Phase 7.

- **Novelty/primacy**: split the window into halves; lower confidence if effects decay.
- **Statistical method**: read what Eppo returns. Use `hasCupedResults` for CUPED. If CI
  mode/confidence level is not exposed, set `eppo_view: unknown` and
  `confidence_level: null`. Phase 6.5 property-analysis lifts are NEVER
  CUPED-adjusted — when property findings drive the recommendation, call this
  out explicitly in the readout alongside the top-line CUPED status.
- **CI reporting**: report Eppo CI bounds as returned; do not invent 95% commentary.
- **Decision criteria**: prioritize pre-registered primary, guardrails, and mechanism
  metrics over incidental metrics.
- **Track and readiness**: compare the candidate action with the Standard /
  DNH / Controlled Rollout rules and the retrieved call basis. `UNKNOWN`
  track cannot bank or turn a null into a ship decision.
- **Required Discovery guardrails**: verify the two universal Marketplace
  Confirmed guardrails are reported and all applicable live-repo guardrails
  were validated. Missing means `guardrail_summary: incomplete`.
- **Guardrail escalation**: for each regression, fetch the live Section 6b /
  guardrail-repo rule and record blocking, non-blocking-with-mitigation, or
  unresolved. Only clear guardrails or regressions explicitly marked
  non-blocking-with-mitigation permit the call; blocking/unresolved
  pauses or escalates.
- **Primary eligibility**: Discovery OV metrics must be Marketplace Confirmed;
  proxy/segment alternate decisioning requires a powered, statistically
  significant positive, pillar-approved metric and a plausible mechanism.
- **Cross-variant bleed-through**: for ranking / ML-model XPs, ask whether treatment-serving
  logs or labels could leak into control retraining — flag when the XP touches a model that
  learns from live assignments.
- **Halo effects**: positive movement on a **different** surface metric can still be
  cannibalization (positive-sum shift) — scan **all** surface metrics in `variations[].metrics[]`.
- **Multiple primaries**: the playbook expects one declared primary. Follow a
  multi-primary rule only when it is explicit in the pre-registered Eppo
  protocol/XP doc. Otherwise flag the setup deviation, do not opportunistically
  select the most significant metric, and block banking pending owner review.
- **EUR convention**: fixed-sample **80%** CI is a common regional default — do **not** flag
  it as anomalous without evidence.

## Phase 12: Banking Recommendation

Include `banking_recommendation` for every non-`SANITY_FAIL` readout. Full decision trees,
Discovery BO/OV selection, globalization, multipliers, the 60% haircut, and
proxy adjustments live in `banking-decisions.md`.

- Only an eligible `STANDARD` + `SHIP` may bank. The selected basis is normally
  statistically significant; the explicit BO-positive / OV-neutral / AOV
  branch in `banking-decisions.md` may select OV according to the playbook.
- `DNH`, `CONTROLLED_ROLLOUT`, neutral ship without a qualifying approved
  alternate metric, rollback, pause, extend, rerun, incomplete or
  unresolved/blocking guardrails, and unknown track always set
  `should_bank=false`.
- Show every factor: local lift × globalization × strategic multiplier ×
  `0.40` retained after the 60% haircut × any approved proxy retention.
- Do not invent missing coverage, globalization, multiplier, or proxy-haircut
  inputs. If eligibility otherwise passes, a missing input means
  `status: pending`, `should_bank: false`, and no final estimate. Use
  `status: no_bank` for an ineligible result and `status: bank` only for a
  complete bank.

## Phase 13: Synthesis

Render `readout_markdown` as the exact Slack body submitted by Samurai using
`discovery-xp-review-template.md`. Section 8 of the canonical Discovery
playbook is the authority; do not delegate this format to the generic
`xp-readout` skill.

Required top-level sections:

1. Recommendation-bearing title with Eppo and XP-doc links.
2. `*Context*` — pod, track, XP tier, customer-facing change, audience.
3. `*Setup*` — planned runtime/MDE plus actual runtime/call basis.
4. `*Metrics*` — separate Primary, Secondary, and Guardrails groups; every
   metric gets emoji, point estimate, and CI. Required Marketplace Confirmed
   guardrails must appear even when missing.
5. `*Recommendation*` with the one-sentence reason and banking calculation.
6. `*Learnings & Next Steps*` — mechanism, insights, compact evidence/caveats,
   concrete owner action, and screenshot action when applicable.
7. `*Review Requested:* @discovery-pillar-leads` and `*cc:*`.

Do not add competing `Why`, `Key metrics`, `Scope`, `Banking`, or `Details`
sections. Place cited hypothesis evidence and analysis caveats in the canonical
Learnings section. Unknown XP-doc-only fields must say
`Unknown — owner to fill`; never fabricate them.

For `SANITY_FAIL`, use the short failure exception in
`discovery-xp-review-template.md`. Underpower alone is not a sanity failure.
