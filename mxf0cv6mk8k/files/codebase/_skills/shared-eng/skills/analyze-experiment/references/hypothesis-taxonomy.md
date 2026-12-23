# STAT_SIG_DOWN Hypothesis Taxonomy

Use this reference only when `outcome_shape: STAT_SIG_DOWN`, or when another shape needs a
focused negative-result RCA. Walk hypotheses top-to-bottom and stop investigating below the
first HIGH-confidence hit. For each hypothesis examined, emit:

```yaml
name: string
confidence: LOW | MEDIUM | HIGH
supporting_evidence:
  - string # MUST cite evidence_id from hypothesis_evidence (Phase 7.5) or a tool-returned URL/id
recommended_action: string
```

Every hypothesis below has a "Code-grounded check" bullet that maps it to a
specific pattern in `code-grounded-hypotheses.md`. After the data-side
investigation, walk the rollout PR diff for the matching pattern. A code-side
match plus a data-side signal upgrades confidence (often from MEDIUM to HIGH).

Phase 5.5 (`tracking-integrity.md`), Phase 6.5 (`property-analysis.md`), and Phase 7.5
(`evidence-collection.md`) are prerequisites before scoring any hypothesis **HIGH**. Phase
5.5 gates which metrics are reliable for classification: if a metric has
`tracking_validation.status: tracking_gap`, jump straight to hypothesis 3a
(`tracking_gap`) — do not interpret the metric's lift as a real product change.
Phase 6.5 enumerates the divergent segments that drive
`heterogeneous_audience_effect` (hypothesis 6a) and supplies the targeted
segment values that the Phase 7 code-grounded enrichment greps the rollout PR
diff for. Phase 7.5 forces the per-hypothesis MCP tool calls that populate
`hypothesis_evidence` — without `can_reach_high`, confidence cannot be HIGH.

If no hypothesis reaches HIGH after walking 1–10 and considering #11 when applicable, walk
`additional-checks.md` BEFORE recommending `NEEDS_HUMAN_RCA`. Only fall back to
`needs_human_investigation` when no additional check produced a HIGH-confidence
signal either. In that case set `top_hypothesis.name:
needs_human_investigation`, `recommended_action: NEEDS_HUMAN_RCA`, and hand off
to `faire_rca`.

## 1. Implementation Bug

**Required evidence (HIGH gate):** `datadog:get_datadog_event_aggregation` on treatment vs
control with filters `@experiment.variant:<treatment>`, `setting_name:<SETTING>`, `status:error`,
grouped by `@error.message` (or equivalent fingerprint). Treatment-only stack traces vs clean
control required — store `evidence_id` + `raw_result_id` in `hypothesis_evidence`.

**Supporting:** `fetch_github_pull_request` diff for risky lines; optional `get_datadog_logs`
samples that cite the same `raw_result_id`.

Signals: treatment-only errors, stack traces from rollout files, broken PostHog sessions,
or risky PRs with skipped/weak coverage.

Code-grounded check: walk the rollout PR diff for the "implementation_bug" pattern set in
`code-grounded-hypotheses.md` (null/undefined access, swallowed errors, off-by-one,
missing cleanup, type assertions introduced).

Action if HIGH: `HOLD_AND_FIX`; hand off to `faire_rca`. Do not recommend `KILL` until the
bug is ruled in or out.

## 2. Confounding Launch or Overlapping XP

**Required evidence (HIGH gate):** (1) `search_eppo_experiments` over `[assignmentStartDate,
assignmentEndDate]` for overlapping audience/surface; (2) `search_github_pull_requests` for
merged PRs in-window touching rollout paths from `rollout_pr_diffs`. Both must produce
`evidence_id`s.

**Supporting:** Owner Slack threads, deploy logs — only as add-ons with URLs.

Signals: another XP with overlapping audience/surface/window, or a rollout PR on the same
surface during the experiment window.

Code-grounded check: shadow-change PR sweep — search merged PRs in the experiment window
that touched files in the rollout PR diff (see `additional-checks.md` step 8).

Action if HIGH: `RE_RUN` after the confounder concludes.

## 3. Tracking Change

**Required evidence (HIGH gate):** Git history on each `metric_definitions[].definition_path`
limited to `[assignmentStartDate, assignmentEndDate]` **plus** a product-repo PR sweep for
the metric's `eventName` / schema in the same window. Capture commits/PR URLs as evidence.

**Supporting:** Eppo metric metadata timestamps.

Signals: event schema/firing logic changed during the window, or the metric definition in
`Faire/datascience` changed mid-window. **Distinct from `tracking_gap` (3a)**: this is
about a SCHEMA or DEFINITION change inside the window. `tracking_gap` is about treatment
silently dropping or guarding the tracking call.

Code-grounded check: `git log` on the metric definition file in `Faire/datascience` for
commits inside the window; check whether the event payload schema changed in product
repos during the window.

Action if HIGH: `RESTART` from the post-change date.

## 3a. Tracking Gap

**Required evidence (HIGH gate):** Phase 5.5 `tracking_validation` row for the regressed
metric with `status: tracking_gap` — re-embed in `hypothesis_evidence` with an `evidence_id`
pointing at the Snowflake query summary + per-arm ratios. **Required** — no HIGH without it.

**Supporting:** Code diff showing removed/guarded tracking calls (`code_grounded_signals`).

Signals: `tracking_validation.status: tracking_gap` from Phase 5.5 — treatment fires the
metric's underlying event materially less per assignment than control, while assignment
counts themselves are healthy and the metric definition has not changed in the window.

Code-grounded check: the rollout PR diff removes a `track(...)` / `logEvent(...)` /
`Analytics.log(...)` call, OR wraps it in a new conditional that excludes treatment
users. See `code-grounded-hypotheses.md` "tracking_gap" pattern.

Action if HIGH: `HOLD_AND_FIX`. Do NOT classify the metric as a regression — its lift is
an artifact of missing tracking. The treatment may be neutral or positive on the actual
product; we cannot know until tracking is restored.

## 4. Performance or Latency Regression

**Required evidence (HIGH gate):** `datadog:get_datadog_event_aggregation` on RUM / vitals
(LCP, INP, TTFB, UPLT) segmented by `experiment_variant` (or equivalent). Store
`raw_result_id`. Pair with polarity from metric metadata.

**Supporting:** `frontend-rca-performance` handoff context.

Signals: treatment regression in LCP, INP, TTFB, UPLT, Datadog RUM, or page-level latency.

Interpretation rule: speed score metrics such as `UPLT Score`, `CLS Score`, and
`INP Score` may be higher-is-better. A positive score lift is not automatically a latency
regression.

Code-grounded check: rollout diff introduces new `await` on a critical render path,
`React.lazy` / `dynamic import` on a treatment surface, a `useEffect` without a dependency
array, or new synchronous DB/service calls in a hot loop. See "perf_regression" patterns.

Action if HIGH: `HOLD_AND_FIX`; after fix lands, recommend rerun.

## 5. UX Regression

**Required evidence (HIGH gate):** `posthog:run_hogql_query` comparing session-level counts
on the regressed surface per arm (clicks, submits, modal opens, etc.). Must produce
`evidence_id` + `raw_result_id` from the HogQL run.

**Supporting:** Eppo engagement metrics (unadjusted where applicable).

Signals: treatment was rendered, but usage on the changed surface dropped; clicks,
engagement, or time-on-page moved in the wrong direction without errors or perf regression.

Code-grounded check: rollout diff removes a CTA, button, banner, modal, or click handler;
changes a link's `href`/`to`; or replaces an `onSubmit` with a no-op. See "ux_regression"
patterns.

Action if HIGH: `KILL` or `REWORK` with specific behavioral evidence.

## 6. Wrong Audience

**Required evidence (HIGH gate):** `notion:fetch_notion_page` on the XP doc
resolved from Eppo or provided through `notion_doc_id`, diffed against FSL
`targetingFilters` / `trafficBps` / audience from Phase 3. Without Notion,
`can_reach_high` stays false unless the mismatch is provable from FSL + public
docs alone.

**Supporting:** Assignment event upstream-of-exposure analysis from Snowflake.

Signals: assignment includes segments the PRD did not target, traffic buckets are broader
than expected, or assignment is far upstream from exposure.

Code-grounded check: FSL `targetingFilters` array, `audience`/`segment`, or `trafficBps`
doesn't match the PRD claim. Cross-reference with the PRD pulled via
`notion:fetch_notion_page` (see `additional-checks.md` step 12).

Action if HIGH: `RE_RUN` with corrected targeting.

## 6a. Heterogeneous Audience Effect

**Required evidence (HIGH gate):** Phase 6.5 `property_analysis_findings` for the regressed
metric showing a qualifying segment (≥1k/arm, ≥5% pop, material lift vs overall, non-overlapping
CI vs overall). Re-embed slices as `evidence_blobs` with `evidence_id`s.

**Supporting:** `code_grounded_signals` STRONG on matching locale/currency/country conditional.

Signals: property analysis (Phase 6.5, `property-analysis.md`) shows the loss is
concentrated in a single segment (country, platform, lifecycle, currency, etc.) while
another segment is flat or positive. Critically different from `wrong_audience`: the FSL
targeting can be exactly what the PRD said and the experiment can still hurt one segment
because the **code** behaves differently for that segment.

Code-grounded check: rollout diff has a locale/currency/country/platform conditional, and
the conditional's "other" branch falls through to legacy code (or a worse experience).
See `code-grounded-hypotheses.md` "heterogeneous_audience_effect" patterns.

Action if HIGH:

- If a different in-scope segment is positive → `PARTIAL_SHIP` to the positive segment.
- If only one segment is hurt and the rest are flat/inconclusive → `RE_RUN` with the
  hurt segment excluded from the audience, OR `REWORK` to fix the conditional code path.
- Do NOT recommend KILL based on segment heterogeneity alone.

## 7. Cannibalization

**Required evidence (HIGH gate):** Programmatic scan of `variations[].metrics[]` for
inverse-correlated metric pairs (document the pair names, lifts, and why the inverse pattern
supports cannibalization). Optional `search_eppo_metric` for pillar/family alignment.

**Supporting:** Code patterns that moved CTAs / IA.

Signals: primary metric is down, but a related metric is up by a similar magnitude, implying
users shifted spend or engagement rather than lost it.

Code-grounded check: rollout diff changes a primary CTA's destination, moves a surface
into a different navigation group, or promotes/demotes a feature in the IA. See
"cannibalization" patterns.

Action if HIGH: `ESCALATE` as a tradeoff rather than immediate kill.

## 8. Underpowered or Noisy Negative

**Required evidence (HIGH gate):** Pure math from Eppo payloads: `assignmentCount`, MDE target
sample if known, elapsed calendar days, implied daily assignment rate, `days_to_power`
estimate. No external MCP required — set `can_reach_high=true` when inputs support the calc.

**Supporting:** Wider CI crossing zero (from Eppo results object).

Signals: CI is wide and crosses zero, assignment count is below MDE sample, or a multi-arm
test has only one noisy negative arm.

Code-grounded check: not applicable — this hypothesis is about statistics, not code.

Action if HIGH: `EXTEND`; do not conclude.

## 11. Mechanism Not Validated

**When:** Phase 5.6 `mechanism_chain_validation` shows `chain_coherent: false` or non-empty
`mechanism_risk_flags` — e.g. primary stat-sig positive but impressions/clicks/orders chain does
not move as expected; or ambiguous mechanism on negative outcomes suggesting winners-curse,
cross-variant leakage, or an unknown alternative mechanism.

**Required evidence (HIGH gate):** Attach `mechanism_chain_validation` JSON as an
`evidence_blob` (`tool: internal/mechanism_chain_validation`, stable `evidence_id`). For HIGH,
flags must explicitly name the broken step — otherwise cap at MEDIUM.

**Supporting:** Phase 11 cross-variant bleed-through checks; ranking/model XP documentation.

Code-grounded check: see `code-grounded-hypotheses.md` — `mechanism_not_validated` patterns.

Action if HIGH/MEDIUM: usually `HOLD_AND_FIX` / `ESCALATE` / deeper measurement — do not treat
as a clean interpretable win for banking or narrative until the chain is explained or re-run.
