# Output contract

The agent MUST emit a structured object with these fields. **Order matters**:
`readout_markdown` always comes FIRST so the human-readable Slack body is the
first thing a consumer (Samurai, dev-portal, or a human reading the response)
sees. The structured/yaml fields follow afterward as the supporting metadata
that powers dev-portal filtering and color-coding ("show me all
`STAT_SIG_DOWN` analyses from last week"). Do not interleave structured fields
above `readout_markdown`.

```yaml
# Human-facing readout — emit first.
readout_markdown: string # the Slack-ready Section 8 Discovery XP review body

# Structured metadata — emit after readout_markdown.
outcome_shape: CLEAN_WIN | TRADEOFF | STAT_SIG_DOWN | DIRECTIONAL | FLAT | MIXED | SANITY_FAIL
recommended_action: SHIP | SHIP_NO_BANK | ROLLBACK | DO_NOT_SHIP |
  RAMP | PAUSE_RAMP | SHIP_ON_NON_INFERIORITY | EXTEND | KILL |
  HOLD_AND_FIX | RESTART | RE_RUN | ESCALATE | PARTIAL_SHIP |
  REWORK | NEEDS_HUMAN_RCA | ANALYSIS_BLOCKED
# ANALYSIS_BLOCKED is reserved for SANITY_FAIL.
sanity_checks_passed: boolean
sanity_failure_reason: string # only when sanity_checks_passed=false
sanity_check_warnings: # optional; Phase 2 non-gating findings (e.g. cure_truncated)
  - code: string
    detail: string
    affected_metrics: [string] # optional
experiment_id: number
experiment_name: string
eppo_url: string
xp_doc_url: string | null
setting_name: string
team_name: string
assignment_start_date: string
assignment_end_date: string
primary_metric_name: string
primary_metric_lift_pct: number
primary_metric_ci_lower_pct: number
primary_metric_ci_upper_pct: number
primary_metric_significant: boolean
guardrail_summary: neutral | positive | regression | mixed | incomplete
guardrail_validation:
  required_metrics: # universal two plus every live-repo row applicable to surface/platform
    - string
  missing_metrics: [string]
  live_playbook_checked: boolean
  decision: clear | non_blocking_with_mitigation | blocking | unresolved | incomplete
  regressions:
    - metric_name: string
      escalation_status: non_blocking_with_mitigation | blocking | unresolved
      source: string | null
      required_mitigation: string | null
  notes: [string]
analysis_scope:
  platform: [web | mweb | ios | android | backend | cross-platform]
  surface: string
  audience: string
  assignment_event: string
  track: STANDARD | DNH | CONTROLLED_ROLLOUT | UNKNOWN
  track_source: notion_prd | eppo_protocol | eppo_metadata | unknown
  pod_name: string
  xp_tier: 1 | 2 | 3 | unknown
  user_visible_treatment: true | false | unknown
  xp_type: DNH_INFRA | LOW_LIFT | FULL_FEATURE | BIG_BET | LEARNING_XP # legacy descriptive type; never drives the call
  decision_rule: string
  subject_type: brand | retailer | visitor
  decision_metric_count: number
  eppo_protocol: string
  confidence_methodology: sequential_hybrid_80 | fixed_sample_80 | fixed_sample_90 | unknown
  coverage_adjusted_lift_pct: number | null
  globalization_factor: number | null
  approved_alternate_decision_metrics:
    - metric_name: string
      metric_type: proxy | segment
      powered: true | false | unknown
      significant_positive: boolean
      live_approved: true | false | unknown
      approval_source: string | null
      mechanism_evidence: string | null
      qualifies: boolean
readiness_assessment:
  ready_for_review: true | false | unknown
  call_basis: sequential_early_call | target_precision_reached |
    scheduled_end_date_reached | controlled_rollout_ramp_check | not_ready | unknown
  source: eppo | notion_prd | combined | unknown
  planned_runtime_days: number | null
  planned_mde_pct: number | null
  power_target_metric: string | null
  actual_runtime_days: number | null
  powered_for_declared_mde: true | false | unknown
  owner_actions: [string]
  notes: [string]
neutral_neutral_assessment: # populated for a powered-neutral STANDARD experiment
  applicable: boolean
  passed_count: number
  criteria:
    - name: offline_quantitative_positive | offline_qualitative_improved |
        industry_standard_with_literature | long_term_or_infra_value |
        top_of_funnel_positive
      status: passed | failed | not_assessed
      evidence: string | null
  result: SHIP_NO_BANK | DO_NOT_SHIP | not_applicable
excluded_metrics:
  - metric_name: string
    status: out_of_scope | diagnostic_only | wrong_population | wrong_platform | low_base_rate_noise
    reason: string
metric_interpretation_notes:
  - metric_name: string
    polarity: higher_is_better | lower_is_better | score_higher_is_better | unknown
    note: string
statistical_method:
  eppo_view: sequential | sequential_hybrid | fixed_sample | unknown
  confidence_level: number | null
  cuped_applied: true | false | unknown
  notes: string
banking_recommendation:
  status: bank | no_bank | pending
  should_bank: boolean
  metric_name: string | null
  formula: string | null
  local_lift_pct: number | null
  globalization_factor: number | null
  strategic_multiplier: number | null
  post_incrementality_retention: 0.40
  additional_proxy_retention: number | null
  estimated_goal_impact_pct: number | null
  missing_inputs: [string]
  rationale: string
  # pending: otherwise eligible but an input is missing; should_bank=false,
  # unknown factors and final estimate remain null, and Slack says "Banking pending"
  # no_bank: ineligible; bank: should_bank=true and all formula inputs are known
implementation_prs: # from Phase 3, may be empty if not found
  - repo: string # frontend | backend | ios | android
    pr_number: number
    pr_url: string
property_analysis_findings: # from Phase 6.5; one entry per regressed in-scope metric x property
  - metric_name: string
    property_name: string
    property_id: number
    property_type: entity | metric
    overall_lift_pct: number # the unadjusted top-line lift on this metric (no CUPED)
    top_segments:
      - value: string # e.g. "European Union", "iOS App", "Inactive Insider"
        n: number # treatment + control assignments in this segment
        lift_pct: number
        ci_lower_pct: number | null
        ci_upper_pct: number | null
        p_value: number | null
    notes: string # 409 conflicts, low-cell warnings, no-CUPED reminder
tracking_validation: # from Phase 5.5; one entry per in-scope metric
  - metric_name: string
    event_name: string | null
    call_sites:
      - repo: string # frontend | backend | ios | android
        path: string
        line: number | null
    per_arm_event_counts: # map of variant_key -> event count in window
      control: number
      treatment: number
    per_arm_assignment_counts: # map of variant_key -> assignment count in window
      control: number
      treatment: number
    event_per_assignment_ratio_by_arm:
      control: number
      treatment: number
    status: ok | tracking_gap | inconclusive
    notes: string
metric_deep_dives: # Phase 5.7; one entry per down in-scope primary/guardrail/mechanism metric
  - metric_name: string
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
      evidence_id: string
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
      evidence_id: string
      status: ok | tracking_gap | inconclusive
      event_per_assignment_ratio_by_arm:
        control: number | null
        treatment: number | null
      call_site_count: number | null
    reliability_flags: [string]
    metric_moved_because: numerator_down | denominator_up | both_moved | outlier_driven | tracking_gap | rate_down_unknown | unknown
    data_story: string
mechanism_chain_validation: # Phase 5.6
  chain_steps:
    - metric_name: string
      role: string # e.g. impression, click, order
      movement: moved | flat | regressed | missing
      notes: string
  chain_coherent: boolean
  mechanism_risk_flags: [string]
decision_rule_alignment: aligns | deviates | not_specified # Phase 6.6
decision_rule_notes: [string]
precision_target_context: # Phase 6.6 — Eppo scan → Notion PRD → unknown; feeds readiness and FLAT power assessment
  precision_target_source: eppo | notion_prd | unknown_tbd
  required_n_per_arm: number | null
  ci_half_width_target_pct: number | null
  excerpt_when_notion: string | null
  notes: string
hypothesis_evidence: # Phase 7.5 — map keyed by hypothesis name; see evidence-collection.md
  <hypothesis_name>:
    required_tools_run:
      - tool: string
        status: ran | skipped | failed
        skipped_reason: string | null
    evidence_blobs:
      - evidence_id: string
        tool: string
        query_or_params_summary: string
        raw_result_id: string | null
        result_summary: string
    evidence_completeness: full | partial | missing
    can_reach_high: boolean
    affected_metrics: [string] # optional; metric names this hypothesis explains
    metric_deep_dive_evidence_ids: [string] # required when explaining a down metric; cite Phase 5.7 ids
code_grounded_signals: # from Phase 7 enrichment; tied to one of the hypothesis names
  - hypothesis: string # same enum as top_hypothesis.name
    finding: string
    repo: string
    path: string
    line: number | null
    snippet: string
    evidence_strength: WEAK | MODERATE | STRONG
top_hypothesis: # required when outcome_shape is non-clean
  name:
    string # one of the Phase 7 hypothesis names
    # ("implementation_bug" | "confounding_xp" |
    # "tracking_change" | "tracking_gap" |
    # "perf_regression" | "ux_regression" |
    # "wrong_audience" | "heterogeneous_audience_effect" |
    # "cannibalization" | "underpowered_negative" |
    # "mechanism_not_validated" |
    # "feature_not_noticed" | "no_dominant_winner" |
    # "needs_human_investigation")
  confidence: LOW | MEDIUM | HIGH
  supporting_evidence: # each bullet MUST cite evidence_id from hypothesis_evidence[name] or a tool-returned URL/id
    - string
  recommended_action: SHIP | SHIP_NO_BANK | ROLLBACK | DO_NOT_SHIP |
    RAMP | PAUSE_RAMP | SHIP_ON_NON_INFERIORITY | EXTEND | KILL |
    HOLD_AND_FIX | RESTART | RE_RUN | ESCALATE | PARTIAL_SHIP |
    REWORK | NEEDS_HUMAN_RCA | ANALYSIS_BLOCKED # compatibility mirror; must equal top-level recommended_action
alternative_hypotheses: # max 2; same shape as top_hypothesis
  - name: string
    confidence: LOW | MEDIUM | HIGH
    supporting_evidence: [string]
    recommended_action: string
handoff: # populated when delegating
  agent: faire_rca | frontend-rca-performance | null
  reason: string
review_requirements:
  ready_to_post: boolean # false for SANITY_FAIL or any required human completion
  screenshots_required: boolean # true when user_visible_treatment is true or unknown
  screenshots_available: true | false | unknown
  missing_inputs: [string]
  review_requested: "@discovery-pillar-leads"
  cc: [string]
```
