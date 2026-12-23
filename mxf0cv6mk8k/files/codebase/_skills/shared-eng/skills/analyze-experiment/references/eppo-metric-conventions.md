# Eppo & Metric Conventions (Faire University alignment)

Single reference for Eppo **gotchas** that affect whether metrics are trustworthy for
decisions, how CIs should be read, and how banking lifts relate to local vs global impact.

## Refresh before reading

Eppo's ~**2-day lookback** can leave metrics silently stale when an upstream
pipeline was delayed or broken. Owners must use Eppo's **Update Now** / refresh
control before a decision. If the latest refresh is more than ~2 calendar days
behind the analysis cutoff, treat the read as stale (see Phase 2
`stale_eppo_metrics` in `workflow-phases.md`).

## Curing / attribution windows

Some metrics **cure** after the assignment window (e.g. ads-attributed orders up to ~14 days
after click). When curing exceeds Eppo's lookback, in-window lifts are **truncated** — flag
`cure_truncated` for those metric names and mark them **inconclusive** for strict in-window
ship/kill unless a post-cure refresh is available.

## CUPED

- Read `hasCupedResults` from `get_eppo_experiment_results` — **never guess**.
- Eppo's **Sample Size Calculator does not include CUPED** — powered sample targets from that
  calculator are conservative relative to realized variance reduction when CUPED applies.
- `get_eppo_property_analysis` lifts are **never** CUPED-adjusted; always label unadjusted.

## MDE, target precision, and power

Do not treat MDE and Eppo target precision as the same field. The Discovery
playbook converts a pre-registered MDE to target precision as:

`target precision = MDE / 1.4`

Prefer an explicit target-precision value when retrieved. If only the
pre-registered MDE is available, the conversion is allowed but must be labeled
`derived from pre-registered MDE` in `precision_target_context.notes`. Do not
derive from an effect observed after launch. Discovery power analyses use 80%
power unless the XP plan documents an approved exception.

## CI methodology & views

Map tool-visible fields into `analysis_scope.confidence_methodology`:

| Pattern (Eppo UI / payload hints) | `confidence_methodology` | Notes                                                                 |
| --------------------------------- | ------------------------ | --------------------------------------------------------------------- |
| Sequential hybrid, ~80% nominal   | `sequential_hybrid_80`   | Effective coverage ≈ **90%** for early peeking vs fixed-sample 80%.   |
| Fixed-sample, ~80% CI             | `fixed_sample_80`        | Common **EUR** default — not an anomaly.                              |
| Fixed-sample, ~90% CI             | `fixed_sample_90`        | Often used when **no** early sequential call is intended.             |
| Unknown / not exposed             | `unknown`                | Set `statistical_method` fields to `unknown` / `null`; do not invent. |

Discovery's expected setup is:

| Scope / intent               | Expected method                                            |
| ---------------------------- | ---------------------------------------------------------- |
| Default                      | Sequential hybrid, 80%                                     |
| EUR-only                     | Fixed sample, 80%                                          |
| Low-engagement / NUX metric  | Fixed sample, 80%                                          |
| No early call needed         | Fixed sample, 90%                                          |
| Material novelty-effect risk | Fixed sample, 90%; run through the pre-registered end date |

Use this table to flag a setup mismatch, never to overwrite what Eppo actually
returns. If the payload does not expose the method, report `unknown`.

### Latency / speed XPs

When metrics or tags indicate `speed` / `latency`, teams often use **~70% CI** for latency
reads — if Eppo exposes a non-standard confidence level, **report what is returned**, do not
normalize to 95% language.

## Coverage-adjusted lift & globalization

- **Local lift**: in-experiment estimate on the exposed population.
- **Coverage-adjusted lift**: Eppo may expose a lift adjusted for what fraction of the
  eligible population the XP surface covers — closer to "bankable" than raw local lift when
  coverage is low.
- **Globalization factor**: multiplier to translate surface-local impact to company-wide /
  pillar-wide estimates. Capture `analysis_scope.coverage_adjusted_lift_pct` and
  `globalization_factor` when the MCP exposes them; use `references/banking-decisions.md`
  for how they combine with haircuts.

## Ready-for-review basis

Record one `readiness_assessment.call_basis` from retrieved Eppo / XP-plan
evidence:

- `sequential_early_call`: every primary required by the pre-registered
  decision rule reaches significance in the sequential view after the minimum
  read.
- `target_precision_reached`: the pre-registered precision target is met.
- `scheduled_end_date_reached`: the pre-registered end date is reached.
- `controlled_rollout_ramp_check`: the current ramp stage has reached its
  planned guardrail read.
- `not_ready` or `unknown`: none is established.

Do not use a raw `assignmentEndDate` alone as proof that a scheduled,
pre-registered end date was reached. Underpower is a readiness / decision
limitation, not a `SANITY_FAIL`.

Readiness says the result may be reviewed; required-guardrail completeness and
escalation remain separate ship/ramp gates.

For `target_precision_reached` or `scheduled_end_date_reached`, refresh metrics
before concluding and report the resulting fixed-sample view / tighter CI that
Eppo exposes. Do not predict the confidence level when the refreshed view is
not returned.

## Sequential testing (early calls)

When `eppo_view` reflects **sequential hybrid**:

- Every primary required by the pre-registered decision rule must reach
  significance under the sequential view.
  Required guardrails must be present and any regression resolved through the
  live escalation rule; a neutral guardrail need not independently reach its
  own precision target unless the pre-registered rule requires it.
- Minimum runtime: **≥2 weeks** in the general case; **≥1 week** only when the playbook
  exception applies (e.g. primary or guardrail regression forcing a faster read).
- Report **sequential** CIs / p-values from the active view — point estimates may match
  fixed-sample, but uncertainty intervals differ.
- For a valid sequential early call, add an owner action to switch Eppo to
  **Sequential Testing, 90%** and refresh results before concluding. The
  workflow is read-only and cannot make this change.
- Do not continue the experiment beyond its pre-registered end date merely to
  wait for a preferred result.

## `hasCupedResults` semantics

When `hasCupedResults` is true at experiment or metric level, prefer labeling top-line lifts as
CUPED-adjusted **when the payload ties those lifts to CUPED**. If ambiguous, say "CUPED flag
present; adjustment scope unclear from MCP" rather than asserting.
