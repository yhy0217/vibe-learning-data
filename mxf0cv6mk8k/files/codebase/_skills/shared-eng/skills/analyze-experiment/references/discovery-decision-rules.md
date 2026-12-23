# Discovery Decision Rules

Use this reference for Discovery experiments before turning an Eppo outcome
shape into a ship, rollback, ramp, or banking recommendation.

The canonical source is the
[Discovery Experimentation Principles & Step-by-Step Playbook](https://app.notion.com/p/3822efb5c25a815f888fd20c19b3803c).
The playbook is the single source of truth; this file is the analysis-time
subset needed by this skill. Fetch the live page when a proxy, segment,
guardrail, or pod-specific rule could change the decision.

## Reference hubs

Use the live hubs linked from the playbook rather than treating this snapshot
as permanently complete:

- [Approved Proxy/Segment Metrics](https://app.notion.com/p/3822efb5c25a815f888fd20c19b3803c#3822efb5c25a8061b791c781a141b4a1)
- [Guardrail Metrics Repo](https://app.notion.com/p/566389992321444388f12118ff690621)
- [Confidence Level Guidance](https://app.notion.com/p/3822efb5c25a815f888fd20c19b3803c#3e8ec26b364c4f5984d072f06d96e09e)
- [Power Analysis Repo](https://app.notion.com/p/0542efb5c25a83e78ce201e31859418c)
- [Power Analysis Tools](https://app.notion.com/p/3822efb5c25a815f888fd20c19b3803c#3f413066ece74259b37dc3bed499cb02)
- [Protocols Repo](https://app.notion.com/p/3822efb5c25a815f888fd20c19b3803c#3842efb5c25a80beb1caea3b72e6396d)
- [XP Dashboard Repo](https://app.notion.com/p/3822efb5c25a815f888fd20c19b3803c#59ca0729ac45426db085b1407570c51a)
- [XP Review Post Template](https://app.notion.com/p/3822efb5c25a815f888fd20c19b3803c#38e2efb5c25a803cb6a6f547e1c7732f)

If a hub cannot be queried, disclose that validation gap and use the
conservative branch. Do not silently treat the static fallback as current.

## Keep two concepts separate

- `outcome_shape` describes what the in-scope Eppo metrics did.
- `analysis_scope.track` determines what that evidence permits the team to do.

Never infer the track from whether the result won. Resolve it from the
pre-registered XP doc first, then the Eppo protocol / metadata. If neither
identifies it, set `track: UNKNOWN`, do not bank, and ask the owner to confirm
the track.

## Discovery tracks

### `STANDARD`

A bankable experiment intended to move a business or input metric.

- A powered, statistically significant positive primary with complete,
  resolved guardrails can ship and bank. A regression is resolved only when
  its live escalation rule marks it non-blocking and the mitigation is documented.
- A statistically significant negative primary should roll back, after the
  skill's tracking and root-cause safeguards have ruled out a measurement or
  implementation issue.
- A powered neutral primary is not a win. It may ship **without banking** only
  when at least 3 of the 5 neutral-neutral criteria below are evidenced.
- A directional but not-ready result should extend rather than be called a win.

### `DNH`

A do-no-harm experiment for a moderate/high-risk change. The declared primary
is a powered direct proxy when one exists; otherwise it is the scoped business
metric at the pre-registered maximum tolerable degradation.

- The track assumes the declared do-no-harm metric can power in roughly one
  month. When no direct proxy exists, the playbook uses scoped OV and a
  maximum-tolerable-degradation MDE: 2% by default, or the pod's documented
  average from roughly five recent Standard XPs. At analysis time, retrieve
  the pre-registered choice; do not silently substitute the default after
  seeing results.

- Powered neutral or positive primary, with complete guardrails and no
  blocking or unresolved regression, may ship without banking.
- Statistically significant negative primary means do not ship; mitigate and
  rerun if the change is still desired.
- An underpowered null is not evidence of no harm. Extend, change to a powered
  proxy, or escalate; never label it a successful DNH.
- DNH impact is never banked.

### `CONTROLLED_ROLLOUT`

A low-risk change, or a change that cannot power an appropriate business/input
metric in roughly one month, monitored through guardrails during ramp.

- At each stage, adequately read required guardrails with no blocking or
  unresolved regression permit the next ramp step (normally 1% → 10% → 100%).
- A required guardrail regression invokes its live escalation rule. Pause by
  default; continue only when the rule marks it non-blocking and the required
  mitigation is documented.
- A power analysis is still required to state which harms the rollout could
  and could not detect. A non-significant, underpowered guardrail is not proof
  of no harm.
- Controlled rollouts are never banked.

## Ready-for-review and call basis

Underpowered sample size is a decision limitation, not corrupt data. Record it
as a warning / readiness finding; do not emit `SANITY_FAIL` for underpower
alone.

Populate `readiness_assessment` with one explicit basis:

| Method / track     | Ready basis                                                                                                                                                                               |
| ------------------ | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Sequential hybrid  | Every primary required by the pre-registered decision rule reaches sequential significance after the minimum read (normally ≥2 weeks; ≥1 week only for a documented regression exception) |
| Sequential hybrid  | Pre-registered target precision is reached                                                                                                                                                |
| Sequential hybrid  | Pre-registered scheduled end date is reached                                                                                                                                              |
| Fixed sample       | Target precision is reached                                                                                                                                                               |
| Fixed sample       | Pre-registered scheduled end date is reached; novelty-risk XPs must run through it                                                                                                        |
| Controlled rollout | Current ramp stage has enough exposure for its pre-registered guardrail check                                                                                                             |

Rules:

1. Use a scheduled end date only when the PRD / XP plan or explicit Eppo setup
   establishes it as pre-registered. Do not infer readiness from a raw
   `assignmentEndDate` alone.
2. Refresh Eppo (`Update Now`) before reading. Do not call on stale metrics.
3. For a sequential early call, report the sequential result. Add an owner
   action to switch to Eppo's **Sequential Testing, 90%** view and refresh
   results before concluding; the agent cannot mutate Eppo.
4. If the method or readiness fields are unavailable, set them to `unknown`.
   Do not turn a neutral result into a ship/no-harm claim.
5. `ready_for_review` does not by itself make a null powered. Record
   `powered_for_declared_mde` separately.
6. Readiness describes when the result may be reviewed; guardrail completeness
   and escalation remain separate ship/ramp gates.

Expected Discovery setup (compare with, but never substitute for, the method
Eppo actually exposes):

- Default: sequential hybrid, 80%.
- EUR-only: fixed sample, 80%.
- Low-engagement / NUX metrics: fixed sample, 80%.
- No early call needed: fixed sample, 90%.
- Material novelty-effect risk: fixed sample, 90%, run through the scheduled
  end date.

## Required decision metrics

### Marketplace metrics

Discovery OV decision metrics must be **Marketplace + Confirmed**. All-order,
unconfirmed, or non-marketplace metrics may be diagnostic but cannot silently
stand in for the declared Discovery OV metric.

Every Discovery review post must include these two universal guardrails:

- `Brand Orders Marketplace Confirmed`
- `Gross USD Marketplace Confirmed`

If either is absent, set `guardrail_summary: incomplete`, list the missing
metric, and do not claim that guardrails are clean. A ship/ramp call requires
the owner to add or retrieve the missing guardrail unless the live playbook
documents a specific exception.

For decisioning, also query the live Guardrail Metrics Repo and add every row
applicable to the XP's platform and impacted surface, including rows marked
`All`. Validate the Eppo bundle when the repo supplies one. A clean call
requires all applicable guardrails to be present or an explicit live
exception. The two universal metrics must appear in the review even when an
applicable surface-specific bundle adds more guardrails. If the live rows
cannot be retrieved, set `live_playbook_checked: false`,
`guardrail_summary: incomplete`, and use the conservative hold/escalate branch.

### Guardrail regressions and escalation

Do not treat every statistically significant guardrail movement as equally
blocking. For each regressed guardrail:

1. Fetch the live Section 6b escalation rule / Guardrail Metrics Repo entry.
2. Record `blocking`, `non_blocking_with_mitigation`, or `unresolved`, with the
   source and required mitigation.
3. Default to `unresolved` when the rule cannot be retrieved.

The playbook includes a DNH ship where an iOS speed regression is non-blocking
because its mechanism and recovery plan are documented. That does not make
speed regressions generically safe; the live speed decision framework must
support the call. Only `clear` or `non_blocking_with_mitigation` guardrails
satisfy a ship/ramp gate.

### Primary-metric ladder

Prefer the widest metric that can power:

1. Global Marketplace Confirmed OV / Brand Orders.
2. Surface Marketplace Confirmed OV / Brand Orders, accounting for
   cross-surface cannibalization.
3. Approved up-funnel proxy.
4. Approved segment OV.

Proxy or segment decisioning requires all three:

1. The metric is powered.
2. The live playbook marks it pillar-approved.
3. A plausible mechanism connects treatment to the metric.

When the declared wider primary is neutral but an up-funnel proxy or segment
metric is statistically significant positive, build
`analysis_scope.approved_alternate_decision_metrics`. A candidate qualifies as
a win basis only when all three gates above pass and the positive result is
statistically significant after polarity. Choose the widest qualifying
candidate, cite the live approval and mechanism, and disclose that the call
uses an alternate metric. This is the playbook's explicit alternate-metric
path, not permission to cherry-pick any positive secondary metric.

Static fallback snapshot from the playbook:

| Pod / surface     | Approved metric                                       | Type      | Adjustment                                                                |
| ----------------- | ----------------------------------------------------- | --------- | ------------------------------------------------------------------------- |
| Inspire           | Non-Restock Products Added to Cart                    | Up-funnel | Additional haircut is still TBD; do not calculate a final bank without it |
| Search (NAM only) | Search Brands Carted                                  | Up-funnel | Additional 50% haircut                                                    |
| Search            | Impacted Queries OV                                   | Segment   | Use live playbook banking guidance                                        |
| Search            | Low Engagement (F30D or ≤20 Brand Orders) Retailer OV | Segment   | Use live playbook banking guidance                                        |
| All pods          | NUX / F30D Retailer OV                                | Segment   | 3× strategic multiplier when globalizing to total OV                      |
| All pods          | New Brand OV                                          | Segment   | 5× strategic multiplier when globalizing to total OV                      |

If the proposed proxy/segment is not in the live table or the snapshot, do not
bank it without a cited pillar approval.

## Track-aware recommendation overlay

Apply this after evidence collection and outcome classification:

| Track                | Evidence                                                                                                                      | Recommendation                                                                                    |
| -------------------- | ----------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------- |
| `STANDARD`           | `CLEAN_WIN`, ready, required guardrails complete and clear/non-blocking-with-mitigation                                       | `SHIP`; Phase 12 may bank                                                                         |
| `STANDARD`           | Ready, neutral wider primary, qualifying approved alternate metric is statistically significant positive, guardrails resolved | `SHIP`; Phase 12 may bank on the qualifying metric                                                |
| `STANDARD`           | Statistically significant negative primary                                                                                    | `ROLLBACK` after RCA safeguards                                                                   |
| `STANDARD`           | Powered neutral, ≥3 neutral-neutral checks                                                                                    | `SHIP_NO_BANK`                                                                                    |
| `STANDARD`           | Powered neutral, <3 checks                                                                                                    | `DO_NOT_SHIP` or owner escalation                                                                 |
| `STANDARD`           | Not ready / underpowered directional or null                                                                                  | `EXTEND`                                                                                          |
| `DNH`                | Powered neutral or positive, required guardrails complete and clear/non-blocking-with-mitigation                              | `SHIP_NO_BANK`                                                                                    |
| `DNH`                | Negative declared primary or blocking/unresolved guardrail                                                                    | `DO_NOT_SHIP`                                                                                     |
| `DNH`                | Null but underpowered                                                                                                         | `EXTEND` / `ESCALATE`; document a powered proxy, offline harm estimate, or leadership review path |
| `CONTROLLED_ROLLOUT` | Current-stage required guardrails adequately read and clear/non-blocking-with-mitigation                                      | `RAMP`                                                                                            |
| `CONTROLLED_ROLLOUT` | Required guardrail blocking or unresolved                                                                                     | `PAUSE_RAMP`                                                                                      |
| Any                  | Required guardrails missing                                                                                                   | Hold the ship/ramp call; `guardrail_summary: incomplete`                                          |
| `UNKNOWN`            | Any                                                                                                                           | No banking; ask owner to confirm track before a neutral/ship/ramp call                            |

Tracking gaps, SRM, stale data, and other existing safeguards override this
matrix. A track rule never converts invalid evidence into a recommendation.

## Standard neutral-neutral checklist

For a powered neutral `STANDARD` experiment, ship without banking only when at
least 3 items have direct evidence:

1. Offline quantitative metrics are positive.
2. Offline qualitative examples clearly improved.
3. The change uses an industry-standard method with supporting literature.
4. The change is required for a long-term vision, infrastructure, or stability
   win.
5. A top-of-funnel metric is positive.

Unretrieved evidence counts as **not assessed**, not passed. Tracking health,
SRM, runtime, and metric freshness remain mandatory safeguards, but they are
not substitutes for these five product-value criteria.

## Inspire pod exception

When `pod_name == Inspire`, fetch the live pod framework before the call. The
current playbook pilot decides on local surface metrics, monitors
non-significant global OV through a quarterly cumulative bank, and treats a
statistically significant global negative as launch-blocking. Do not block an
otherwise valid local decision on a non-significant global point estimate
alone. This workflow cannot read the quarterly bank, so surface that missing
input in the readout.

## Analysis-time data gaps

- The agent cannot attach Slack screenshots. Derive
  `analysis_scope.user_visible_treatment` from the PRD/diff. When it is `true`
  or `unknown`, require an owner action to attach separate control and
  treatment screenshots in thread replies.
- The live guardrail database and approved-metric table may change. Fetch the
  canonical playbook when those rules affect a call; if unavailable, disclose
  the limitation and use the conservative branch.
- The Mode Globalization Calculator is not in this workflow's tool surface.
  Never invent a factor; list it in `banking_recommendation.missing_inputs`.
- XP tier, planned runtime/MDE, offline evidence, review partners, and a
  screenshot may exist only in the XP doc. Render unknown fields explicitly
  and ask the owner to fill them.

## Out of scope here

Do not copy pre-launch setup instructions into the analysis flow: deciding
whether to run an XP, creating Eppo analyses/protocols, authoring metric YAML,
day-1 launch checks, or updating the tracker after alignment. Use the playbook
directly for those lifecycle stages.
