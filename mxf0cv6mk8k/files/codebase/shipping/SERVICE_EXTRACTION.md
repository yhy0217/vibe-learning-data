<!-- service-extraction-config
service-root: shipping
monolith-modules:
  - backend/backend-shipments
# Optional fields — uncomment and fill in as the service adopts each pattern:
# migrating-entity-base-classes:
#   - (shipping does not use a common migrating entity base class)
# sot-setting-prefix: SHIPPING_SERVICE_AS_SOURCE_OF_TRUTH_
-->

# Shipping Service Extraction — Current State

> **Target state:** [`SERVICE_BOUNDARY.md`](./SERVICE_BOUNDARY.md)

This document tracks the current state of the Shipping Service extraction.
It describes what lives in the service today, what still lives in the
monolith, and the known constraints that shape when remaining features can
be moved.

For what the service _should_ own long-term, see the sibling
`SERVICE_BOUNDARY.md`.

## Summary

The Shipping Service is in active extraction from the monolith. Vendor
integration calls (EasyPost, Sapient, DHL, ShipBob), shipment tracking
webhooks, rate retrieval, insurance, pickups, documents, and Ship with
Faire logic have been moved into the service or its migrating staging area.
Fulfillment sync (Fulfilled by Faire) runs entirely in the service.
Significant shipment lifecycle code — including purchase orchestration,
brand-order-coupled flows, and carrier billing reconciliation — still
lives in `backend-shipments` in the monolith.

## What Lives in the Service Today

### Features

<!-- BEGIN auto-generated: features -->

- **DTF Invoices** — Persists Delivered-to-Faire (DTF) carrier invoice costs
  keyed by tracking code for DHL, FedEx, and UPS invoice feeds.

  _Modules in the service:_ `shipping-dtf-invoices`.

- **Fulfillment** — Fulfilled by Faire integration: credentials, sync
  settings, product push, inventory sync, and fulfillment request lifecycle.

  _Modules in the service:_ `fulfillment-client`.

- **Profile** — Brand shipping preferences, including admin-managed Delivered
  Duty Paid (DDP) whitelist settings per brand.

  _Modules in the service:_ `shipping-profile`, `shipping-profile-migrating`.

<!-- END auto-generated: features -->

- **DTF carrier invoice ingestion** — Hourly, settings-gated listing and parse
  of DHL, FedEx, and UPS invoice CSVs from `shipping-carrier-dtf-invoices`.
  Observation-phase: S3 in, structured logs out; no persistence.

### Service Infrastructure

<!-- BEGIN auto-generated: service-infrastructure -->

- `shipping-client` — RPC client for the Shipping Service.
- `shipping-datamigrations-api` — Database migration configuration for the Shipping Service's data stores.
- `shipping-migrating` — Staging area for shipping code being moved from the monolith.
- `shipping-migrating-api` — Public API surface for shipping-migrating.
- `shipping-migrating-persistence` — Persistence entities and queries for shipping-migrating.
- `shipping-migrating-settings` — Settings (feature flags, configuration) for shipping-migrating.
- `shipping-settings` — Settings (feature flags, configuration) for shipping.

<!-- END auto-generated: service-infrastructure -->

## What Still Lives in the Monolith

The following in-scope features (per `SERVICE_BOUNDARY.md`) have not yet
fully moved out of `backend-shipments`:

- **Shipment purchase orchestration** — The fulfillment purchase flow
  (creating shipments from brand orders) still runs in the monolith due
  to deep coupling with brand-order state transitions.
- **Brand-order-coupled shipping flows** — Brand order delivery marking,
  stale-tracking cleanup, and consolidation logic remain in the monolith.
- **Shipping address services** — Ship-from and ship-to address resolution
  still live in `backend-shipments`.
- **Commercial invoice generation** — Commercial invoice logic has not
  moved.
- **FedEx invoice reconciliation** — FedEx invoice processing and
  line-item reconciliation remain in the monolith.
- **Shipment replication consumers** — Event consumers that replicate
  shipment data into the monolith's read models.

## Cross-Service Interactions

- **Orders / Monolith → Shipping** — RPCs to fetch rates, purchase
  shipments, manage trackers, buy insurance, and schedule pickups.
- **Shipping → Orders / Monolith** — RPCs to fetch brand-order data
  needed for rating and purchase; synchronous call to advance brand-order
  state after shipment purchase.
- **Shipping → Monolith (events)** — Shipment state-change events consumed
  by the monolith to update brand-order state and trigger downstream flows.
- **EasyPost → Shipping** — Tracker update webhooks routed to the shipping
  service.
- **Sapient → Shipping** — Tracker update webhooks routed to the shipping
  service.
- **Shipping → EasyPost** — Rate requests, label purchases, tracker
  creation, insurance purchases.
- **Shipping → ShipBob** — Fulfillment request push, inventory sync,
  product sync, webhook subscription.
- **Shipping → Catalogs** — Product and inventory data consumed via client
  for fulfillment sync.
- **Shipping → AI Bridge** — ML model calls for shipping cost prediction.
- **Shipping → Email Sender** — Shipping notification emails delegated to
  email-sender service.
- **Carts → Shipping (RPC)** — Cart fetches estimates for non-guaranteed
  shipping costs from shipping.

## Ordering Constraints

- **`DbShipment` migration must precede full purchase-flow migration** —
  The fulfillment purchase flow cannot fully move until `DbShipment` is
  owned by the shipping service, because purchase creates shipment records
  and updates brand-order state in the same transaction today.
- **Address replication before address-dependent flows** — Flows that
  resolve ship-to/ship-from addresses need either replicated address data
  or reliable RPC fallback before they can move.
- **Brand-order state coupling** — Any flow that directly mutates
  brand-order state must be converted to event-driven updates before
  moving to the shipping service.
