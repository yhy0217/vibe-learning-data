# Hypothesis Evidence Collection (Phase 7.5)

This reference defines the **mandatory tool contract** before any hypothesis can be scored
`HIGH`. It backs `collect_hypothesis_evidence` in the `faire_xp_analyze` agent profile and
the cite-or-downgrade rules in `../SKILL.md`.

## Why this exists

Phases 5.5, **5.7 (`metric-deep-dives.md`)**, and 6.5 force real queries for tracking, per-metric
Snowflake decomposition, and heterogeneity. Other hypotheses
used to be scored inside a single LLM step with no required tool trace — enabling fabricated
`supporting_evidence[]`. Phase 7.5 **gates** `HIGH` on real tool payloads keyed by hypothesis.

## Output: `hypothesis_evidence`

Top-level shape: a JSON **object** keyed by hypothesis `name` (same strings as
`hypothesis-taxonomy.md` plus `mechanism_not_validated`).

Per-key object:

```yaml
affected_metrics: [string] # optional; which metric names this hypothesis explains
metric_deep_dive_evidence_ids: [string] # REQUIRED when explaining any down in-scope metric
required_tools_run:
  - tool: string # e.g. datadog:get_datadog_event_aggregation
    status: ran | skipped | failed
    skipped_reason: string | null
evidence_blobs:
  - evidence_id: string # stable id you assign, e.g. dd-agg-2025-05-01-errors
    tool: string
    query_or_params_summary: string # human-readable filter / HogQL gist
    raw_result_id: string | null # MCP-returned handle / query id when available
    result_summary: string # counts, arms, top group-bys — factual only
evidence_completeness: full | partial | missing
can_reach_high: boolean
```

### Down-metric linkage (Phase 5.7)

When a hypothesis explains **why a specific down in-scope metric moved**, populate
`metric_deep_dive_evidence_ids[]` with ids from `metric_deep_dives[]`
(`references/metric-deep-dives.md` — typically `snowflake_decomposition.evidence_id` and/or
`tracking_evidence.evidence_id`) and set `affected_metrics[]` to those metric names.

`HIGH` requires **non-empty** `metric_deep_dive_evidence_ids[]` for those hypotheses **plus**
the hypothesis-specific tools in the table below. Purely experiment-level hypotheses
(`confounding_xp`, `wrong_audience`) should still attach the **primary** metric's deep-dive ids
when `outcome_shape` is `STAT_SIG_DOWN` so the narrative stays data-grounded.

### `can_reach_high` rules

- **`true`**: every **required** tool for that hypothesis ran successfully and returned an
  on-point, non-empty signal (or defensibly conclusive negative evidence, e.g. zero errors in
  both arms for implementation_bug only when the query scope was correct and wide enough).
- **`false`**: any required tool was not run, failed, returned empty/inconclusive results, or
  the hypothesis is not applicable but was examined anyway.

When `can_reach_high == false`, `top_hypothesis.confidence` for that name **MUST** cap at
`MEDIUM` regardless of code-diff strength.

### `supporting_evidence[]` contract

Each bullet in `supporting_evidence` MUST either:

1. Cite an `evidence_id` from `hypothesis_evidence[name].evidence_blobs`, or
2. Cite an `evidence_id` from `metric_deep_dives[]` (`snowflake_decomposition` / `tracking_evidence`
   / `optional_surface_evidence`) when explaining a down metric, or
3. Cite a verifiable URL / PR / Notion page **returned by a tool in this run** (include the
   tool name in the same bullet).

Free-text "Datadog showed …" without `evidence_id` or `raw_result_id` is a **contract
violation** — downgrade confidence and record the gap in `handoff.reason` when unavoidable.

## Required tools by hypothesis

| Hypothesis                      | Required tools (HIGH gate)                                                                                                                                                                                                                         |
| ------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `implementation_bug`            | `datadog:get_datadog_event_aggregation` — filter treatment variant + setting + errors; group by error fingerprint / `@error.message`. Treatment-only stack traces vs control required for HIGH.                                                    |
| `perf_regression`               | `datadog:get_datadog_event_aggregation` on RUM / web vitals (LCP, INP, TTFB, UPLT) by `experiment_variant`. Pair with score polarity from metric metadata.                                                                                         |
| `ux_regression`                 | `posthog:run_hogql_query` — session-level counts on the regressed surface per arm (clicks, submits, modal opens). **PostHog must be allow-listed** on the agent.                                                                                   |
| `confounding_xp`                | `eppo:search_eppo_experiments` over `[assignmentStartDate, assignmentEndDate]` **and** `github-remote:search_github_pull_requests` for merged PRs touching rollout paths in-window.                                                                |
| `tracking_change`               | `github-remote:get_file_contents` / history on `metric_definitions[].definition_path` in-window **plus** product-repo PR sweep for the metric `eventName`.                                                                                         |
| `wrong_audience`                | `notion:fetch_notion_page` when an XP doc was resolved from Eppo or `notion_doc_id`, diffed to FSL `targetingFilters`. Without Notion (and no embedded PRD elsewhere), `can_reach_high=false` unless audience mismatch is provable from FSL alone. |
| `cannibalization`               | Programmatic scan of `variations[].metrics[]` for inverse-correlated pairs — **no invented correlations**. Optional `search_eppo_metric` for pillar/family context.                                                                                |
| `underpowered_negative`         | Pure math from Eppo assignment counts + MDE + daily rate — no MCP. `can_reach_high=true` when inputs suffice.                                                                                                                                      |
| `tracking_gap`                  | Re-embed Phase 5.5 `tracking_validation` row as `evidence_blobs` with stable `evidence_id`. `can_reach_high` mirrors whether Phase 5.5 produced a decisive `tracking_gap` vs `inconclusive`.                                                       |
| `heterogeneous_audience_effect` | Re-embed Phase 6.5 `property_analysis_findings` slices as `evidence_blobs`. `can_reach_high` true when a qualifying segment exists per property-analysis rules.                                                                                    |
| `mechanism_not_validated`       | Attach Phase 5.6 `mechanism_chain_validation` JSON as blob; `can_reach_high=true` when `chain_coherent:false` or non-empty `mechanism_risk_flags`.                                                                                                 |

## Cross-links

- Metric-level packets before hypotheses: `metric-deep-dives.md`
- Hypothesis narratives and actions: `hypothesis-taxonomy.md`
- Code patterns (supporting, not sufficient alone for HIGH): `code-grounded-hypotheses.md`
- Eppo statistical quirks that affect evidence timing: `eppo-metric-conventions.md`
