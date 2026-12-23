# Property Analysis (Eppo Metric Exploration)

Use this reference when running Phase 6.5 property-analysis discovery (between
Phase 6 outcome classification and Phase 7 hypothesis taxonomy) via the
`eppo:search_eppo_properties` and `eppo:get_eppo_property_analysis` MCP tools.
These are the programmatic equivalent of Eppo's "Metric Exploration" UI.

Phase 6.5 is a **discovery** step, not a post-hoc validation. Its output is
consumed by Phase 7 hypothesis generation (to fire `heterogeneous_audience_effect`)
and by Phase 7 code-grounded enrichment (to grep the rollout PR diff for the
right country / locale / currency / platform conditional).

## When to run

Run property analysis on every regressed in-scope metric. Specifically:

- `outcome_shape: STAT_SIG_DOWN` — run on the primary metric and any regressed
  in-scope guardrail.
- `outcome_shape: TRADEOFF` — run on each regressed in-scope guardrail.
- `outcome_shape: MIXED` — run on the metric driving the disagreement.
- `outcome_shape: CLEAN_WIN` — still run on any single in-scope guardrail that
  regressed inside an otherwise green run; segment heterogeneity is the cheapest
  signal that "the win is real except for one segment".
- `outcome_shape: DIRECTIONAL` — run on the primary metric only when the absolute
  effect is large (>= 5%) but stat-sig has not been reached; helps identify
  whether a segment drives the result before the track-aware action is chosen.
- `outcome_shape: FLAT` — skip; property analysis on noise is itself noise.
- `outcome_shape: SANITY_FAIL` — skip; sanity must pass first.

Do NOT run property analysis on out-of-scope metrics. The signal will be
misleading because the segment populations don't match the treatment surface.

## Picking properties

1. Call `eppo:search_eppo_properties` once with `property_type: "all"` to enumerate
   the available properties for the experiment's entity. Returned properties have a
   `property_id` and a `property_type` (`entity` for dimensions, `metric` for
   metric-event dimensions).
2. Always include these "default" properties when they exist:
   - **Country / geo** (commonly named `country`, `region`, `marketplace_country`).
   - **Platform / surface** (commonly `platform`, `app_os`, `client_platform`).
   - **Retailer lifecycle** (commonly `retailer_lifecycle`, `lifecycle_stage`).
   - **Insider / membership status**.
   - **First-30d / new-vs-existing status**.
3. Add properties that match the experiment's hypothesised audience: a brand-side XP
   should slice on brand category; a checkout XP should slice on cart size, cart
   currency, etc.
4. Skip properties whose name suggests it duplicates one already picked (see the
   409 conflict gotcha below).

## Calling `get_eppo_property_analysis`

For each (regressed metric, picked property) pair:

```jsonc
{
  "experiment_id": <id>,
  "metric_id": <metric_id from get_eppo_experiment_results>,
  "property_id": <property_id from search_eppo_properties>,
  "property_type": "entity" | "metric",
  "page_size": 50  // Eppo max
}
```

If you need more than 50 segment values, paginate with `page`. In practice the
top 10-20 segments by sample size capture the decision-relevant story.

## The 409 Conflict gotcha

Eppo returns `409 Conflict` when a property ID duplicates the dimension name of
another property already wired into the experiment. The user has observed this
with property IDs `15057` / `15058` duplicating `7907` / `7910` for the same
experiment.

When a 409 fires:

1. Log the failing property ID and the message returned by Eppo.
2. Look at the property name returned by `search_eppo_properties` and find the
   surviving canonical property with the same name.
3. Continue analysis with the canonical ID.
4. Record both IDs in `property_analysis_findings[i].notes`, e.g.
   `"409 Conflict on property 15057 (Country); using canonical 7908. Owner should
rename or merge the duplicate in Eppo."`. This is the only way the dimension
   actually gets fixed in Eppo.

Do NOT silently drop the failing property — the readout owner needs to know that
Eppo's data model is inconsistent for this experiment.

## CUPED is not supported

`get_eppo_property_analysis` does NOT apply CUPED, even when the top-line results
do (`hasCupedResults: true`). This means:

- The lifts you see per segment may differ from what users see in the Eppo UI's
  CUPED-adjusted overall view.
- Always state in the readout that property-analysis lifts are unadjusted.
- Do NOT compare a CUPED-adjusted overall lift to an unadjusted segment lift and
  conclude that "segment X is twice as bad as the average". Compare unadjusted to
  unadjusted: also pull the unadjusted overall lift via `get_eppo_experiment_results`
  with CUPED disabled or by reading the `metricSummary.lift` (uncorrected) field
  when present.

## Interpreting findings

A segment is decision-relevant when:

1. Its sample size is non-trivial — at least 1,000 assignments per arm in that
   segment, and at least 5% of the total experiment population. Smaller cells are
   diagnostic only.
2. Its lift differs materially from the overall unadjusted lift — at minimum 1.5x
   the absolute magnitude (e.g. overall -7% and segment -20%) OR opposite sign.
3. Its CI does not fully overlap the overall CI. If the segment CI fully overlaps,
   you have not learned anything about heterogeneity.

For each material segment, write one bullet:

```text
- {property_name} = {value}: lift {lift_pct} [{ci_lower}, {ci_upper}]; n={n}
```

Do NOT stack three segments that are subsets of each other (e.g. `country=GB`,
`region=Europe`, `platform=Web` for the same retailers) — pick the most specific
segment that explains the result.

## Tying findings back to code

Property analysis is most powerful when its output drives a code search. After
ranking segments:

1. Identify the top divergent segment (e.g. `country = European Union`).
2. Hand off to Phase 7 enrichment: search the rollout PR diff for code paths
   conditional on that segment (locale, currency, country, platform). Patterns are
   in `code-grounded-hypotheses.md`.
3. If a conditional code path is found, the supporting evidence for
   `heterogeneous_audience_effect` is HIGH. If none is found, keep the hypothesis
   at MEDIUM and add `wrong_audience` as an alternative.

## Examples

### Example 1: Geographic regression

Property `country` (id 7908) on a primary metric showing -9% overall:

```text
- USA: -0.8% [-3.1, +1.5]; n=100,000  (essentially flat)
- European Union: -30% [-42, -18]; p=0.007; n=8,400
- UK: -22% [-39, -3]; n=4,200
- Canada: -22%; n=3,800
- AU-NZ: -2.5%; n=5,100
```

Decision: the loss is concentrated in EU/UK/CA. Recommend code search for
locale/currency conditionals before recommending KILL.

### Example 2: Platform regression on a web-only XP

Property `platform` (id 7909) on a web-only setting:

```text
- Desktop: -3% [-5, -1]; n=80,000
- Mobile Web: -21% [-44, +5]; p=0.16; n=12,000
- iOS App: -33% [-58, -3]; n=6,000
- Android App: extreme negative; n=200  (treat as noise)
```

Decision: even though the XP is web-only by FSL targeting, the iOS/Android cells
have non-zero assignments. Either the FSL targeting is leaking, or the assignment
event is upstream of the platform fork. This is a `wrong_audience` signal, not a
`heterogeneous_audience_effect`.

## Output

Populate `property_analysis_findings` in the output contract for every metric
analyzed. One entry per (metric, property) pair. Set `notes` whenever a 409 fires
or a segment was dropped for low sample size.
