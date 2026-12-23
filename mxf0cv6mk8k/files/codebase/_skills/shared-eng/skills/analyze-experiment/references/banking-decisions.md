# Discovery Banking Decisions

Use this reference in **Phase 12** (`build_banking_recommendation`). It is the
analysis-time implementation of Section 7 in the canonical
[Discovery Experimentation Principles & Step-by-Step Playbook](https://app.notion.com/p/3822efb5c25a815f888fd20c19b3803c).

## Eligibility gates

Set `should_bank: false` unless every gate passes:

1. `analysis_scope.track == STANDARD`. DNH and Controlled Rollout results are
   never banked.
2. The banking basis is powered and eligible under the live approved-metric
   table. It is normally statistically significant positive; the explicit
   BO-positive / OV-neutral / AOV-negative branch below may select OV exactly
   as the playbook directs. When the declared wider primary is neutral and a
   proxy/segment drives the call, its
   `analysis_scope.approved_alternate_decision_metrics` row must have
   `qualifies: true`.
3. Required Discovery guardrails are present and their escalation decision is
   `clear` or `non_blocking_with_mitigation`.
4. Sanity, tracking, and evidence gates pass.
5. The rollout recommendation is `SHIP`, not a neutral ship, rollback, pause,
   extend, rerun, or unresolved tradeoff.

A powered neutral Standard experiment with no qualifying approved alternate
metric may ship via the 3-of-5 checklist, but it still does **not** bank.

Never invent coverage, globalization, multipliers, or haircuts. Put missing
values in `banking_recommendation.missing_inputs` and render the formula
without a final result. Unknown numeric factors are `null`, not `1`; use `1`
only when a factor is confirmed not to apply. Render the title as
`Banking pending`, never as a completed bank.

## Choose the widest powered metric

Start from the widest statistically significant metric because it best
captures cannibalization and halo, then apply the BO/OV/AOV reconciliation:

1. Global Marketplace Confirmed OV when statistically significant positive.
2. Otherwise an eligible surface metric, globalized to total OV.
3. Otherwise an approved proxy/segment metric with the required mechanism and
   adjustment documented in the live playbook.

Do not bank an all-order, unconfirmed, non-marketplace, or unapproved
proxy/segment metric as if it were Discovery Marketplace Confirmed OV.

## Brand Orders vs Order Volume (OV)

When both Brand Orders (BO) and Gross USD / OV are present:

1. **OV statistically significant positive** → bank the OV lift.
2. **OV neutral, BO statistically significant positive** → inspect AOV
   (`OV / BO`):
   - AOV neutral → bank BO.
   - AOV statistically significant negative and the feature has a plausible
     mechanism to reduce value per order → use OV rather than claiming the BO
     lift represents OV.
   - AOV statistically significant negative with no plausible feature
     mechanism → bank BO and identify the AOV movement as mix/noise with
     evidence.
3. If the observed AOV branch is not covered above or the mechanism is
   disputed, set `status: pending` and `should_bank: false` pending pillar
   review rather than inventing a rule.

## Globalization

For a surface or segment metric:

```text
globalization_factor =
  total local metric during the XP / total global metric during the XP

globalized_impact =
  local lift × globalization_factor
```

Use the Discovery
[Globalization Calculator](https://app.mode.com/indigofair/reports/4b3357ba0fef)
when the factor is not returned by an available tool. This workflow cannot run
that calculator, so list `globalization_factor` as missing and do not estimate
it from memory.

If a local result appears inconsistent with a wider metric, surface the
cannibalization/halo concern for pillar review. Do not silently apply an
undocumented CI cap or haircut.

## Strategic segment multipliers

Apply a multiplier only when globalizing the segment lift to total OV:

- F30D / NUX Retailer → `3×`.
- F30D / New Brand → `5×`.

Do not apply these when the team goals directly on the segment's own OV.

## Discovery haircut

The standard post-incrementality haircut is **60%**, so the calculation retains
**40%**:

```text
banked_pct =
  local_lift_pct
  × globalization_factor
  × strategic_multiplier
  × 0.40
  × additional_proxy_retention
```

Use `strategic_multiplier = 1` and
`additional_proxy_retention = 1` only when each factor is confirmed not to
apply.

Approved proxy adjustments currently include:

- Search Brands Carted (NAM): an additional **50% haircut**, so
  `additional_proxy_retention = 0.50`.
- Non-Restock Products Added to Cart: the playbook currently marks the
  additional haircut as TBD. Add `non_restock_cart_haircut` to
  `missing_inputs`; do not calculate a final bank.

Fetch the live playbook before applying a proxy adjustment because the approved
table is expected to evolve.

## Formula examples

Surface metric:

```text
+0.88% global OV =
  +5.0% local lift × 44% globalization × 40% retained after 60% haircut
```

Search Brands Carted proxy:

```text
+0.44% global OV =
  +5.0% local lift × 44% globalization × 40% retained × 50% proxy retention
```

F30D Retailer segment:

```text
+0.15% global OV =
  +5.0% local lift × 2.45% globalization × 3× multiplier × 40% retained
```

The readout must show every factor, its source, and the final unit
(`global OV`). Do not collapse the math into an unexplained number.

## Inspire pod-specific rule

The live playbook may enable Inspire's cumulative global-OV cannibalization
pilot: decision on local surface metrics, track every shipped XP's global point
estimate in a quarterly bank, and investigate when the cumulative bank crosses
`-3%`; a statistically significant global negative remains launch-blocking.

This workflow cannot read the quarterly bank. Apply this branch only after
fetching the live pod guidance, and add `inspire_quarterly_global_ov_bank` to
`missing_inputs` when it could affect the call.
