---
name: brand-order-shipping
description: >
  Behavior spec for shipping a brand order: creating and tracking a shipping label
  (Ship with Faire, Ship on your own, third-party billing, auto-reimbursement),
  shipment and brand-order state progression, and updates to tracking information
  and shipment costs. Use when changing shipment creation, the shipment state
  machine, tracking ingestion, carrier-cost finalization, or shipping cost
  adjustments.
metadata:
  product_area: SHIPPING
  spec_kind: feature-spec
paths:
  - "shipping/src/main/kotlin/com/faire/shipments/**"
  - "shipping/src/main/kotlin/com/faire/shipping/shipments/**"
  - "shipping/src/main/kotlin/com/faire/shipping/shipment_tracking/**"
  - "shipping/src/main/kotlin/com/faire/shipping/rates/actions/**"
  - "shipping/src/main/kotlin/com/faire/vendor/easypost/**"
  - "shipping/shipping-migrating/src/main/kotlin/com/faire/shipments/jobs/**"
  - "shipping/shipping-migrating/shipping-migrating-persistence/src/main/kotlin/com/faire/shipments/**"
  - "backend/backend-shipments/src/main/kotlin/com/faire/shipments/api/**"
  - "backend/backend-shipments/src/main/kotlin/com/faire/shipments/brand_orders/**"
  - "backend/backend-shipments/src/main/kotlin/com/faire/shipments/jobs/late_shipments/**"
  - "backend/backend-shipments/src/main/kotlin/com/faire/shipments/ship_with_faire/**"
  - "backend/backend-shipments/src/main/kotlin/com/faire/shipments/shipment_tracking/**"
  - "backend/backend-shipments/src/main/kotlin/com/faire/shipments/shipment_updates/**"
  - "backend/backend-shipments/src/main/kotlin/com/faire/shipments/shipping_cost_adjustment/**"
  - "backend/backend-shipments/src/main/kotlin/com/faire/shipments/shipping_labels/**"
  - "backend/backend-orders/src/main/kotlin/com/faire/orders/brand_orders/shipping/**"
  - "backend/backend-orders/src/main/kotlin/com/faire/brand_orders/update_brand_orders/**"
---

# Shipping a brand order

## Terminology

The keywords **MUST**, **MUST NOT**, **REQUIRED**, **SHALL**, **SHALL NOT**, **SHOULD**,
**SHOULD NOT**, **RECOMMENDED**, **MAY**, **OPTIONAL**, and **IFF** in this spec are to be
interpreted as described in RFC 2119 and RFC 8174 — that is, with their special meaning only
when, and only when, they appear in ALL CAPITALS. Lowercase uses ("must", "should", "iff") are
ordinary prose.

| Keyword                                            | Meaning                                                                                 |
| -------------------------------------------------- | --------------------------------------------------------------------------------------- |
| MUST / MUST NOT (REQUIRED, SHALL, SHALL NOT)       | Absolute requirement or prohibition. Violating one is a bug; state these as invariants. |
| SHOULD / SHOULD NOT (RECOMMENDED, NOT RECOMMENDED) | Strong default. Deviate only for an understood, justified reason.                       |
| MAY (OPTIONAL)                                     | Truly optional. Presence or absence must not break correctness or interoperability.     |
| IFF                                                | "If and only if" — exact condition, true in both directions. State the negative case.   |

### Defined terms for shipping costs

| Term                                            | Meaning                                                                                                                                                                                                                                                                                                                                                                                                                           |
| ----------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| submission                                      | One save by the brand (or a Faire worker acting for it) of shipments for one brand order: one call to the create/update flow, one bulk-upload row, or one external API request. A submission MAY create and update several shipments at once.                                                                                                                                                                                     |
| label cost                                      | What the brand reports it paid the carrier for one shipment, excluding packaging and handling. For Ship-on-your-own it is the shipment's `brandPrice`.                                                                                                                                                                                                                                                                            |
| packaging and handling (P&H)                    | A fee the brand MAY charge for packing a shipment, on top of the label cost. A submission MAY carry one P&H total, which is split evenly across the shipments in that submission.                                                                                                                                                                                                                                                 |
| brand-paid amount                               | What the brand reports it paid for one shipment: label cost plus P&H for Ship-on-your-own and auto-reimbursement, P&H only for the other methods (Faire bought the label). P&H counts as zero when the brand funds the order's free shipping, because such an order is not eligible for P&H. Brand payout reimburses this amount, except on an order whose free shipping the brand funds, where it is recorded but not paid back. |
| brand payout share (`partial_cost_brand_minor`) | The brand-paid amount stored on each shipment item, in the brand's currency. Brand payout and the shipping-cost financial event read this stored value, so it MUST equal the brand-paid amount whenever shipping costs change. It is not the same number as the retailer partial cost.                                                                                                                                            |
| retailer partial cost                           | The part of a shipment's cost charged to the retailer, stored on each shipment item as `retailerPartialCost`, in the retailer's currency, after the retailer shipping caps. It MUST NOT be used for brand payout.                                                                                                                                                                                                                 |
| shipped with cost                               | A brand order in `SHIPPED` or `DELIVERED`: shipped, with its shipping cost known. `SHIPPED_WAITING_ON_CARRIER_DATA` is shipped but not "with cost". A change to the brand payout share of a shipped-with-cost order MUST be published with the shipping-cost financial event.                                                                                                                                                     |
| shipping-cost cap                               | The most a brand may report for shipping on one Ship-on-your-own order: a share of the order's item value, set per country with a per-brand override, applied to the order's total brand-paid amount. It is also checked on an order whose free shipping the brand funds, where Faire reimburses none of that amount.                                                                                                             |

---

## Feature metadata

- Product area: SHIPPING

---

## Purpose and scope

How a brand order gets shipped: the ways a shipment and its label come into existence, how the
shipment and the brand order advance as the parcel moves, and how tracking information and
shipment costs are corrected afterwards.

- What this feature does: creates shipments for a brand order (Faire-purchased label, or a
  brand-recorded label), tracks them with the carrier, advances shipment and brand-order state,
  and settles what the brand is reimbursed and what the retailer is charged.
- Who/what consumes it: brands via the brand portal and the fulfillment APIs, Faire admins and
  customer support, carrier tracking webhooks, and the scheduled jobs that finalize costs and
  rescue stalled shipments.
- In scope: fulfillment-method selection, Ship-with-Faire label purchase and cancellation,
  brand-recorded shipments (Ship-on-your-own, third-party billing, auto-reimbursement), the
  shipment state machine, brand-order shipped/delivered advancement, carrier tracking ingestion,
  carrier-cost finalization, tracking-information edits, shipment deletion, fallback
  auto-advancement, and pre-ship shipping cost adjustments.
- Out of scope: Fulfilled by Faire — it is a fifth fulfillment method that exists and appears
  here only where a shared rule names it, and its own creation and fulfillment behavior belongs
  to the Fulfilled by Faire spec. Also out of scope: pre-checkout shipping estimates and rate
  quoting, duties/taxes/fees, shipment insurance, returns and post-delivery shipment issues,
  scheduled carrier pickups, brand shipping subsidies, and payouts and retailer invoicing.

---

## Key behaviors and flows

Where a behavior turns on a configured threshold, delay or list, the value quoted is the one
configured for production today. Those values are tuning, not product requirements: they change
without the surrounding behavior changing, so treat the rule as the durable part and re-check the
number before relying on it.

### Choosing how a brand order ships

Every shipment carries exactly one fulfillment method. Four of the five are covered here: Ship
with Faire, Ship on your own, third-party billing, and auto-reimbursement. The fifth, Fulfilled
by Faire, exists and shares the state machine, the cost-finalization guards and the delete
routing described below, but how a Fulfilled-by-Faire shipment is created and fulfilled is not
covered by this spec and belongs to the Fulfilled by Faire spec.

A brand order MUST NOT mix methods: a submission whose method differs from the method already on
the order MUST be rejected. Ship-on-your-own and auto-reimbursement are the two arms of the
brand-recorded path; an order MAY move between them.

When Faire handles the order's import duties, taxes and fees (the upfront or streamlined duties
payment model, with no free-duties reason), the order MUST ship with Faire. Any
Ship-on-your-own, auto-reimbursement or third-party-billing submission on such an order, create or
update, MUST be rejected for every caller, Faire workers included; Shopify fulfillment sync records
it as a skipped sync.

Whether a submitted shipment is a create or an update depends on the brand order's state.
Evaluated by state, first match wins:

- `NEW`, `BRAND_CONTACTED`, `BACKORDERED` — no existing shipment is ever matched, so every
  submitted shipment is created.
- `PROCESSING` — a submission matching an existing shipment by token or by tracking code is an
  update; anything else is a create.
- `SHIPPED`, `SHIPPED_WAITING_ON_CARRIER_DATA` — a match by token or tracking code is an update.
  A submission carrying a shipment token that matches nothing MUST be rejected; a submission
  with no token creates. When `BLOCK_CARRIER_COST_SHIPMENTS_ON_SHIPPED_BRAND_ORDERS_261109` is
  enabled for the brand, an auto-reimbursement or third-party-billing create on a `SHIPPED` order
  MUST be rejected, because carrier costs finalize only in `SHIPPED_WAITING_ON_CARRIER_DATA`.
- `PENDING_RETAILER_CONFIRMATION`, `DELIVERED`, `CANCELED`, `WAITING_ON_REVIEW`,
  `WAITING_ON_RELEASE` — MUST be rejected. These are the states that block shipments, and
  buying a Ship-with-Faire label rejects the same set while
  `BLOCK_SWF_LABELS_ON_UNSHIPPABLE_BRAND_ORDERS_261203` is enabled.

An order in `PENDING_RETAILER_SHIPPING_COST_ADJUSTMENT_CONFIRMATION` never reaches this
partitioning: it is in that state precisely because it has an adjustment pending review, and a
submission on such an order MUST be rejected during validation.

Recording fulfillment on an order in `BRAND_CONTACTED` or `BACKORDERED` MUST advance it to
`PROCESSING`, stamping the expected ship date when the order had none. When the acting user is
impersonating another user, the transition MUST NOT be attributed to them.

### Qualifying for auto-reimbursement or third-party billing

Two of the brand-recorded methods carry their own gate. Auto-reimbursement is derived: the brand
submits an ordinary Ship-on-your-own shipment and the system decides whether to promote it.
Third-party billing is requested outright, and the submission is either admitted or rejected. The
generic brand-recorded validation described under _Recording a brand-owned shipment_ applies to
both on top of the conditions here.

**Auto-reimbursement.** A brand-recorded submission becomes auto-reimbursement rather than
Ship-on-your-own IFF all of the following hold, evaluated in order:

1. the submission creates no new shipment, or auto-reimbursement is not globally switched off —
   it is on in production, and switching it off blocks only new auto-reimbursement decisions,
   never edits to shipments already on the method;
2. the brand has an `ACTIVE` auto-reimbursement profile;
3. every shipment on the order — existing and submitted — uses the same carrier, and that
   carrier is FedEx or UPS;
4. the order's free shipping is fully Faire-funded;
5. the ship-from address is in the US — this origin gate is enforced in production, and an order
   with no ship-from address passes it;
6. every existing shipment on the order is already auto-reimbursement.

A promoted submission MUST have its tracking validated by creating a carrier tracker before the
shipments are persisted, and a tracking code the carrier will not accept MUST be rejected. When
the submission is not promoted and any existing shipment is not Ship-on-your-own, it MUST be
rejected as a mixed-method order.

**Third-party billing.** A third-party-billing submission MUST satisfy all of the following,
evaluated in order, and the first unmet condition MUST reject the submission:

1. when the submission creates a shipment, the brand has at least one active
   third-party-billing profile;
2. every submitted shipment carries a tracking code;
3. every submitted shipment carries a carrier;
4. all submitted shipments share one carrier;
5. every existing shipment on the order is already third-party billing;
6. every submitted tracking code is accepted by the carrier.

### Buying a Ship-with-Faire label

A brand in session that is not on the Ship-with-Faire denylist buys a rate it was previously
quoted; no brand is denylisted by default. The purchase MUST be rejected when the brand is
denylisted, when the selected rate is missing its
vendor, vendor order id, service or carrier, when customs information for the order is
incomplete, or when the order fails pre-shipping validation. When
`BLOCK_SWF_LABELS_ON_UNSHIPPABLE_BRAND_ORDERS_261203` is enabled, pre-shipping validation MUST
reject an order in a state that blocks shipments (`PENDING_RETAILER_CONFIRMATION`, `DELIVERED`,
`CANCELED`, `WAITING_ON_REVIEW` or `WAITING_ON_RELEASE`) before any label is bought.

The purchase produces one shipment per parcel, each carrying the order-level carrier and service
plus that parcel's tracking code, label URL and vendor reference, marked as Ship with Faire with
the label purchased by Faire.

Costs are set at purchase time:

- Faire's own cost per parcel is the uninflated carrier rate, converted using the FX rate as of
  the brand order's creation time when one exists and the current rate otherwise.
- Packaging and handling is the order's shipping-and-handling cost when the order is eligible for
  it, and zero otherwise.
- The retailer price is zero on a free-shipping order. Otherwise it is the total adjusted label
  cost plus packaging and handling, converted to retailer currency, capped at the brand order's
  retailer shipping-cost cap, then split across the parcels; each parcel's share is floored at
  zero.
- The cost shown to the brand as covered is that parcel's share of the total cost.

After the purchase the shipments are linked to the brand order, trackers are persisted from the
tracker the carrier returned at purchase, and — when the request names a shipment document batch
— a customs-document upload is scheduled for that batch.

Retrieving a label returns the first label URL found on the brand order and MUST fail when no
shipment on the order has one; only the brand that owns the order may retrieve it. The printable
page renders every label on the order, or a single shipment's label when one is named.

A Ship-with-Faire purchase MAY be cancelled — cancellation is enabled in production — as long as
no shipment on the order has gone beyond in-transit. Cancellation removes every shipment from the order,
drops the payout-protection fee, restamps taxes, and returns the order to an unfulfilled
fulfillment state. Ship-with-Faire shipments MUST NOT be removed through the shipment-delete
path — cancellation is the only route.

### Recording a brand-owned shipment

A brand — or a Faire worker acting on its behalf — submits one or more shipments with a carrier,
a tracking code, and the cost the brand paid. The submission MUST be rejected when the shipment
list is empty, when any in-transit timestamp is in the future, when a tracking code exceeds 255
characters, when the caller is neither an owner of the brand nor a Faire worker, when the order's
payment already blocks shipping updates, when the order has a shipping cost adjustment pending
review, or when two submitted shipments share a tracking code. Duplicate tracking codes within
one submission are tolerated for DHL Express, and in staging and prerelease. When
`ENABLE_NORMALIZED_TRACKING_CODE_MATCHING_FOR_SHIPMENT_CREATION_260924` is enabled, duplicate
checks and existing-shipment lookup MUST compare tracking codes after removing punctuation and
whitespace and folding letter case.
When `REJECT_TRACKING_LINKS_FOR_BRAND_SHIPMENTS_261123` is enabled for the brand, a create or
update whose tracking code is a link (it starts with `http:`, `https:` or `www.`, or contains
`://`) MUST be rejected, because persisting strips punctuation and leaves a code that can never be
tracked. The check covers ship-on-your-own, third-party-billing and fulfilled-by-Faire submissions
from every caller, and tracking-only edits through the brand order shipments PATCH endpoint.

Only a Faire worker MAY set a delivered-at timestamp through the brand-facing Ship-on-your-own and
third-party-billing shipment endpoints; a submission from any other caller that sets one MUST be
rejected as forbidden before the shipments are validated. Brands get delivery from carrier tracking, the
stale-order auto-delivery task, or hand delivery (which records the current time server-side).
Internal callers such as Shopify fulfillment sync are not subject to this rule.

Tracking codes MUST NOT be silently reused. A create whose tracking code is already carried by
another shipment MUST be rejected when that shipment is more than two days old and attached to an
order, or when it belongs to a different brand or retailer. Fulfilled-by-Faire shipment creation
explicitly opts out of this check because combined FBF boxes share one tracking code across brand
orders. Faire workers MUST be exempt. Session-less callers (jobs and service-to-service internal
APIs such as Shopify fulfillment sync) MUST be exempt unless
`ENABLE_TRACKING_CODE_DEDUP_FOR_SESSIONLESS_CALLERS_261009` is enabled. An asynchronous bulk upload
MUST always be checked, whether it runs without a session or as a Faire worker.

For Ship-on-your-own, the brand-entered label cost per shipment MUST be at or below the
Ship-on-your-own per-shipment label-cost cap of USD 10,000, converted at the brand order's rate.

A Ship-on-your-own submission MUST also keep the order's total brand-paid amount (label cost plus
packaging and handling for every shipment on the order) at or below the shipping-cost cap.
Auto-reimbursement submissions, internal brands, sample orders and guaranteed-shipping orders are
exempt. For a shipment the submission creates or updates, the total MUST use the label cost and
the packaging and handling the shipment will have after the save: its share of the submission's
P&H total; or, when the submission carries no P&H total, the P&H the shipment already has (none
for a shipment being created). For a shipment the submission does not touch, the total MUST use
its current label cost and P&H, not the stored brand payout share. The cap MUST be checked before
any shipment is written, so a submission that would exceed it saves nothing. It is checked twice
before the write: first without a lock, to reject overages early, and again while the brand
order's shipping-cost-update lock is held, against committed shipments, so concurrent
submissions cannot each pass against the same pre-update total. The check under the lock is gated
per brand by `CHECK_SOYO_CAP_UNDER_SHIPPING_COST_LOCK_261117`; while it is off, only the check
without the lock runs, which concurrent submissions can bypass.
While `COUNT_PACKAGING_AND_HANDLING_IN_SOYO_CAP_CHECK_261201` is off for the brand, a shipment the
submission creates or updates is counted by its label cost only, a shipment the submission does not
touch by its stored brand payout share, and the check before the lock runs on the request before
P&H is distributed (the legacy behaviour). This sentence MUST be removed with the setting.

Costs are derived from what the brand reported:

- The submitted P&H total is distributed evenly across the submitted shipments. When the order is
  not eligible for P&H, every submitted shipment's P&H is set to zero. When the order is eligible
  and the submission carries no P&H total, a shipment being updated keeps its existing P&H and a
  shipment being created has none.
- The retailer price is zero on a free-shipping order. Otherwise each shipment's brand-reported
  cost plus its handling share is converted at the brand order's rate, the order's retailer
  shipping-cost cap is applied to the total of the submitted shipments — with the cost of
  shipments the submission does not touch counted against the cap's headroom — and the result is
  distributed proportionally and floored at zero.
- On an order with a retailer-fixed shipping cost, or with free shipping, the retailer price is
  taken from the order's existing shipment-item costs rather than from the submitted value.
- The brand-reported cost is recorded only for Ship-on-your-own and auto-reimbursement, and only
  while the order has not yet reached a shipped state.

Changing an existing shipment's cost MUST be rejected when the shipment has no outstanding
shipment items or the order's final payout has started. That check can be waived for an
individual brand order, and is waived for none in production. Adding a
shipment with a non-zero cost to an order already `SHIPPED` or `DELIVERED` MUST be rejected;
zero-cost shipments MAY still be added.

Within one submission the steps run in this order: the shipping-cost cap is checked, then
updates are applied before creates; both sets of resulting changes are consumed in a single
transaction; then, in one further transaction, the brand payout share of every shipment on the
order is recalculated, tax items are restamped, the shipping-cost cap is checked again and a
shipping-cost-updated order event is published; then the new shipments are advanced. The second
cap check is a safety net: while `COUNT_PACKAGING_AND_HANDLING_IN_SOYO_CAP_CHECK_261201` and
`CHECK_SOYO_CAP_UNDER_SHIPPING_COST_LOCK_261117` are both on for the brand, a submission MUST NOT
be found to be over the cap for the first time there, because by then the shipments are already
saved. This qualifier MUST be removed with those settings. The shipping-cost financial event MUST
be published only after that advancement, so it reflects the post-advance brand-order state.

A brand-recorded submission also records a tracking-validity row for each Ship-on-your-own and
auto-reimbursement shipment carrying a non-blank tracking code. These rows are what the
stalled-order rescue keys off, so they cover both methods, not Ship-on-your-own alone.

### Shipment state progression

A shipment advances in one direction only: `NEW` → `IN_TRANSIT` → `SHIPMENT_COSTS_FINALIZED` →
`DELIVERED`, with the return-side states after. Re-advancing to a state the shipment has already
reached or passed MUST leave its state unchanged. Timestamps are not covered by that guarantee —
see the timestamp rules below.

Entry conditions, each state's conditions including every earlier state's:

- `NEW` — a tracking code is present, unless the shipment is Ship-on-your-own or hand-delivered;
  and a brand-reported cost is present for Ship-on-your-own and auto-reimbursement.
- `IN_TRANSIT` — an in-transit timestamp is present.
- `SHIPMENT_COSTS_FINALIZED` — Faire's cost is present in both USD and brand currency;
  Ship-on-your-own and auto-reimbursement require no Faire cost.
- `DELIVERED` — a delivered timestamp is present. `DELIVERED` is reachable directly from `NEW` or
  `IN_TRANSIT` only for Ship with Faire and Ship on your own; every other method MUST pass
  through `SHIPMENT_COSTS_FINALIZED`.

A shipment is _waiting on carrier data_ IFF it is third-party billing or auto-reimbursement and
its costs are not yet finalized.

- Advancing to in-transit stamps the in-transit timestamp first, then attempts the transition,
  then finalizes costs in the same step unless the shipment is waiting on carrier data.
- Advancing to cost-finalized on a shipment with no in-transit timestamp stamps it to now; an
  existing timestamp MUST be preserved.
- Advancing to delivered on a shipment with no in-transit timestamp first advances it to
  in-transit using the delivery timestamp. A shipment waiting on carrier data stops after
  stamping the delivered timestamp and MUST NOT reach `DELIVERED`.

The in-transit timestamp only ever moves earlier: a later timestamp MUST NOT overwrite an
earlier one. The delivered timestamp carries no such guard — it is stamped and persisted before
the already-delivered check, so a repeated delivery event overwrites it, including with an older
timestamp than the one already recorded.

A failed entry check does not always stop the shipment. Advancing to `IN_TRANSIT` or `DELIVERED`
records the failure as an error and leaves the state unchanged, while timestamps stamped before
the attempt persist. Advancing to `SHIPMENT_COSTS_FINALIZED` records the failure as an error and
MUST advance the state anyway. Because a non-waiting shipment continues on to cost finalization
after a rejected `IN_TRANSIT` transition, a shipment that fails the `IN_TRANSIT` check still
reaches `SHIPMENT_COSTS_FINALIZED`: getting the shipment through the flow MUST take precedence
over whatever defect produced the invalid transition.

### Brand order advancement as its shipments progress

Advancement is driven per shipment, across every brand order the shipment is linked to, and
nothing happens until the shipment has reached `IN_TRANSIT` and carries an in-transit timestamp.
A shipment in transit with no in-transit timestamp MUST NOT advance any order, and MUST NOT cause
tax rates to be fetched.

Each pass runs two steps in order: the **ship step**, which decides whether the order becomes
`SHIPPED` or is parked in `SHIPPED_WAITING_ON_CARRIER_DATA`, and then the **deliver step**, which
decides whether it becomes `DELIVERED`. One pass MAY complete both.

The ship step evaluates the following, first match wins:

1. the order already has a shipped timestamp → no ship transition;
2. the shipment has not reached `SHIPMENT_COSTS_FINALIZED` → the order moves to
   `SHIPPED_WAITING_ON_CARRIER_DATA`, stamped with the shipment's in-transit timestamp, and a
   waiting-on-carrier-data event is published; the order advances no further in this pass;
3. the order is already in `SHIPPED_WAITING_ON_CARRIER_DATA` → skipped; only cost finalization
   may advance it out of that state;
4. otherwise → tax items are restamped, estimated import VAT added, the order set `SHIPPED` with
   its shipped timestamp equal to the shipment's in-transit timestamp, and the shipped event
   published.

Tax calculation MUST happen before the shipped event is published.

The deliver step requires the shipment to have reached `DELIVERED`, the order to have no
delivered timestamp, the order not to be in `SHIPPED_WAITING_ON_CARRIER_DATA`, and the order to
already have a shipped timestamp. The order's issue-report deadline is extended by 14 days.

The asynchronous entry point additionally skips the whole shipment when any linked order is in
`SHIPPED_WAITING_ON_CARRIER_DATA`, re-checked inside the write transaction.

A shipment-in-transit event is published whenever the shipment has reached `IN_TRANSIT`. A
shipment-delivered event is published only once the shipment has reached `DELIVERED` — that is,
only after costs are finalized.

### Keeping tracking data current

Two paths converge on the same tracking-update handling: a carrier tracker webhook, and a
shipment refresh triggered when a shipment with a tracking code is created, when its tracking
code changes, or when a flow explicitly asks for one.

A refresh is immediate only for Ship with Faire, where Faire generated the tracking code itself
and it is correct by construction. Every other fulfillment method takes the tracking code from
the brand by hand, so its refresh is deferred by three hours: that window lets the brand notice
and correct a mistyped code before Faire tracks against it, rather than stamping a
tracker-creation failure on a code the brand was about to fix. On staging2 and prerelease only,
a tracking code that names a tracking state (for example `PRO-IN_TRANSIT-1`) skips the three-hour
deferral, on both shipment creation and tracking-code edits, so QA can reach that state without
waiting. Those codes get an in-house fake tracker instead of an EasyPost one. Outside staging2 and
prerelease, the fulfillment-method rule above applies unchanged.

Of the incoming tracker webhook events, only those whose description starts with `tracker.` and
that carry a result are processed; anything else is acknowledged and dropped. The shipment is
resolved by the event's shipment id when it has one and by its tracker id otherwise; within
either, shipments are matched directly first and through tracker records second.

A tracker is applied to the shipment when at least one of the following holds: the carrier the
tracker reports differs from the shipment's recorded carrier and the label was not purchased by
Faire (except USPS tracking for a qualifying DHL eCommerce shipment); the tracker's estimated
delivery date is new and valid — a zero epoch or any date at or before 2000-01-01 is discarded;
or the tracker's details would advance the shipment's status or timestamps. For a qualifying
DHL eCommerce shipment, a USPS tracker can also advance it to in-transit or delivered using the
current status alone. Only then is the tracker record written and a tracking-update event published.

For DHL eCommerce, new EasyPost trackers, including those created for validation, use USPS when
the code is a 22-digit IMpb package identifier starting with `92`, `93`, or `94`, optionally
preceded by `420` and a five-digit ZIP, and its package check digit is valid. The shipment keeps
its DHL eCommerce carrier and retailer tracking link.

Applying a tracking update walks the tracker's details; each detail with both a status and a
timestamp advances the shipment:

- `in_transit`, `out_for_delivery` → advance to in-transit at that timestamp;
- `delivered` → advance to delivered at that timestamp;
- `failure` → stamp the failure timestamp when it is later than the recorded one;
- `return_to_sender` → stamp the return timestamp when it is later than the recorded one;
- `pre_transit`, `available_for_pickup`, `cancelled`, `unknown`, `error` → no state change.

When the tracker's current status does not appear among its details, that status is applied with
the current time.

Each refresh covers a single shipment. It skips a shipment with no tracking code. A shipment
whose brand-provided carrier name is one of the carriers known to have no usable tracking feed
MUST NOT get a tracker at all: tracker lookup returns nothing for it, so the tracker-creation-failure
timestamp is stamped and the shipment stays un-tracked and progresses only through the fallback
advancement below. The same happens whenever no tracker can be created or found for any other
reason. The no-usable-feed carriers are currently EXLA, Canada Post, Aramex, Dayton Freight,
UniUni, Yanwen, R+L Carriers, ABF Freight, Central Transport, ESTES and Team Global Express,
matched case-insensitively. When Aramex is configured, the match also accepts names that start
with `Aramex` followed by whitespace and URLs whose host is `aramex.com` or `www.aramex.com`.
These names and URLs can include pasted tracking text across multiple lines.
Removing Aramex from the configured list disables these alias matches. Existing EasyPost trackers
can return before the skip check; this policy does not correct them. Sapient trackers are never
re-fetched on the refresh path. For a third-party-billing or auto-reimbursement shipment, the
refresh also looks up and persists the tracking codes associated with the same carrier shipment.

Shipments created within the trailing 90 days are re-polled on a schedule in seven-day windows.

Carrier measurement and rate fetches are skipped for a shipment when its costs are already
finalized and it already has carrier-sourced measurements, when its latest measurements came from
the UPS SFTP feed, when a rate was fetched for it in the last 30 minutes, when it is a
Ship-with-Faire UPS shipment, or when it has no tracking code. Only FedEx and UPS shipments are
fetched. Package dimensions from the FedEx or UPS Track API MUST be ignored unless the unit and
every length, width and height are present and positive; such a shipment is treated as having
no carrier dimensions.

### Finalizing carrier-reported shipment costs

When a brand order enters `SHIPPED_WAITING_ON_CARRIER_DATA` — which only third-party-billing and
auto-reimbursement orders do — a delayed advance is scheduled against the brand's payout term:
23 hours out for next-day ACH and credit card, and 72 hours out for ACH net-30 and net-60. Any
other payout term falls back to 23 hours.

When that advance runs, an order no longer in `SHIPPED_WAITING_ON_CARRIER_DATA` is skipped if it
is `SHIPPED`, `DELIVERED` or `CANCELED`, and aborted for any other state. An order whose shipment
set no longer contains every shipment it had when the advance was scheduled MUST be aborted
rather than finalized; this drift check is enforced in production.

Missing shipments for tracking codes associated with the order's existing shipments are created
first.

Cost per shipment is resolved in this order, first source that covers every shipment wins:

1. the latest tracked carrier rate recorded for that shipment;
2. if any shipment has none, carrier data is re-fetched synchronously and the rates re-read;
3. if any shipment still has none, a per-method fallback covers the whole order —
   third-party billing falls back to the model shipping-cost estimate for the order divided
   across its shipments; auto-reimbursement falls back to each shipment's brand-reported cost,
   capped cumulatively across the order at 50% of the order's item value.

Third-party billing reads the margin-included rate and treats a shipment as having no cost unless
both that rate and the Faire rate are present. Auto-reimbursement reads the uninflated rate and
treats a shipment missing only the Faire rate as costed.

A shipment whose tracking code is already carried by another of the same brand's shipments that
has been charged or covered is costed at zero. What counts as already charged depends on that
other shipment's method: Ship with Faire and Fulfilled by Faire always count; Ship-on-your-own
and auto-reimbursement count when the retailer was charged; third-party billing counts when the
retailer was charged or the cost shown to the brand exceeds packaging and handling.

The whole finalization holds a global lock on every tracking code on the order. When the lock
cannot be taken the job MUST retry rather than finalize, five minutes later.

Under the lock, the order's shipments are advanced to in-transit through the validated transition,
the resolved costs are written, and the cost update, the shipping-cost recalculation and the
order's advance to `SHIPPED` commit in one transaction. Third-party billing records Faire's cost
in both brand currency and USD at the brand order's rate; auto-reimbursement records no Faire
cost. Afterwards, shipments already delivered are refreshed so the order reaches `DELIVERED`
asynchronously.

An admin moving an order waiting on carrier data straight to delivered finalizes its costs first,
without the delivery refresh; this is the production behavior. A tracking-code lock conflict MUST
fail that request rather than skip finalization.

### Updating tracking information after the fact

A brand or admin corrects the carrier or the tracking code on an existing shipment. The update
MUST be rejected when the shipment has already been delivered, and when it supplies both a known
carrier and a free-text carrier name.

Setting a known carrier clears any brand-provided carrier name; setting a brand-provided name
clears the known carrier. A tracking code that differs from the stored one after trimming is
stored with an update timestamp and triggers a re-track — delayed for fulfillment methods that
defer the create-update refresh, immediate otherwise. On staging2 and prerelease, a tracking code
that names a tracking state re-tracks immediately. A blank or unchanged tracking code changes
nothing and triggers no re-track.

### Removing shipments from a brand order

Deleting shipments routes by the order's fulfillment method: Ship-on-your-own and
auto-reimbursement together, third-party billing, and Fulfilled by Faire each accept deletion
through their own path; Ship with Faire MUST be rejected in favour of cancellation; an order with
no fulfillment method MUST be rejected.

A deletion MUST be rejected when the shipment list is empty, when the brand order has already
been delivered, when the order's payment state blocks shipping updates, or when a named shipment
is not associated with the order. Deleting a shipment unlinks its shipment items from the order,
recomputes the order's fulfillment state and partial costs, and restamps shipping tax.

Deleting the last shipment from an order in `SHIPPED_WAITING_ON_CARRIER_DATA` reverts it to
`PROCESSING`.

### Rescuing stalled shipments and orders

Several scheduled passes advance shipments and orders that carrier tracking never advanced. Each
works through the same validated transitions as live tracking, so state-machine entry conditions
still apply.

- Shipments not purchased through Ship with Faire whose brand is based outside the US and Canada,
  ships from outside them, or has a ship-from address outside them, that are not in transit, were
  created in the trailing 120 days and at least a day ago, and whose brand order is past its
  expected ship date, are advanced to in-transit; those that have sat in transit past a threshold
  are advanced to delivered.
- Shipments not purchased through Ship with Faire whose tracking status is absent or unknown, that
  are attached to at least one brand order and not linked to a return order, and are aged past the
  auto-mark threshold, are advanced to in-transit. Until this runs, such a shipment stays in `NEW`
  and its order stays in `PROCESSING`, so neither the brand payout nor the retailer charge happens.
  These passes select on the shipment not being Ship with Faire rather than on it being
  Ship-on-your-own, so they also pick up auto-reimbursement and third-party-billing shipments.
- Brand orders whose tracking last updated more than 21 days ago have all of their shipments
  advanced to delivered.
- A brand order is moved to `SHIPPED` when it is in `PROCESSING`, has at least one shipment,
  every shipment has a tracking-validity row, every row qualifies as stuck, all rows carry the
  same validation result, and the youngest row is more than two days old. A row qualifies as
  stuck IFF its result is `UNRECOGNIZED_CARRIER` or `OTHER_ERROR`, or its result is `VALID` and
  its carrier is on the valid-carrier override list — that list is empty in production, so no
  `VALID` row currently qualifies. A row that may still receive
  tracking updates, and a row carrying a permanent tracking error, MUST NOT qualify. The order's
  state is re-checked when the move runs, and an order no longer in `PROCESSING` is skipped.
  Eligibility is decided from the validity rows alone and never from the fulfillment method, and
  rows exist for auto-reimbursement as well as Ship-on-your-own, so this pass can move an
  auto-reimbursement order to `SHIPPED` outside the carrier-data finalization flow.

### Adjusting a fixed shipping cost before the order ships

A brand asks for a different fixed shipping cost on a brand-funded guaranteed flat-rate brand
order. The request MUST be rejected, checked in this order: the order's shipping cost source is
not `GUARANTEED_FLAT_RATE`; an active adjustment already exists; the order is already `SHIPPED` or
`DELIVERED`; the order has no fixed brand shipping cost; or the order has free shipping. The
adjustment GET's `isRequestAdjustmentEligible` applies the same checks, so the brand portal never
offers a request the endpoint would reject.

Where the request goes:

1. the request is not an increase → auto-approved as a downward adjustment, and the retailer is
   notified;
2. otherwise → retailer review: the order moves to
   `PENDING_RETAILER_SHIPPING_COST_ADJUSTMENT_CONFIRMATION`, the retailer is emailed and gets an
   in-product order-issue notification, a reminder is scheduled for 23 days out and an expiry for
   30 days out.

A request with no original amount to compare against is treated as an increase. Routing re-reads
free shipping from a replica after the checks commit, so an order that gains free shipping in
between is still routed the free-shipping way: auto-approved below Faire's risk threshold, sent to
Faire admin review above it.

Approval sets the order's fixed brand shipping cost. Retailer approval and downward
auto-approval also set the fixed retailer shipping cost and return an order awaiting retailer
confirmation to `BRAND_CONTACTED`; Faire admin approval sets only the brand-side cost. Every
approval recomputes the order's shipment partial costs and shipping tax. Retailer approval
requires both that the order is in `PENDING_RETAILER_SHIPPING_COST_ADJUSTMENT_CONFIRMATION` and
that the adjustment is pending retailer review; admins may approve from any state. Approving an
already-approved adjustment MUST be a no-op.

Rejecting an adjustment cancels the brand order. An adjustment still pending retailer review when
its 30-day expiry fires is rejected and its order cancelled. A brand MAY cancel an adjustment while
it is `CREATED`, `PENDING_ADMIN_REVIEW` or `PENDING_RETAILER_REVIEW`, regardless of the order's
current `estimatedShippingCostSource` — source can change after Request, and brands must still be
able to unblock a stuck pending adjustment. Any other brand cancel MUST be rejected. The adjustment
GET's `isCancelAdjustmentEligible` applies the same state-only rule. Cancelling an already-cancelled
adjustment is a no-op; cancelling one that put the order into the confirmation state returns the
order to `BRAND_CONTACTED` and deletes its support ticket.

While an adjustment is pending review, shipment creation and updates on that order MUST be
rejected.

### Edge cases

- WHEN no tracker can be created for a shipment, the tracker-creation-failure timestamp is
  stamped and the shipment relies on the fallback auto-advancement to progress.
- WHEN a carrier reports an in-transit timestamp more than a day in the future, a tracking update
  is applied only while the shipment has no in-transit timestamp or its recorded one is itself in
  the future.
- WHEN a tracking update collides with a concurrent write, the update is retried later rather
  than dropped.
- WHEN no tracked carrier rate can be obtained for every shipment on an order waiting on carrier
  data, the per-method fallback above supplies costs, the order still advances to `SHIPPED`, and
  the fallback is recorded against the order.
- WHEN a shipment is not linked to any brand order — a return shipment, for example — its state
  advances but no order advancement happens.
- WHEN a flash-sale consolidation list exists for an order, shipment items for the consolidated
  orders are created against the new shipments and those orders advanced to `PROCESSING`;
  consolidation is refused when the primary order already has more than one shipment, when a
  consolidated order already has shipments, or when a consolidated order is in a payable-invoice
  state.
- WHEN a shipment is hand-delivered, it needs no tracking code and no refresh is scheduled for it.
- WHEN every shipment of a guaranteed-shipping brand order is hand-delivered, the retailer MUST be
  charged no shipping. WHILE the order's final payout has not started, the brand's fixed shipping
  cost is also set to zero, so its payout includes no guaranteed shipping; an order already paid
  out MUST keep its fixed shipping cost.

---

## Risks, assumptions, and invariants

- Assumption: the brand-order ↔ shipment association is owned by Orders, so shipment writes and
  brand-order advancement are two steps that commit separately unless a flow explicitly shares
  one transaction.
- Assumption: brand-provided carrier names and tracking codes are untrusted input; a carrier may
  never produce a usable tracker for them.
- Invariant: a brand order MUST NOT carry shipments of more than one fulfillment method.
- Invariant: shipment state MUST only move forward; a re-advance to a state already reached MUST
  leave the state unchanged, so duplicate tracking events and job retries MUST NOT double-apply
  it. This covers state only: a repeated delivery event still overwrites the delivered timestamp.
- Invariant: a brand order in `SHIPPED_WAITING_ON_CARRIER_DATA` MUST NOT be advanced by the
  asynchronous shipment-event handler; only the cost-finalization flow may move it out of that
  state, whether that flow runs on its delayed schedule or is triggered by an admin.
- Invariant: a shipment's cost MUST NOT be paid twice across shipments sharing one tracking code.
- Invariant: a Ship-with-Faire brand order MUST NOT reach `SHIPPED_WAITING_ON_CARRIER_DATA`. Its
  shipments are cost-finalized on their way to in-transit, so the Ship-with-Faire arm of the
  cost-finalization fallback is unreachable by definition and MUST remain unreachable.
- Invariant: retailer shipping cost MUST stay at or below the brand order's retailer
  shipping-cost cap, and MUST NOT go negative.
- Known limitation: a shipment whose carrier never produces a tracker only progresses through the
  scheduled fallback advancement, so its brand payout and retailer charge are delayed until that
  pass runs.
- Known limitation: cost finalization runs on a fixed delay after the order enters
  `SHIPPED_WAITING_ON_CARRIER_DATA`, so carrier data arriving after that delay is not reflected in
  the finalized cost.
- Known limitation: once a hand-delivered guaranteed-shipping order's brand fixed shipping cost is
  set to zero, it is not restored if a carrier shipment later replaces the hand-delivered one; the
  brand is then paid no guaranteed shipping while the retailer is charged it. This is rarely
  reachable: hand delivery marks the order delivered, shipments cannot be deleted from a delivered
  order, and shipment changes are blocked once the retailer payment exists.
