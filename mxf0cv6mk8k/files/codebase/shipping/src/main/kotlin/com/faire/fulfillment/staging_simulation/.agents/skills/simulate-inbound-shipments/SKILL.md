---
name: simulate-inbound-shipments
description: Behavior guide for the non-production Admin tool that changes an inbound shipment's ShipBob status.
metadata:
  product_area: FULFILLMENT_INBOUND
  spec_kind: feature-guide
  id: cae9242c-93a4-4754-906c-dfd218630310
  version: 4
paths:
  - "shipping/src/main/kotlin/com/faire/fulfillment/staging_simulation/**/*InboundShipment*.kt"
---

# Simulate a ShipBob receiving status

Admin can change the status shown in Faire for an existing ShipBob receiving order. This
does not submit a shipment, contact ShipBob, or change warehouse dates, boxes or stock.
The next vendor sync can replace the simulated status and item quantities.

## Behavior

`SimulateInboundShipmentAdminAction` rejects production. Reads require `ADMIN_VIEW_BRAND_INTEGRATIONS`;
writes require `ADMIN_MANAGE_PRODUCT_INVENTORY`. The selected brand must own the shipment.
Drafts, failed and pending submissions, cancelled shipments and shipments without a receiving order ID are read-only.
`Cancelled` is not a simulation target. Only the real cancellation flow or vendor sync can record a cancellation date.

`SimulateInboundShipmentService` uses the normal ShipBob status mapping. `Completed` reflects
the stored expected and stowed totals per SKU. By default it leaves item quantities unchanged.
Only `Completed` accepts `item_quantities` with an `inbound_shipment_item_token` and non-negative
`quantity` per item. This sets both received and stowed counts, leaving omitted items unchanged.
For full receipt, fetch `GET /items` with `brand_token` and `inbound_shipment_token`.
Each page returns up to 100 active items. Pass `next_item_token` as `after_item_token`
until no next token is returned. Send each item's `expected_quantity` in one completion request.
Requests allow up to 10,000 items. Received and stowed shipment totals must each fit in a signed 32-bit integer.
Changing status later does not restore previous quantities.

## How to test

Under `/api/v3/shipping/admin/fulfillment/simulate-inbound-shipment`:

1. `GET /list?brand_token=...` and select a row with `can_simulate`. Optionally use `query`
   for an inbound token or receiving order ID, and `page_number` for pagination.
2. `POST` to the base route with `brand_token`, `inbound_shipment_token`, and a `vendor_status`
   from `available_vendor_statuses`. Try `ProcessingAtHub` and verify Faire returns `RECEIVING`.
3. Change the same shipment back to `Awaiting`. A different brand token must fail.
4. For a single item with 12 expected and 0 stowed, post `Completed` with quantity 10
   and verify `COMPLETED_WITH_DISCREPANCIES`. Repeat with quantity 12 and verify
   `COMPLETED_WITHOUT_DISCREPANCIES` and 12 received and stowed.

```sh
pkg=//shipping/src/integrationTest/kotlin/com/faire/fulfillment/staging_simulation/admin
bazel test "$pkg:simulate_inbound_shipment_admin_action_test" --config=faire_remote_executor
```
