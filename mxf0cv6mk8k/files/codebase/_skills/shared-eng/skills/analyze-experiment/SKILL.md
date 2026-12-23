---
name: analyze-experiment
description: >
  End-to-end methodology for analyzing an Eppo experiment: gating sanity checks,
  Discovery track-aware calls (Standard, DNH, Controlled Rollout), outcome classification
  (CLEAN_WIN, TRADEOFF, STAT_SIG_DOWN, DIRECTIONAL, FLAT, MIXED, SANITY_FAIL),
  hypothesis taxonomy with evidence gates, banking, and the required Section 8
  #discovery-xp-review format. Use this as the canonical XP analysis skill when
  invoked by the faire_xp_analyze agent via /analyze-xp, the dev-portal XP
  Analysis form, or the ANALYZE_EXPERIMENT Samurai task type; do not use the
  older eppo-experiment-analysis skill for this workflow. Trigger when users say
  analyze experiment, analyze XP, experiment analysis, Eppo analysis, XP readout,
  experiment results review, or share Eppo URLs asking for analysis or summary.
metadata:
  id: 5100dac6-9c24-4156-ba0a-6fe847153779
  version: 4
  product_area: AI_TOOLS
---

# Analyze Experiment

Walk an Eppo experiment from raw metric values to a structured readout with a recommended
action. This skill is the canonical methodology for the `faire_xp_analyze` agent profile.
It is the body of work the agent performs once it has been handed an Eppo URL or experiment
ID; the agent profile wires inputs, MCP tools, and the operation order.
If another available skill named `eppo-experiment-analysis` appears relevant, ignore it for
this workflow and use `analyze-experiment` instead.

For Discovery, the
[Discovery Experimentation Principles & Step-by-Step Playbook](https://app.notion.com/p/3822efb5c25a815f888fd20c19b3803c)
is the decision-policy source of truth. This skill adds deeper integrity and
root-cause checks, but it must not contradict the playbook's track rules,
banking rules, or Section 8 review template.

## When to use

- A user runs `/analyze-xp <eppo-url>` in Slack.
- A user submits an Eppo URL via the dev-portal XP Analysis create form.
- The Samurai backend dispatches an `ANALYZE_EXPERIMENT` task.
- Any caller manually invokes `faire_xp_analyze` with an Eppo experiment identifier.

Do NOT use this skill for: launching a new XP (use `launch-xp`), drafting copy for an
already-analyzed XP (use `xp-readout`), cleaning up an expired setting (use
`cleanup-setting`), banking calculations (use `xp-banking`), or general experiment
questions without a specific Eppo URL or experiment ID to analyze.

## Required inputs

- `eppo_experiment_id` (number) OR `eppo_url` (string) OR `setting_name` (FSL key).
- Optional: `requestor` (email of the human who asked), `slack_channel`,
  `notion_doc_id` (XP-plan/PRD page ID or URL).

If none of the three identifiers are present, fail loudly. Do not partial-render a readout.

> **Human-readable workflow diagram** lives in [`WORKFLOW.md`](WORKFLOW.md). It is one
> combined Mermaid figure (all YAML operations and `depends_on` edges, plus gate exits),
> the branch diagram for phases 8–11 inside `generate_hypotheses`, the critical control-flow
> summary, and the MCP tool table. **Update `WORKFLOW.md` in the same PR whenever you change phase ordering, add or
> remove operations, or change critical safeguards.**

## Critical Analysis Principles

These principles govern **every** subsequent phase. Read them before doing anything else.

1. **Resolve the Discovery track before recommending an action.** `STANDARD`,
   `DNH`, and `CONTROLLED_ROLLOUT` have different ship, power, and banking rules.
   Resolve from the pre-registered XP doc or Eppo protocol, never from the observed result.
2. **Derive analysis scope before interpreting metrics.** Platform, surface, audience,
   assignment event, and track decide which metrics are decision-relevant. Skipping this
   step is the single biggest source of bad recommendations.
3. **Keep outcome shape separate from the call.** `CLEAN_WIN` describes metric
   behavior; the track and readiness assessment determine whether to ship, bank, ramp, or pause.
4. **Only use in-scope metrics for outcome classification.** A metric is in scope when it
   matches the derived platform/surface/audience, is a pre-registered primary or guardrail,
   or has a cited causal path from treatment to movement. A web-only PDP setting should not
   treat `Visits On App` as a guardrail regression without a cross-platform mechanism.
5. **Respect metric polarity.** Speed score metrics (`UPLT Score`, `CLS Score`, `INP Score`)
   may be higher-is-better; raw latency durations are usually lower-is-better. Do not infer
   "latency got worse" from a positive score lift without metric metadata.
6. **Validate metric tracking integrity before classification** (see
   `references/tracking-integrity.md`). A treatment that simply stopped firing the underlying
   event is indistinguishable from a real regression at the metric layer.
7. **Cite-or-downgrade.** Every `supporting_evidence` bullet must cite a real tool result
   from this run (Datadog query id, PostHog HogQL id, Snowflake `evidence_id`, PR URL,
   Notion page) or a `metric_deep_dives[]` `evidence_id`. No fabricated citations.

## Additional analysis rules

- **Report Eppo's statistical method precisely.** Read `hasCupedResults` from
  `get_eppo_experiment_results`; do not guess CUPED. If the Eppo MCP payload or selected
  view does not expose CI mode/confidence level, set it to `unknown`/`null` and report the
  CI bounds as returned. Do not invent 95% CI commentary, and distinguish fixed-sample vs
  sequential only when the tool/view explicitly exposes it.
- **Underpower is not corrupt data.** Record it in `readiness_assessment`; do
  not emit `SANITY_FAIL` for underpower alone. A null can support a call only
  when the track's power/readiness rule is satisfied.
- **Use the mandatory Discovery review template.** Phase 13 must render
  Section 8's Context → Setup → grouped Metrics → Recommendation → Learnings &
  Next Steps → review routing structure. Do not use the generic `xp-readout`
  layout for `#discovery-xp-review`.
- **Property analysis gotchas.** `eppo:get_eppo_property_analysis` does NOT support CUPED —
  report unadjusted lifts and call this out when property findings drive the recommendation.
  Some property IDs return `409 Conflict` (e.g. 15057/15058 duplicating 7907/7910); fall back
  to the canonical id and capture both in `property_analysis_findings.notes`. Full procedure
  in `references/property-analysis.md`.
- **Tie heterogeneity findings back to code.** When property analysis surfaces a
  segment-driven loss (e.g. EU -30%, USA flat), Phase 7 enrichment must search the rollout PR
  diff for code paths conditional on that segment. Do not report
  `heterogeneous_audience_effect` HIGH without citing either the conditional code path or a
  clear PRD audience mismatch.

## Reference files

Read these references as needed instead of improvising:

- `references/discovery-decision-rules.md` — canonical analysis-time subset of
  the Discovery playbook: track derivation, readiness, required guardrails,
  approved metrics, and track-aware calls.
- `references/discovery-xp-review-template.md` — exact Section 8 Slack body,
  metric formatting, screenshot handoff, and SANITY_FAIL exception.
- `references/workflow-phases.md` — detailed phase instructions, metric relevance rules,
  outcome handling, cross-cutting checks, banking, and readout style.
- `references/hypothesis-taxonomy.md` — required STAT_SIG_DOWN investigation order,
  including `tracking_gap`, `heterogeneous_audience_effect`, and `mechanism_not_validated`,
  with **Required evidence (HIGH gate)** per hypothesis.
- `references/evidence-collection.md` — Phase 7.5 tool contract, `hypothesis_evidence`
  schema, and cite-or-downgrade rules for `supporting_evidence[]`.
- `references/eppo-metric-conventions.md` — 2-day lookback, curing, CUPED vs calculator,
  sequential hybrid vs fixed-sample, 70% CI for latency, coverage-adjusted lift, globalization.
- `references/banking-decisions.md` — Standard-only banking eligibility,
  BO/OV/AOV selection, globalization, strategic multipliers, the 60% haircut,
  and approved proxy adjustments.
- `references/property-analysis.md` — how and when to run `get_eppo_property_analysis`
  for segment heterogeneity, including the 409 dedupe gotcha and no-CUPED caveat.
- `references/metric-deep-dives.md` — Phase 5.7 mandatory metric-level packets for every
  **down** in-scope metric: definition, Snowflake decomposition, tracking embed, evidence_ids.
- `references/code-grounded-hypotheses.md` — grep patterns to run on the rollout
  PR diff and the hypothesis each pattern maps to.
- `references/additional-checks.md` — cross-tool checks to run when no hypothesis
  reaches HIGH confidence, before handing off to `faire_rca`.
- `references/output-contract.md` — full YAML schema for the structured output the
  agent emits alongside `readout_markdown`.

## Tools the agent uses

- `eppo:get_eppo_experiment_results`, `eppo:search_eppo_experiments`,
  `eppo:search_eppo_metric`, `eppo:search_eppo_teams`,
  `eppo:search_eppo_properties`, `eppo:get_eppo_property_analysis` —
  defined in `packages/autobots/autobots-shared/src/chatbot/function/eppo/`. The two
  property tools power the Phase 6.5 property-analysis discovery step (between
  outcome classification and hypothesis taxonomy) and are the equivalent of
  Eppo's "Metric Exploration" UI.
- `snowflake:snowflake_query` — for Phase 5.5 tracking integrity validation
  (per-arm event volume vs. assignments), **Phase 5.7 metric deep dives** (numerator /
  denominator / rate decomposition per down metric when applicable), and for the additional checks in
  `references/additional-checks.md` (assignment reconciliation, distribution
  diagnostics, refunds/cancellations, etc.).
- `github-remote:search_github_code`, `github-remote:get_file_contents`,
  `github-remote:fetch_github_pull_request`, `github-remote:search_github_pull_requests` —
  for the metric definitions in `Faire/datascience`, the implementation across
  `Faire/frontend`, `Faire/backend`, `Faire/ios`, `Faire/android`, and the rollout
  PR diff used for Phase 7 code-grounded enrichment.
- `datadog:get_datadog_logs`, `datadog:get_datadog_event_aggregation` — for hypothesis
  testing on negative outcomes (errors / latency).
- `posthog:run_hogql_query` — for Phase 7.5 **mandatory** UX/session evidence when scoring
  `ux_regression` HIGH (must be allow-listed on the agent profile).
- `notion:fetch_notion_page` — to pull the linked PRD / XP design doc, reconcile
  PRD audience claims with FSL `targetingFilters`, and fetch the live Discovery
  playbook when approved-metric or guardrail policy affects the call.

## Workflow

Execute all 13 phases in `references/workflow-phases.md`; `WORKFLOW.md` maps
them to the operation graph. In order: resolve identity → gate integrity →
locate code → derive track/scope → validate metrics/tracking/mechanism →
classify → reconcile readiness and discover segment effects → test hypotheses
with cited evidence → apply shape + track rules → bank → render Section 8.
Do not skip phases; stop on a gating failure.

## Critical Safeguards

These are the highest-priority failure modes — read before scoring any outcome. The full
list of failure modes is in [`## Failure modes the agent must NOT do`](#failure-modes-the-agent-must-not-do)
below.

- **Integrity sanity checks are gating.** Never emit a recommendation on a
  sanity-fail experiment. Underpower alone is a warning/readiness limitation,
  not `SANITY_FAIL`.
  Sample Ratio Mismatch (SRM) in particular often presents as a clean stat-sig result that is
  actually wrong.
- **Tracking validation gates STAT_SIG_DOWN classification.** Phase 5.5 must run for every
  in-scope metric before Phase 6 can call it a regression
  (see `references/tracking-integrity.md`).
- **Never recommend KILL on `STAT_SIG_DOWN` before walking the full Phase 7 hypothesis
  taxonomy** (hypotheses 1–11 in `references/hypothesis-taxonomy.md`, with Phase 7.5
  evidence collection for any hypothesis that could reach HIGH confidence). Bug-driven
  negatives, tracking gaps, and confounded experiments look identical to genuine product
  regressions at the metric layer.
- **Phase 5.7 deep dives are mandatory** for every in-scope decision metric that matches
  `references/metric-deep-dives.md` triggers: `stat_sig_bad`, `material_negative_flat`
  (≤-1% bad point lift or bad CI bound ≤-3% for higher-is-better, mirrored for lower-is-better),
  or `tracking_gap` — **not only** when the provisional outcome looks like `STAT_SIG_DOWN`.
- **Never recommend `EXTEND` on `FLAT` without quantifying power.** Must populate
  `power_assessment` with `current_ci_half_width_pct` and either (a)
  `target_progress_pct` / `days_to_required_n` when the precision target is known (via
  `precision_target_context`), or (b) explicitly state `precision_target_unknown` (Faire
  MDE calculator has no API; PRD did not surface required N). Do **not** use a
  raw `assignmentEndDate` or "planned window %" by itself; a scheduled-end call
  must be pre-registered in the XP doc or explicit Eppo setup. See Phase 9 in
  `references/workflow-phases.md`.
- **Never make a track-blind call.** DNH and Controlled Rollout never bank;
  an underpowered DNH null cannot ship as "no harm"; Controlled Rollout uses
  guardrail ramp rules; powered-neutral Standard uses the canonical 3-of-5
  checklist and never banks.
- **Required Discovery guardrails must be present.** Every review includes
  Brand Orders Marketplace Confirmed and Gross USD Marketplace Confirmed;
  decisioning also includes each surface/platform guardrail from the live
  Guardrail Metrics Repo. Missing an applicable guardrail means
  `guardrail_summary: incomplete` and blocks a clean ship/ramp call. Resolve
  any regression through the live Section 6b rule; only an explicit
  non-blocking-with-mitigation result permits the call.

## Execution invariants

- Resolve identity with both Eppo search and results; derive `setting_name`
  from the `experiment_key` prefix before `::`. No variations/metrics is
  `SANITY_FAIL`.
- Run Phase 2 integrity gates before interpretation. Underpower and curing are
  warnings; define SRM and MDE inline for readers.
- Capture full rollout PR diffs, validate tracking before classification, and
  run triggered Phase 5.7 deep dives before hypothesis scoring.
- In the current operation graph, Phase 6.6 reconciles the rule/readiness
  before Phase 6.5 property discovery. Property results then guide code
  enrichment and evidence collection.
- Apply `discovery-decision-rules.md` after shape-specific analysis and
  `banking-decisions.md` only after the final action. If no hypothesis reaches
  HIGH after enrichment, run `additional-checks.md` before human RCA.
- Render Phase 13 with `discovery-xp-review-template.md`. Keep raw structured
  data out of Slack and emit `readout_markdown` first.

## Output contract

The full YAML schema lives in [`references/output-contract.md`](references/output-contract.md).
Key rules:

- **Field order matters.** `readout_markdown` is emitted FIRST so the human-readable Slack
  body is the first thing a consumer (Samurai, dev-portal, or a human) sees. All structured
  fields follow afterward as supporting metadata that powers dev-portal filtering and
  color-coding ("show me all `STAT_SIG_DOWN` analyses from last week"). Do not interleave
  structured fields above `readout_markdown`.
- **Top-level fields** (in emit order): `readout_markdown`, `outcome_shape`,
  `recommended_action`, `sanity_checks_passed`, `sanity_failure_reason`,
  `sanity_check_warnings`, `experiment_id`,
  experiment name/links, `setting_name`, `team_name`, assignment dates, primary-metric fields,
  `guardrail_summary`, `guardrail_validation`, `analysis_scope`, `readiness_assessment`,
  `neutral_neutral_assessment`, `excluded_metrics`, `metric_interpretation_notes`, `statistical_method`,
  `banking_recommendation`, `implementation_prs`, `property_analysis_findings`,
  `tracking_validation`, `metric_deep_dives`, `mechanism_chain_validation`,
  `decision_rule_alignment`, `decision_rule_notes`, `precision_target_context`,
  `hypothesis_evidence`,
  `code_grounded_signals`, `top_hypothesis`, `alternative_hypotheses`,
  `handoff`, `review_requirements`.
- **`top_hypothesis.supporting_evidence`** — every bullet MUST cite an `evidence_id` from
  `hypothesis_evidence[name]` or a tool-returned URL/id. No fabricated citations.
- **Required when explaining a down metric** — `top_hypothesis` and any
  `alternative_hypotheses` that explain a down in-scope metric must populate
  `metric_deep_dive_evidence_ids[]` referencing Phase 5.7 entries.

## Delegation rules

- Implementation bug suspected (6.1, HIGH) → invoke `faire_rca` with the rollout PR's
  ticket key. Do not attempt the bug RCA inline.
- Performance regression suspected (6.4, HIGH) → invoke `frontend-rca-performance`.
- All hypotheses LOW or MEDIUM → mark as `NEEDS_HUMAN_RCA`, do not fabricate confidence.
- No `setting_name` resolvable → fail loud, do not partial-render.

## Failure modes the agent must NOT do

The highest-priority safeguards are listed in
[`## Critical Safeguards`](#critical-safeguards) above. The rest:

- Do NOT guess CI mode or CUPED. Read `hasCupedResults` from Eppo; if CI mode/confidence
  level is not exposed by the tool/view, set it unknown/null and report the returned CI
  bounds without adding 95% commentary.
- Do NOT treat out-of-scope metrics as decision guardrails. Scope platform/surface/audience
  first, then interpret metrics.
- Do NOT infer the Discovery track from the result. If the XP doc/protocol does
  not establish Standard, DNH, or Controlled Rollout, set `UNKNOWN`, do not
  bank, and request owner confirmation.
- Do NOT treat underpower alone as `SANITY_FAIL`, and do not call an
  underpowered null a successful DNH or powered-neutral Standard result.
- Do NOT bank DNH, Controlled Rollout, neutral, or unknown-track outcomes.
- Do NOT use the old generic `Recommendation / Why / Key metrics / Details`
  format for Discovery. Use the Section 8 template.
- Do NOT label speed score metrics as regressions from sign alone. Check polarity.
- Do NOT skip banking guidance. Either provide a formula or explicitly say no banking is
  recommended and why.
- Do NOT fabricate evidence in `supporting_evidence`. Cite a real PR URL, Datadog query,
  PostHog recording id, or Eppo metric snapshot. If you don't have evidence, lower the
  confidence tier.
- Do NOT skip Phase 3. Knowing where the code lives is a prerequisite for Phases 6.1
  (bug) and 6.6 (wrong audience).
- Do NOT skip Phase 5.7 for a metric that matches `material_negative_flat` or `stat_sig_bad`
  in `references/metric-deep-dives.md` just because `outcome_shape` is `FLAT` or
  `DIRECTIONAL`.
- Do NOT recommend `EXTEND` on `FLAT` without `power_assessment` numbers in
  `supporting_evidence` (or the explicit `precision_target_unknown` caveat per Phase 9).
- Do NOT report property-analysis lifts as CUPED-adjusted. The
  `get_eppo_property_analysis` endpoint does not support CUPED; lifts are unadjusted.
  Always note this in `property_analysis_findings.notes` and in the readout when
  property findings drive the recommendation.
- Do NOT silently drop `409 Conflict` property IDs. Capture them in
  `property_analysis_findings.notes` so the owner can rename the duplicate dimension
  in Eppo, and continue with the surviving canonical IDs.
- Do NOT cite a tool, PR, Datadog query, PostHog HogQL run, Snowflake result, or Notion page
  you did not actually retrieve in this analysis run.
- Do NOT score a hypothesis `HIGH` when `hypothesis_evidence[name].can_reach_high == false`.
- Do NOT cite PostHog session or funnel claims without a `posthog:run_hogql_query` result
  captured in `hypothesis_evidence` (with `evidence_id` / `raw_result_id`).
- Do NOT score `HIGH` on a hypothesis that explains a **down in-scope metric** without
  `metric_deep_dive_evidence_ids[]` pointing at the relevant `metric_deep_dives[]` evidence
  (Phase 5.7) in addition to hypothesis-specific tool evidence.

## Related skills

- [`xp-readout`](../xp-readout/SKILL.md) — generic readout guidance only.
  Discovery posts use `references/discovery-xp-review-template.md`, which
  overrides its section layout.
- [`launch-xp`](https://github.com/Faire/frontend/blob/main/.agents/skills/launch-xp/SKILL.md)
  (frontend) — opposite end of the lifecycle. The setting names this skill consumes are
  the ones `launch-xp` creates.
- [`cleanup-setting`](https://github.com/Faire/frontend/blob/main/.agents/skills/cleanup-setting/SKILL.md)
  (frontend) — what to do AFTER a CLEAN_WIN recommendation is shipped to 100%.
- [`frontend-rca-performance`](https://github.com/Faire/frontend/blob/main/.agents/skills/frontend-rca-performance/SKILL.md)
  (frontend) — delegate target for hypothesis 6.4.
