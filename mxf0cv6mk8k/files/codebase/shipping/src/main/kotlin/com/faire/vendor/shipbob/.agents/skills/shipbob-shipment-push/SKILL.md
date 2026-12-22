---
name: shipbob-shipment-push
description: >
  Behavior guide for saving ShipBob boxes and pushing them into FBF shipments: the order.shipped
  webhook saving each box as a fulfillment_shipments row with no shipment token, the push job that
  creates the shipments once ShipBob billing exists, the 15-minute sweeper, the push exclusion
  columns for boxes we exclude from retries, and deliveries that arrive before a box is created.
  Use when changing ShipbobWebhookApi's order.shipped branch, the classes in vendor/shipbob/push,
  ShipbobShipmentPushSweeperTask, the delivered branch of ShipbobShipmentEventJobHandler, the
  push_exclusion_reason and pending_delivered_at columns, or the ShipBob push
  settings.
metadata:
  product_area: FULFILLED_BY_FAIRE
  spec_kind: feature-guide
paths:
  - "shipping/src/main/kotlin/com/faire/vendor/shipbob/push/**"
  - "shipping/src/main/kotlin/com/faire/vendor/shipbob/webhooks/ShipbobWebhookApi.kt"
  - "shipping/src/main/kotlin/com/faire/vendor/shipbob/jobs/ShipbobShipmentEventJobHandler.kt"
  - "shipping/src/main/kotlin/com/faire/fulfillment/tasks/ShipbobShipmentPushSweeperTask.kt"
---

# ShipBob shipment push

## Feature Summary

ShipBob sends `order.shipped` when it buys the label for a box of an FBF order, sometimes before it
posts the charge Faire needs to price the box. The carrier pickup, and ShipBob's `Completed` and
`Fulfilled` statuses, can come hours later, at the warehouse's end-of-day cutoff. With
`ENABLE_SHIPBOB_WEBHOOK_SAVES_BOXES_FOR_BRANDS_261202` on for the brand, or
`ENABLE_SHIPBOB_WEBHOOK_SAVES_BOXES_FOR_BATCHES_261202` on for a batched request, the webhook saves
every box straight away and answers 200. A push job creates the FBF shipments once every labeled box
of the fulfillment request is billed, so retailers get tracking at label time, as on the legacy path,
and no box is lost while ShipBob billing catches up.

ShipBob can post the residential surcharge after Faire has saved the shipment price. For brand
orders, Faire adds $3.06 to each USD FedEx box sent to a USPS residential address when the service
is present and isn't plain Ground. The push job, legacy shipped job, and stuck-order reconciliation
all use the same rule. A posted charge or refund takes precedence over the estimate. Batched
requests and older queued costs that don't identify whether a residential charge was present keep
their existing invoice pricing.

## Scope and boundaries

- In scope: saving boxes from `order.shipped`, the push job, the sweeper, excluding boxes, and
  `shipment.delivered` for boxes not created yet.
- Out of scope: creating the shipment itself. `ShipbobFulfillmentShipmentCreator` and the backend's
  brand-order gate own that, and the legacy shipped job shares them.
- Legacy integration orders (`bo_` reference ids) never enter this flow.

## Terminology

- **Saved box:** a `fulfillment_shipments` row with an external shipment id and no shipment token.
- **Linked box:** the same row once the push job has created its shipment and set the token.
- **Excluded box:** a saved box with `push_exclusion_reason` set. Never retried.
- **Labeled box:** a box ShipBob reports with a tracking number and a carrier, whatever its status.

## Key behaviours and flows

The webhook drops boxes with no ShipBob shipment id and boxes whose status is `Cancelled` or
`Exception`, and logs each drop even when it saves nothing. It saves the rest whatever their status
unless a row already exists for that ShipBob shipment id, and publishes one push job when it saved a
box. Saving a box ShipBob has not labeled yet is intended: the push job waits for it rather than lose
it, and excludes it after 15 days if it never gets a label.

The push job, per fulfillment request and under the create lock:

- excludes every box when the brand has shipment tracking sync off, or when the request has no
  ShipBob order id;
- fetches the order from ShipBob with Faire's parent account for batched `fo_` orders and with the
  brand's account otherwise;
- when ShipBob doesn't find the stored order id, looks the order up by the request token, ShipBob's
  reference id. A create that timed out and was retried can leave two orders for one request. It
  stores the id of the only live match, or of the latest match when all are cancelled, and carries
  on. With no match, or multiple live matches, the run fails and retries without excluding any box.
  Stuck-order reconciliation does the same lookup, and when multiple live orders match it skips the
  request instead of cancelling it;
- excludes every box when the order is cancelled, and otherwise does not wait on the order status:
  ShipBob keeps an order `Processing` until the warehouse ships it, hours after the labels exist;
- excludes cancelled, exception and missing boxes and boxes with no linkable products, saves labeled
  boxes it had not seen and waits for their billing;
- only creates labeled boxes that are not `OnHold`. A saved box ShipBob has not labeled yet or holds
  stays saved without holding back its labeled siblings, and the job waits while no saved box is
  ready;
- checks billing for the labeled boxes only after the order, so a box ShipBob cancels never holds
  back its billed siblings, and waits while any of them is unbilled or its billing does not add up;
- creates the labeled boxes together. A brand-order refusal excludes them, as
  `ADDED_AFTER_ORDER_SHIPPED` when another box of the request is already linked; a rejected update
  or a tracking code in use excludes only that box. A "Cannot mix fulfillment methods" refusal means
  the brand order was moved off FBF while ShipBob still shipped it, a possible double fulfillment:
  it logs an error and excludes the box as the alerting `FULFILLED_OUTSIDE_FBF`. The legacy shipped
  job and stuck-order reconciliation log the same error and skip the request instead of retrying.

A box labeled after its siblings were created is created on its own, and the backend may refuse it
as `ADDED_AFTER_ORDER_SHIPPED` once the brand order has shipped. The legacy shipped job behaves the
same way. Holding labeled boxes back would delay their tracking, and a sibling that never gets a
label would hold them back until they expire.

Like the legacy path, a box is created once it is labeled and billed, before the carrier picks it
up.

A `shipment.delivered` webhook for a saved box marks the row delivered and records ShipBob's
delivery date, or the current time when ShipBob has none, in `pending_delivered_at`. If the push job
links the box while the webhook is being handled, the webhook job retries and takes the linked-box
path. At the end of every run, even one that failed, the push job forwards the pending delivery of
each linked box of the request to the backend and clears it. A forward that fails logs an error and
stays pending for the next run. One the backend rejects with a client error other than 408, 409 or
429, or one that fails 15 or more days after ShipBob's delivery date, logs an error and is dropped.

A waiting run creates nothing and finishes without a retry; the next published job picks the request
up again. Only a run that finds the create lock held is retried by the job queue. A run that would
wait on boxes saved 15 or more days ago excludes those boxes as `RETRY_WINDOW_EXPIRED` instead, and
the next run creates the siblings that were waiting on them. A run that throws after loading the
boxes, for example because the ShipBob order or the brand order can't be loaded or the backend keeps
failing, excludes its boxes saved 15 or more days ago the same way before rethrowing. A ShipBob order
the client can't deserialize is the exception to rethrowing: retrying gets the same body back, so
the run logs an error and skips without job-queue retries, and the sweeper tries again every 15
minutes until a fix makes the response readable. Its boxes are not excluded, because a code fix can
recover them. A job for a
fulfillment request with no fulfillment order logs an error and finishes without a retry; its boxes
can't be routed, so they're never excluded.

The sweeper publishes the push job every 15 minutes for each fulfillment request with saved,
non-excluded boxes, whatever their age, so the push job can stop retrying the old ones, and for each
request with a linked box whose delivery is still pending. It reads every waiting box on each run,
1,000 at a time oldest first, so a backlog never hides newer boxes behind older ones.

## Settings, flags, and overrides

- `ENABLE_SHIPBOB_WEBHOOK_SAVES_BOXES_FOR_BRANDS_261202`: per brand, for brand-order requests. When
  off, the webhook keeps the billing lookup and answers 400 until billing exists, and skips boxes
  with no shipment id with an error. Requests the webhook can't find always keep the billing
  lookup. Saved boxes keep draining either way.
- `ENABLE_SHIPBOB_WEBHOOK_SAVES_BOXES_FOR_BATCHES_261202`: site-wide, for batched `fo_` requests,
  which have no single brand. Off keeps the billing lookup for them.
- `ENABLE_SHIPBOB_SHIPMENT_PUSH_261112`: pause switch for the push job and the sweeper. When off,
  saved boxes wait; nothing is lost.

## Common pitfalls

- An exclusion is terminal. Only exclude a box for reasons a retry cannot fix.
- Never key a saved box by tracking code; ShipBob can resend a box with new tracking.
- A box dropped for a missing id is logged as an error and counted on the webhook box metric with
  `alerts:true`. The push job only reads the ShipBob order while the request has a box waiting, so
  it recovers such a box only when a sibling is still waiting.
- Multiple live matches log a warning with the matching ShipBob order ids. Neither the push job nor
  reconciliation ever picks between live orders, so the request stays stuck until someone cancels
  the duplicate in ShipBob.
- Two webhooks for the same order can both try to save a box. The second fails on the unique key
  and answers 500, and ShipBob's retry finds the row and skips it.
- The sweeper records two gauges on every run, even when the push is paused: the age of the oldest
  pushable box, and the number of waiting boxes (`backlog_boxes`, with `kind` `PUSHABLE` or
  `PENDING_DELIVERY`). Alert on both: a growing pushable backlog or an old box means ShipBob
  billing is late or push runs are failing. A box past 15 days stays on the age gauge until a push
  run excludes it, so an age past 15 days means the push is paused, push jobs aren't running, or
  the request has no fulfillment order.

## How to test

- Push job, its store and the webhook box saver, with fake ShipBob and backend clients:
  `bazel test //shipping/src/componentTest/kotlin/com/faire/vendor/shipbob/push:all --config=faire_remote_executor`
- Webhook and delivered flow:
  `bazel test //shipping/src/integrationTest/kotlin/com/faire/vendor/shipbob/webhooks:all //shipping/src/integrationTest/kotlin/com/faire/vendor/shipbob/jobs:all --config=faire_remote_executor`
- Sweeper:
  `bazel test //shipping/src/integrationTest/kotlin/com/faire/fulfillment/tasks:shipbob_shipment_push_sweeper_task_integration_test --config=faire_remote_executor`
