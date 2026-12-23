# `faire_xp_analyze` — Workflow Diagram

Visual reference for humans. The authoritative behaviour lives in
[`SKILL.md`](SKILL.md), the per-phase reference files in [`references/`](references/),
and the operation graph in
[`faire-agentic-workflows/xp-ops/faire-xp-analyze.yaml`](../../faire-agentic-workflows/xp-ops/faire-xp-analyze.yaml).

> **Keep this diagram in sync with the skill.**
> If you change any of the following, update this file in the same PR:
>
> - operations or `depends_on` edges in `faire-xp-analyze.yaml`
> - phase ordering or critical safeguards in `SKILL.md`
> - tools the operations call (the MCP labels on each node)
>
> The diagram is Mermaid — edit the source below, no image regeneration needed.
> Open this file on GitHub or in any Markdown viewer with Mermaid support.

## Workflow diagram

This is the **single** workflow figure: every YAML operation from
`faire-xp-analyze.yaml`, every `depends_on` edge, and both decision gates. The
Phase-2 gate is enforced with `when:` on Phases 5–12: failures skip expensive
analysis and flow to a blocked Phase-13 draft. Read it top to bottom within
each subgraph; arrows show what must finish before the next step can run.

Sub-phases (5.5, 5.6, 5.7, 6.5, 6.6, 7.5, 8–11) are named in the table below; phases 8–11
also appear in [Inside generate_hypotheses (7–11)](#inside-generate_hypotheses-phases-7-to-11).

```mermaid
flowchart TB
    INPUT([Input: Eppo URL, experiment ID, or setting name])

    subgraph S14["Phases 1–4 — setup"]
        OP_ID["1 · Identify experiment"]
        OP_SANITY["2 · Sanity checks (gating)"]
        OP_CODE["3 · Locate code and PRs"]
        OP_SCOPE["4 · Derive scope + Discovery track"]
    end

    subgraph S5["Phase 5 — metric validation"]
        OP_DEFS["5 · Metric definitions and polarity"]
        OP_TRACK["5.5 · Validate tracking (gating)"]
        OP_CHAIN["5.6 · Mechanism chain"]
        OP_DEEP["5.7 · Metric deep dives"]
    end

    subgraph S6["Phase 6 — outcome"]
        OP_CLS["6 · Classify outcome shape"]
        OP_RULE["6.6 · Reconcile rule + readiness"]
        OP_PROP["6.5 · Property analysis"]
    end

    subgraph S7["Phases 7–7.5 — hypotheses"]
        OP_ENRICH["7 · Enrich with code"]
        OP_EV["7.5 · Collect evidence"]
        OP_HYP["7 · Generate hypotheses + track-aware call (includes 8–11)"]
    end

    subgraph S1213["Phases 12–13 — ship the readout"]
        OP_BANK["12 · Banking recommendation"]
        OP_READ["13 · Slack-ready readout"]
    end

    OUTPUT([Output: readout and structured fields])

    STOP_GATE([Blocked draft: SANITY_FAIL])
    HOLD_GATE([Stop: HOLD_AND_FIX])

    INPUT --> OP_ID --> OP_SANITY --> OP_CODE --> OP_SCOPE
    OP_SANITY -.->|gating check fails| STOP_GATE
    STOP_GATE --> OP_READ
    OP_TRACK -.->|tracking gap on primary| HOLD_GATE

    OP_SANITY --> OP_DEFS
    OP_SCOPE --> OP_DEFS
    OP_DEFS --> OP_TRACK
    OP_CODE --> OP_TRACK
    OP_ID --> OP_DEEP
    OP_TRACK --> OP_DEEP
    OP_DEFS --> OP_DEEP
    OP_SCOPE --> OP_DEEP
    OP_TRACK --> OP_CHAIN
    OP_DEFS --> OP_CHAIN
    OP_DEEP --> OP_CHAIN
    OP_DEFS --> OP_CLS
    OP_SCOPE --> OP_CLS
    OP_TRACK --> OP_CLS
    OP_DEEP --> OP_CLS
    OP_CHAIN --> OP_CLS
    OP_CLS --> OP_RULE
    OP_SCOPE --> OP_RULE
    OP_CLS --> OP_PROP
    OP_RULE --> OP_PROP
    OP_CODE --> OP_ENRICH
    OP_PROP --> OP_ENRICH
    OP_TRACK --> OP_ENRICH
    OP_ENRICH --> OP_EV
    OP_CLS --> OP_EV
    OP_PROP --> OP_EV
    OP_CODE --> OP_EV
    OP_DEFS --> OP_EV
    OP_TRACK --> OP_EV
    OP_DEEP --> OP_EV
    OP_CHAIN --> OP_EV
    OP_EV --> OP_HYP
    OP_CLS --> OP_HYP
    OP_PROP --> OP_HYP
    OP_ENRICH --> OP_HYP
    OP_RULE --> OP_HYP
    OP_CHAIN --> OP_HYP
    OP_DEEP --> OP_HYP
    OP_HYP --> OP_BANK --> OP_READ --> OUTPUT
    OP_SANITY --> OP_READ
    OP_SCOPE --> OP_READ

    classDef gate stroke:#b00020,stroke-width:2px
    classDef discovery stroke:#0b5394,stroke-width:1px
    classDef synthesis stroke:#137333,stroke-width:2px
    classDef stop stroke:#b00020,stroke-dasharray:4 2
    class OP_SANITY,OP_TRACK gate
    class OP_PROP,OP_DEEP,OP_CHAIN discovery
    class OP_BANK,OP_READ synthesis
    class STOP_GATE,HOLD_GATE stop

    click INPUT href "SKILL.md#required-inputs" "Required inputs"
    click OP_ID href "SKILL.md#phase-1-resolve-experiment-identity" "Phase 1"
    click OP_SANITY href "references/workflow-phases.md#phase-2-pre-analysis-sanity-checks" "Phase 2"
    click OP_CODE href "references/workflow-phases.md#phase-3-locate-implementation-code" "Phase 3"
    click OP_SCOPE href "references/workflow-phases.md#phase-4-derive-analysis-scope" "Phase 4"
    click OP_DEFS href "references/workflow-phases.md#phase-5-metric-definitions-and-polarity" "Phase 5"
    click OP_TRACK href "references/tracking-integrity.md" "Phase 5.5 tracking"
    click OP_DEEP href "references/metric-deep-dives.md" "Phase 5.7 deep dives"
    click OP_CHAIN href "references/workflow-phases.md#phase-56-mechanism-chain-validation" "Phase 5.6"
    click OP_CLS href "references/workflow-phases.md#phase-6-outcome-classification" "Phase 6"
    click OP_RULE href "references/workflow-phases.md#phase-66-decision-rule-reconciliation" "Phase 6.6"
    click OP_PROP href "references/property-analysis.md" "Phase 6.5"
    click OP_ENRICH href "references/code-grounded-hypotheses.md" "Phase 7 enrich"
    click OP_EV href "references/evidence-collection.md" "Phase 7.5 evidence"
    click OP_HYP href "references/hypothesis-taxonomy.md" "Phase 7 generate"
    click OP_BANK href "references/banking-decisions.md" "Phase 12"
    click OP_READ href "references/discovery-xp-review-template.md" "Phase 13"
    click OUTPUT href "references/output-contract.md" "Output contract"
    click STOP_GATE href "references/workflow-phases.md#phase-2-pre-analysis-sanity-checks" "SANITY_FAIL"
    click HOLD_GATE href "references/tracking-integrity.md" "HOLD_AND_FIX"
```

**Legend:** red border = gating operation; blue border = discovery / evidence; green border =
final deliverables; dashed red = early exit (not a YAML operation). **Click a box** to open
the matching skill reference.

## What each phase does

Click an operation name for the full procedure. The **What it does** column is a short
summary; the linked reference is authoritative.

| #    | Operation                                                                                            | What it does                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          | Key outputs                                                                                                      |
| ---- | ---------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------- |
| 1    | [`resolve_experiment_identity`](SKILL.md#phase-1-resolve-experiment-identity)                        | Resolve a numeric `experiment_id` from URL or search; pull Eppo **search** row (title, key, tags) and **results** payload (arms, lifts, CIs, p-values, assignment counts, dates, CUPED flags); derive `setting_name`; resolve the XP-doc URL from input or Eppo Overview without fabricating one; fail `SANITY_FAIL` if no variations or metrics.                                                                                                                                                                                                     | `experiment_id`, `experiment_name`, `eppo_url`, `xp_doc_url`, `setting_name`, merged Eppo metadata               |
| 2    | [`pre_analysis_sanity_checks`](references/workflow-phases.md#phase-2-pre-analysis-sanity-checks)     | Run **gating** checks 1, 3–6, and 8 (assignments, SRM ±2pp, instrumentation churn, confounding XPs, Eppo freshness, under-bucketing). Failures skip Phases 5–12 via YAML `when:` guards and produce a blocked Phase-13 draft. **Checks 2 and 7** (underpower and curing) are warnings / decision limitations, not `SANITY_FAIL`; underpower feeds readiness and track-aware call rules.                                                                                                                                                               | `sanity_checks_passed`; on integrity fail → `SANITY_FAIL`; `sanity_check_warnings` for underpower/curing         |
| 3    | [`locate_implementation_code`](references/workflow-phases.md#phase-3-locate-implementation-code)     | Search `Faire/frontend`, `backend`, `ios`, `android` anchored on `setting_name`; collect rollout PRs with repo/number/URL/files; fetch **full PR diffs** (needed later for grep: locale branches, removed `track()`, async paths); if an FSL file exists, read `trafficBps` and targeting.                                                                                                                                                                                                                                                            | `implementation_prs[]` with cached diffs; optional FSL snapshot                                                  |
| 4    | [`derive_analysis_scope`](references/workflow-phases.md#phase-4-derive-analysis-scope)               | Before interpreting metrics: resolve Discovery **track** (Standard / DNH / Controlled Rollout / Unknown), source, pod, tier, platform/surface/audience, assignment event, user-visible-treatment status, legacy xp_type, decision rule, subject key, protocol/method hints, and globalization fields. Validate the two universal Marketplace Confirmed guardrails plus every applicable live-repo surface/platform guardrail, and build powered/approved/mechanistic alternate proxy/segment candidates; classify metrics by scope.                   | `analysis_scope` (including `approved_alternate_decision_metrics`), `guardrail_validation`, `excluded_metrics[]` |
| 5    | [`lookup_metric_definitions`](references/workflow-phases.md#phase-5-metric-definitions-and-polarity) | For each relevant metric: `search_eppo_metric` + GitHub search under `Faire/datascience` for canonical SQL/YAML; capture path, owner, last-modified, **polarity** (`higher_is_better`, `lower_is_better`, `score_higher_is_better`, or `unknown`).                                                                                                                                                                                                                                                                                                    | Per-metric definition record + polarity for interpretation                                                       |
| 5.5  | [`validate_metric_tracking`](references/tracking-integrity.md)                                       | For each **in-scope** metric (except speed-score RUM composites): resolve underlying `eventName`, find call sites in code, Snowflake **per-arm** events vs assignments → `events_per_assignment`; classify `ok` / `tracking_gap` / `inconclusive`. **Primary `tracking_gap` → do not** treat as regression in Phase 6; top hypothesis `tracking_gap` + `HOLD_AND_FIX`.                                                                                                                                                                                | `tracking_validation[]`; may force readout action `HOLD_AND_FIX`                                                 |
| 5.6  | [`validate_mechanism_chain`](references/workflow-phases.md#phase-56-mechanism-chain-validation)      | After tracking OK: build intended funnel/mechanism chain from PRD/metrics; check each step’s directional coherence vs polarity; does **not** override classification — feeds `mechanism_not_validated` style hypotheses when incoherent.                                                                                                                                                                                                                                                                                                              | `mechanism_chain_validation` (`chain_steps[]`, `chain_coherent`, flags)                                          |
| 5.7  | [`run_metric_deep_dives`](references/metric-deep-dives.md)                                           | **Before** Phase 6: one `metric_deep_dives[]` packet per in-scope primary/guardrail/mechanism metric hitting triggers (`stat_sig_bad`, material negative flat, or `tracking_gap`). Each packet: Eppo read, definition narrative, Snowflake decomposition + stable `evidence_id`, embedded tracking slice, `data_story`. Hypotheses explaining a down metric must cite these IDs for HIGH.                                                                                                                                                             | `metric_deep_dives[]`                                                                                            |
| 6    | [`classify_outcome_shape`](references/workflow-phases.md#phase-6-outcome-classification)             | Classify using **only in-scope** primaries and guardrails; apply polarity; respect tracking gate (no regression label for `tracking_gap` primaries). Shapes: `CLEAN_WIN`, `TRADEOFF`, `STAT_SIG_DOWN`, `DIRECTIONAL`, `FLAT`, `MIXED`; use `mechanism_chain_validation` as context only.                                                                                                                                                                                                                                                              | `outcome_shape`, `regressed_in_scope_metrics`, guardrail summary fields                                          |
| 6.6  | [`reconcile_decision_rule`](references/workflow-phases.md#phase-66-decision-rule-reconciliation)     | Runs **after** Phase 6, **before** 6.5. Fetches the XP doc when available; compares the pre-registered rule to the observed shape and extracts planned runtime/MDE, actual runtime, power status, and a supported call basis (sequential early, target precision, scheduled end, ramp check, not ready, unknown). A raw `assignmentEndDate` alone does not establish a scheduled call.                                                                                                                                                                | `decision_rule_alignment`, `decision_rule_notes`, `precision_target_context`, `readiness_assessment`             |
| 6.5  | [`run_property_analysis`](references/property-analysis.md)                                           | Runs **after** 6.6 (YAML `depends_on` on `reconcile_decision_rule`). **Discovery** (not Phase 11): for each regressed in-scope metric (or large directional primary, or regressed guardrail in an otherwise clean win), enumerate properties then `get_eppo_property_analysis` — always try geo, platform/OS, lifecycle, insider; align with PRD/FSL audience. Surfaces segments for Phase 7 grep. **Skip** when no regressed metrics and shape is `CLEAN_WIN`, `FLAT`, or `SANITY_FAIL`. Property lifts are **not** CUPED — call that out when used. | `property_analysis_findings[]`                                                                                   |
| 7    | [`enrich_hypotheses_with_code`](references/code-grounded-hypotheses.md)                              | Grep rollout **diffs** for taxonomy patterns (locale, tracking removal, perf paths, flags) informed by 6.5 segments; attach code pointers to candidate hypotheses.                                                                                                                                                                                                                                                                                                                                                                                    | Enriched hypothesis candidates for evidence collection and synthesis                                             |
| 7.5  | [`collect_hypothesis_evidence`](references/evidence-collection.md)                                   | Mandatory tool passes per hypothesis type (Datadog, PostHog HogQL, Snowflake, GitHub, Eppo as required); build `hypothesis_evidence` with `can_reach_high` and `supporting_evidence[]` (`raw_result_id` / `evidence_id` citations). Down-metric hypotheses need `metric_deep_dive_evidence_ids`.                                                                                                                                                                                                                                                      | `hypothesis_evidence`, per-hypothesis `can_reach_high`                                                           |
| 7→11 | [`generate_hypotheses`](references/hypothesis-taxonomy.md)                                           | Single YAML op, multiple skill phases: **(7)** walk the evidence taxonomy for negative/tradeoff paths; **(8–10)** handle shape-specific evidence; **(11)** apply cross-cutting checks and the Discovery track/readiness overlay. Standard, DNH, and Controlled Rollout have different permitted actions; missing guardrails or unknown track block a clean call.                                                                                                                                                                                      | `recommended_action`, `top_hypothesis`, alternatives, `neutral_neutral_assessment`, shape-specific fields        |
| 8    | _(inside [`generate_hypotheses`](references/hypothesis-taxonomy.md))_                                | **`DIRECTIONAL`:** establish readiness, power, and sequential-view rules first. A Standard XP may use the explicit powered/live-approved/mechanistic alternate-metric path; otherwise a powered-neutral Standard uses the 3-of-5 checklist. DNH may ship no-bank only when powered, and Controlled Rollout uses ramp guardrails.                                                                                                                                                                                                                      | Track-aware directional recommendation + sequential caveats                                                      |
| 9    | _(inside `generate_hypotheses`)_                                                                     | **`FLAT`:** verify exposure; resolve precision target and pre-registered call basis; emit `power_assessment`; then apply track rules (qualified Standard alternate-metric win, otherwise the 3-of-5 ship-no-bank gate; powered `DNH` no-harm call; Controlled Rollout ramp check; otherwise extend/escalate).                                                                                                                                                                                                                                         | `power_assessment`, `neutral_neutral_assessment`, readiness provenance                                           |
| 10   | _(inside `generate_hypotheses`)_                                                                     | **`MIXED`:** pick dominant winner by primary + guardrail health → `PARTIAL_SHIP`; else kill loser arm and recommend **two-arm** follow-up between strongest variant and control.                                                                                                                                                                                                                                                                                                                                                                      | Partial-ship or rerun guidance                                                                                   |
| 11   | _(inside `generate_hypotheses`)_                                                                     | **All shapes:** novelty/primacy split; statistical method + CUPED honesty; CI reporting as Eppo returns; decision criteria; track/readiness; universal and live-repo surface/platform guardrails; approved primary/proxy eligibility; bleed-through; halo/cannibalization; explicit pre-registered MDE/multi-primary protocols; EUR 80% convention. **Not** where property analysis runs — that stays in 6.5.                                                                                                                                         | Cross-cutting caveats feeding `*Learnings & Next Steps*`                                                         |
| 12   | [`build_banking_recommendation`](references/banking-decisions.md)                                    | Bank only eligible `STANDARD` ships, including the explicit qualified alternate-metric path. Reconcile OV vs BO/AOV, start from the widest eligible metric, apply approved 3×/5× segment multipliers, retain 40% after the canonical 60% haircut, and apply any approved proxy retention. DNH, Controlled Rollout, neutral without a qualifying alternate, unknown-track, or incomplete/unresolved-guardrail outcomes never bank. Missing factors produce `Banking pending`, not a final estimate.                                                    | `banking_recommendation` with status, explicit factors, and missing inputs                                       |
| 13   | [`synthesize_readout`](references/discovery-xp-review-template.md)                                   | Assemble the mandatory Section 8 **Slack mrkdwn** body: recommendation title + links; Context; Setup; grouped Primary/Secondary/Guardrail metrics with point estimates and CIs; Recommendation + banking math; Learnings & Next Steps; `@discovery-pillar-leads`; cc. Add screenshot owner action where applicable and set `ready_to_post=false` for missing required human inputs or a blocked analysis. Do not use the generic xp-readout section layout.                                                                                           | `readout_markdown` + full `analysis_summary` per [output contract](references/output-contract.md)                |

**`7→11`:** one YAML operation (`generate_hypotheses`) whose prompt implements skill phase **7**
(taxonomy + confidence + action) and **phases 8–10** as `outcome_shape` branches, then **phase 11**
for every shape. Rows **8–11** in the table unpack those branches; the [branch diagram](#inside-generate_hypotheses-phases-7-to-11) shows the same split.

## Inside generate_hypotheses (phases 7 to 11)

Phases 8, 9, 10, 11 are not separate YAML operations — they're branches inside the prompt
of `generate_hypotheses`. The agent runs one shape branch (7 / 8 / 9 / 10) and then always
runs 11.

```mermaid
flowchart TB
    BR{"Branch on outcome shape"}
    BR -->|"STAT_SIG_DOWN, TRADEOFF, or partial CLEAN_WIN"| N7["Phase 7: Walk hypothesis taxonomy &amp; assign confidence"]
    BR -->|"DIRECTIONAL"| N8["Phase 8: Apply non-inferiority &amp; sequential-test rules"]
    BR -->|"FLAT"| N9["Phase 9: Verify exposure and compute power assessment"]
    BR -->|"MIXED"| N10["Phase 10: Identify dominant arm &amp; recommend two-arm rerun"]
    N7 --> N11["Phase 11: Cross-cutting checks (novelty, halo, bleed-through, MDE, EUR)"]
    N8 --> N11
    N9 --> N11
    N10 --> N11

    click N7 "references/workflow-phases.md#phase-7-hypothesis-taxonomy-code-enrichment-and-evidence-collection" "Phase 7"
    click N8 "references/workflow-phases.md#phase-8-directional-handling" "Phase 8"
    click N9 "references/workflow-phases.md#phase-9-flat-handling" "Phase 9"
    click N10 "references/workflow-phases.md#phase-10-mixed-handling" "Phase 10"
    click N11 "references/workflow-phases.md#phase-11-cross-cutting-checks" "Phase 11"
```

## Critical control flow

Integrity gates determine whether evidence is usable; track and readiness
determine what action that evidence permits.

```mermaid
flowchart LR
    A["Phase 2: Sanity checks"] -->|"gating check fails"| FAIL([Stop · return SANITY_FAIL])
    A -->|"passes"| B["Phase 5.5: Tracking validation"]
    B -->|"tracking gap on primary metric"| HOLD([Stop · return HOLD_AND_FIX])
    B -->|"tracking ok"| C["Phase 6: Classify outcome"]
    C -->|"negative, tradeoff, mixed, or regressed guardrail"| D["Phases 6.5 + 7 + 7.5: Property analysis, code enrichment, evidence collection"]
    D --> E{"Phase 7.5: Can any hypothesis reach HIGH?"}
    E -->|"yes, cited evidence"| T["Apply track + readiness + required-guardrail rules"]
    E -->|"no"| MED([Cap confidence at MEDIUM · escalate to NEEDS_HUMAN_RCA if none reach HIGH])
    C -->|"clean / neutral / directional"| T
    T -->|"Standard primary or qualified-alternate win"| SHIP([SHIP · Phase 12 may bank])
    T -->|"Powered DNH neutral/positive"| NOBANK([SHIP_NO_BANK])
    T -->|"Controlled guardrails clean"| RAMP([RAMP])
    T -->|"not ready / missing guardrail / unknown track"| BLOCK([EXTEND · PAUSE · ESCALATE])

    classDef terminal stroke:#137333,stroke-width:2px
    classDef stop stroke:#b00020,stroke-width:2px
    class SHIP,NOBANK,RAMP terminal
    class FAIL,HOLD,MED,BLOCK stop
```

## Tool surface

Every operation consults a subset of these MCPs. The agent profile pins them in
`enabled_mcps`; this section is purely informational.

| MCP                                             | Used by phases                                                                            |
| ----------------------------------------------- | ----------------------------------------------------------------------------------------- |
| `eppo` (results, search, property)              | 1, 5, 6.5, 7.5, 8–11 (via `generate_hypotheses` prompt)                                   |
| `github-remote` (code, PRs, file content)       | 3, 5, 5.5, 7, 7.5                                                                         |
| `snowflake` (`snowflake_query`)                 | 5.5 (tracking), 5.7 (deep dives), 7.5 (additional checks)                                 |
| `posthog` (`run_hogql_query`)                   | 7.5 (mandatory for `ux_regression` HIGH)                                                  |
| `datadog` (logs, event aggregation)             | 7.5 (`perf_regression`, `implementation_bug`)                                             |
| `notion` (`search_notion`, `fetch_notion_page`) | 4 (track/audience + live guardrail/approved-metric policy), 6.6 (decision rule/readiness) |
