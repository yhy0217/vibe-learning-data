# Classification rules, per part

Catalog paths are relative to `backend/backend-net-terms/.agents/skills/taktile-xps/`. The key is the
same one the XP doc template prints under **Approach at a glance**:

- 🟢 **Reuse** — it already exists; a build skill wires it up from a closed change list.
- 🟡 **Small extension** — a small, well-patterned addition from data or code we already have.
- 🔴 **New** — a new trigger point, backend action, data source or vendor call, or storage shape.
  Ops and Eng agree its **Proposed approach** in the doc before anything is built.

When a part is borderline between two colours, pick the worse one and say what would move it. When a
class rests on an `Unknown` (for example no eligibility rules given yet), classify on what is known
plus any rule you suggest, and mark it _(provisional)_.

Each `##` heading below is the matching XP doc section title, and one row of **Approach at a glance**.

Classify each part on its own merits, whatever the XP's action. When the shared limit-increase
pipeline does not do what the XP needs, **What happens after Taktile decides** is 🔴 and its class
names what is new: **new action** (a new path in the shared jobs) or **new pipeline** (a decision
the shared jobs can't carry). That does not by itself make any other part 🔴: an XP that is not a
limit increase can still reuse an entry point, eligibility rules and the request to Taktile. Every
other part still gets its own class from its table below, and can be 🔴 for its own reason — a new
trigger, data nothing can reach at that moment, or a request shape other than the limit-increase request.

## Who's included — `references/eligibility-criteria.md`

Classify **each rule**, then take the worst.

| Situation                                                                                                                          | Class |
| ---------------------------------------------------------------------------------------------------------------------------------- | ----- |
| The rule is an implemented criterion (same data, same meaning); a different threshold or value list is still 🟢                    | 🟢    |
| A new check on data the trigger already has in hand, or one bounded read of our own tables reachable with no new module dependency | 🟡    |
| Needs a model score nobody computes at that moment, a vendor or external call, or data the backend does not store                  | 🔴    |

Rules that only exist to avoid paying for Taktile runs on retailers who can never qualify belong
here, in the backend — suggest them when the idea implies one (for example "current limit already at
or above the top approval tier").

The Treatment / Control split and Control-to-Taktile are Ops' choices recorded in this section; the
settings that implement them are classified under **Rollout & monitoring**.

## When they're sent to Taktile — `references/trigger-points.md`

| Situation                                                                                                                                                  | Class |
| ---------------------------------------------------------------------------------------------------------------------------------------------------------- | ----- |
| The moment matches an **existing** entry point in the catalog, and the new XP publishes its own trigger job there the same way the nearest XP does         | 🟢    |
| An existing entry point, but the XP needs a different spot inside it (e.g. after upsells instead of before) or an extra condition at the publish site      | 🟡    |
| No entry point fires at that moment: a hashtag or admin comment, a cadence or SQL list, a chatbot, a payment, a metric threshold, or any _candidate_ entry | 🔴    |

A catalog entry marked _not built_ is 🔴 however close it sounds. A 🔴 trigger is what
`taktile-xp-draft-doc` writes a recommended approach and alternatives for.

## What Taktile receives — `references/input-fields.md`

The tier rules belong to `add-taktile-limit-increase-field`; apply them, do not restate them.

| Situation                                                                                                    | Class |
| ------------------------------------------------------------------------------------------------------------ | ----- |
| The existing limit-increase request covers every field (tier 1 — already on the wire)                        | 🟢    |
| A field is reachable but not yet sent (add-field tiers 2–5)                                                  | 🟡    |
| A field nothing can reach at trigger time (the add-field STOP case → `request-taktile-limit-increase-field`) | 🔴    |
| A request shape other than the limit-increase request                                                        | 🔴    |

When the idea says "to be defined", classify on what the limit-increase request already carries and
list the open field list under **Missing**.

## What happens after Taktile decides — `references/actions-and-outputs.md`

The doc has one outcomes table here (outcome, what should happen to the retailer, Taktile output,
existing or new). Classify **each outcome row** — approve, no change, reject, error — then take the
worst. `taktile-xp-actions` classifies with this same table at build time, so keep both stages on
these rules.

| Situation                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  | Class |
| -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ----- |
| Approve: raise the limit (increase only, NET60 first if not on terms), comment with the XP's own tag base plus the shared `_approve` / `_reject` suffixes. Reject, **if Taktile still sends an amount** (e.g. `0`). New comment text. An XP with its **own** workflow type that accepts USD, or USD and CAD (NBM's conversion); that currency rule is a required line per workflow type                                                                                                                                                                                                                                    | 🟢    |
| A tag that is not `<base>_approve` / `_reject`; a third comment-only outcome such as "no change"; a **max-limit cap** (none exists today; it changes `ApplyLimitIncreaseDecisionJobHandler`); a second output field read to choose between existing actions (a decision label, a reason); a currency beyond USD/CAD; CAD on an XP that shares B&M's workflow type (B&M accepts USD only, and widening it changes B&M Pop 1 and 2 too); "only raise retailers already on terms" instead of the NET60 move                                                                                                                   | 🟡    |
| **New action:** anything on `ERROR`, `CANCELED`, a timeout or a missing output — even "just a comment", because it needs a new path outside the apply job; lowering a limit; any other payment-term change; any notification beyond the limit-increase email; acting on SHADOW or CONTROL; a limit recommendation in a field or unit other than USD cents in `taktile_proposed_credit_limit_usd_cents`. **New pipeline:** blocks, verification decisions, order or Open with Faire changes, or any other decision that is not a limit recommendation. Either way, the new-action request (`taktile-xp-request-new-action`) | 🔴    |

Always ask what happens on **error / no decision** — today nothing happens
(`actions-and-outputs.md`, "Decisions that never reach the apply step").

**Score → amount belongs in Taktile.** If the idea maps a score to amounts ("score ≥ 10 → $15k"),
that mapping is Taktile rule logic. The backend contract stays one number in USD cents; suggest a
max-limit cap as defence in depth instead of a backend lookup table.

### Storage — `references/storage-and-pipeline.md`

Storage has no row of its own: it counts towards this part's class, and its detail goes in the
doc's **Engineering notes**.

| Situation                                                                                                   | Class |
| ----------------------------------------------------------------------------------------------------------- | ----- |
| Shared decision tables with a new workflow type, and the standard webhook → fetch → apply → safety-net path | 🟢    |
| New tables, a non-retailer entity, or a **new pipeline** (its own outcome, fetch and apply jobs)            | 🔴    |

Where the outputs DS needs land in Snowflake is its own part, below.

## Data in Snowflake — `references/storage-and-pipeline.md`

The doc's table has one row per Taktile output DS needs (Taktile output · Node · Where it lands ·
Existing or new · Lift). Classify **each output**, then take the worst. Which outputs DS needs, and
the node names, come from Ops and DS: never invent them. How DS judges success belongs in Ops'
pre-work doc, not here, and changes no class.

| Situation                                                                                                     | Class |
| ------------------------------------------------------------------------------------------------------------- | ----- |
| Every output lands in an existing table                                                                       | 🟢    |
| A small extension of an existing table or loader: more nodes on an existing table or allow list, a new column | 🟡    |
| A new table, loader or pipeline                                                                               | 🔴    |

On the shared pipeline every decision is in `ANALYTICS.PRODUCTION.TAKTILE_DECISIONS` (arm, mode,
status, metadata; no node output), and the backend stores every node's raw output as
`taktile_decision_data` rows plus S3 documents (`storage-and-pipeline.md`, "Data in Snowflake").
"Where it lands" for a node output is never `TAKTILE_DECISIONS`. Getting
node output into Snowflake is the DS loader, outside this repo, and the repo can't show whether it
filters by flow or node. So an output named after a node of the XP's flow is 🟢 _(provisional)_,
with `Unknown — DS: does the loader pick up this flow's <nodes>?` under **Open questions & risks**.
It becomes plain 🟢 when DS confirms, or 🟡 when DS says the flow or node needs adding. A new
pipeline stores node outputs only if its design writes them to the shared decision-data table;
until that design exists, mark this part _(provisional)_ too.

The loader into Snowflake is a DS pipeline outside this repo. Say for each 🟡 or 🔴 output who would
build it (DS, or Eng in this repo) and whether it must exist before shadow mode starts. No generic
node-output table exists today: never describe one as existing (`taktile-xp-draft-doc`'s
`net-new-proposals.md` has the standing 🔴 option).

## Rollout & monitoring — `references/settings-and-rollout.md`, `references/monitoring.md`

Classify settings and monitoring separately, then take the worse.

| Settings                                                                                                              | Class |
| --------------------------------------------------------------------------------------------------------------------- | ----- |
| The standard set: flow slug, XP arm on retailer token, send-Control-to-Taktile toggle, LIVE (USE) gate                | 🟢    |
| One extra setting of a kind that already exists (a per-XP apply kill switch, a threshold the eligibility check reads) | 🟡    |
| Bucketing on anything other than the retailer token, or a gate with no existing setting kind                          | 🔴    |

For an XP on the shared pipeline, name the global apply kill switch from the catalog and say it is
shared by every limit-increase flow. Check what rollback really stops: the LIVE (USE) gate is read
when a decision is created, so turning it off does not stop decisions already in flight. If the only
apply-time stop is the shared kill switch, record that under **Open questions & risks** — it is not
a reason to change the class. A new pipeline is not covered by that kill switch: its own stop switch
is part of the pipeline's design under **What happens after Taktile decides**, and the rollout names
that switch, not the shared one.

The limit-increase monitors are Datadog log monitors in `Faire/platform-configs`, listed in
`monitoring.md`, plus a datascience SQL validator for decisions stuck in PENDING. Each log monitor
matches a fixed message the shared pipeline already writes, and the validator checks every
`taktile_decisions` workflow type ending in `_LIMIT_INCREASE`, so an XP on that pipeline is covered as soon as it runs, with
no new monitor. The validator's 13-hour threshold assumes the Inbound Webhook and Manual Review
nodes on each path through the XP's live flow add up to 12 hours or less, each with
`timeout_action: fail`; check it
read-only with the Taktile connector as in `taktile-xp-monitoring` Step 2, check 4. A flow with no
pausing nodes passes. A longer total or a missing timeout means the validator needs adjusting for this XP:
record it under **Open questions & risks** for Eng. Without the Taktile connector, record
`Unknown — <flow owner>` there.

| Monitoring                                                                                  | Class |
| ------------------------------------------------------------------------------------------- | ----- |
| On the shared pipeline and `LimitIncreaseTaktileClient`: the existing log monitors cover it | 🟢    |
| An XP-specific alert or threshold (a new monitor in `platform-configs` on an existing log)  | 🟡    |

An XP on a new pipeline or its own Taktile client matches none of the shared monitors; its monitors
are part of that pipeline's design, so count them under **What happens after Taktile decides**, not
again here; that design must include an ERROR-outcome alert, and a stuck-PENDING validator unless
it stores its decisions in `taktile_decisions` under a workflow type ending in `_LIMIT_INCREASE`. Under **Open questions & risks**, record what the
catalog says is not covered: the unknown-decision, bad-recommended-limit and apply-abort monitors
are not grouped by workflow type (they name the decision, so per-XP triage means a log search), one
or two ERROR outcomes in an hour do not alert, and there are no error-rate or volume metrics.
