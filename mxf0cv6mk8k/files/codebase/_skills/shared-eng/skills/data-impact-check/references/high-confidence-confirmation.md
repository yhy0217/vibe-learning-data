# HIGH + high-confidence confirmation

Run this **after** you have a candidate HIGH, **before** posting `Risk: HIGH
(confidence: high)` or tagging owners as if the mechanism is confirmed.

The failure mode this exists for: a watched signal is _near_ the diff (a
button named "View Cart", a signup XP, a 4-second loading beat), so the first
pass infers a gate hit. Two production HIGH+high flags that reached RG DS
were both non-impactful once the warehouse taxonomy / other emitters /
already-ramped traffic were checked. HIGH+high is the label that makes
authors pause a ramp — it has to mean "the gate key will actually move."

If any check below fails or cannot be completed, **refresh the conclusion**:
drop to MEDIUM, or HIGH with **medium** confidence (inline 0.6–0.7), or NONE.
Do not post HIGH+high on an inferred mechanism.

Score **this PR's** blast radius. Do not raise HIGH+high because a later
sibling will invent a write path that is **not** in this diff. A CREATE at
`ZERO_PERCENT` that does not write the gated column is still not HIGH+high
(invoice-XP CREATE is NONE).

If **this** diff itself introduces the identity/timing or FCO-write
mechanism, post HIGH+high **on this PR** even if traffic is 0%, the HTTP
handler is a follow-up, or the XP has not ramped. That is the last useful
human checkpoint before ramp — authors treat XP/rollout PRs as config and
skip them. "Not in production yet" is a reason to flag **now**, not to
drop to medium. The XP/rollout review is belt-and-suspenders, not the
primary page.

## 1. Gate-key mapping (event-logging changes)

`canonical.visits.num_events_by_action` keys are
`concat(product_area, ':', action_type)` — e.g. `cart:view` is the pair
`('cart', 'view')`, not a PETE key that contains the words "cart" and "view".

Unmapped events land as `product_area = 'other'` with a **null** `action_type`.
Nothing those keys do is visible to `cart:view`, `cart:add`, or any other
gated map-key.

Confirm the mapping. In order of strength:

1. Snowflake, if available: `canonical.events` grouped by `pete_event_key`,
   `product_area`, `action_type` for the last 7 days.
2. Otherwise read `Faire/cdm`
   `airflow/dags/canonical/events/macros/action_mapping/` — `EventActionMapper`
   loads one file per product area (`cart.py`, `signup.py`, …). A PETE key
   that is not in that file's comparisons is `other` / null.
3. Client analytics method names and Swift/TS identifiers are **not**
   evidence of the warehouse key.

If the changed event does not map into the gated key → **NONE** for that
path (second-order "maybe people will use the cart less" is MEDIUM at most,
and only if you can bound the population).

## 2. Enumerate every emission site

Do not stop at the one call site in the diff. Search the same repo (and
sibling clients if the event is cross-platform) for other emitters of the
same PETE key / analytics call / backend write.

If other sites still fire the gated signal — header tap, row tap, pageload,
web/android — removing one button cannot be HIGH+high. Cap at MEDIUM for
behavioral leftover, or NONE if the remaining sites fully cover the gate.

## 3. Mechanism still live in current producer SQL

Read the card's producer files at the run-mode point in time (latest for
live; merge-time for backtest). A mechanism that _used_ to break a gate
does not automatically still break it.

Identity example: `visits_fill.sql` / `daily_visit_stats_fill.sql` currently
take `first_value(user_retailer_id) ignore nulls`. A pending-user window
that logs early events with NULL `user_retailer_id` does **not** poison a
visit that later attaches an id on the same `visit_id`. HIGH+high on
"pending → NULL id → `perc_has_engagement`" requires showing that the visit
**never** gets a non-null id, or that `created_at` itself is stamped at
pending-creation (read the retailers SQL, do not infer from the XP name).

Created-at / FCO example: read how `canonical.retailers.created_at` and
`first_confirmed_order_at` / `ranks:is_retailer_first_confirmed` are
actually written. An experiment that _might_ delay confirmation is HIGH
only if that write path is the one the gate reads.

## 4. Prefer measured evidence over an inferred story

If the experiment is **already assigning** in production
(`scratch_metrics.raw_assignments` or equivalent), arm-vs-arm on the gated
metric is stronger than a code-level inference. A ramp PR that codifies a
percentage after traffic has been live for days is a measurement problem,
not a merge-time guess.

When Snowflake is down, you cannot complete this check **if the XP is
already assigning** — that is a reason to lower confidence on a _ramp_
review, not to keep high confidence and skip it.

Do **not** treat "XP not yet assigning / PR not yet serving production"
as a failed check. For a capability PR, there is no arm-vs-arm yet;
code-level confirmation of the write path is enough for HIGH+high.

Population-only changes (extra signup step, more tiles, a 4s delay that
does not itself emit identity-less events) stay **MEDIUM at most**, per
the LTV card's "What NOT to flag."

## 5. Refresh, then post

Re-read the candidate report after 1–4. Post HIGH+high only when:

- the warehouse key (or column) the gate actually reads is the one this
  change moves, **and**
- other emitters do not already cover it, **and**
- current producer SQL still implements the broken path (at live HEAD, or
  at merge-time in backtest), **and**
- you have not ignored already-ramped arm-vs-arm evidence (only applies
  when the XP is already assigning — skip this bullet for a not-yet-
  ramped capability PR).

"Not wired / not ramped / 0% traffic" is **not** a failing bullet when
the mechanism is in this diff.

Otherwise rewrite the tier/confidence before the comment goes up.
