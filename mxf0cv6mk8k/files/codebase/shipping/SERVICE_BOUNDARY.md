# Shipping Service Boundary

> **This document describes the desired end-state of the Shipping Service.**
> It declares what the service should own and what it should not own when
> the extraction is complete. The service today does not yet fully match
> this boundary; in-flight migration status lives in [`SERVICE_EXTRACTION.md`](./SERVICE_EXTRACTION.md).
>
> **Reference:** > [Shipping Service Proposal][1] ·
> [Value Pillar Service Boundaries][2]

[1]: https://www.notion.so/faire/Shipping-Service-Proposal-15f2efb5c25a80d58fe2e0bfe0223ae9
[2]: https://www.notion.so/faire/WIP-Value-Pillar-Service-Boundaries-3502efb5c25a807e92dec8c59a475a09

## Purpose

The Shipping Service owns the end-to-end lifecycle of shipments: from rate
estimation and label purchase through tracking, delivery confirmation, and
post-delivery issues. It is the single source of truth for shipment entities
and tracking data, and the only service that differentiates between carrier
providers. All calls to external shipping integrations flow through this
service; no other service calls carriers directly.

## What Lives Here

### Shipments & Tracking

- **Shipment Lifecycle** — Creation, state transitions, and completion of shipments for brand orders.
- **Shipment Tracking** — Tracker creation with external vendors (EasyPost, Sapient), webhook ingestion, and
  delivery-status updates.
- **Shipment Issues** — Post-ship issues such as lost, damaged, or delayed packages.
- **Shipment Documents** — Commercial invoices, customs documents, and document batch uploads.
- **Shipment Physical Measurements** — Package dimensions and weights used for rating and label purchase.

### Rates & Cost

- **Shipping Rates** — Rate retrieval from carriers and rate presentation to brands.
- **Shipping Estimates** — Pre-checkout shipping-cost estimates surfaced to retailers and brands.
- **Shipping Cost Prediction** — ML-assisted cost prediction used in pricing and margin calculations.
- **DTF Carrier Invoice Ingestion** — Ingestion of DHL, FedEx, and UPS carrier invoice costs for Billed-to-Faire shipments.

### Ship with Faire (SWF)

- **SWF Margin Discounts** — Margin discount configuration applied to SWF shipments based on user data.

### Carrier Integrations

- **EasyPost** — Primary multi-carrier integration for rating, label purchase, and end-shipper management.
- **UPS** — UPS rating, label purchase, and UPS DAP carrier-account management.
- **DHL** — DHL eCommerce integration for international shipments.
- **ShipBob** — Integration with ShipBob as a third-party logistics provider.
- **Carrier Messaging** — Carrier-specific messaging and status communication to brands.

### Fulfillment

- **Fulfillment Orchestration** — Receiving fulfillment order requests and coordinating any vendor data and
  integrations to carry out those fulfillment requests.
- **Fulfillment Sync** — Credentials, sync settings, and request/shipment lifecycle for external fulfillment
  integrations (Fulfilled by Faire).

### Shipping Configuration

- **Shipping Profiles** — Brand-level shipping configuration (methods, regions, carrier preferences).
- **Scheduled Pickups** — Scheduling and managing carrier pickups for brands.
- **Third-Party Billing** — Billing profiles and account numbers for brands that bill shipping to their own
  carrier accounts.

### Insurance & Reimbursement

- **Shipment Insurance** — Insurance purchase attempts and coverage for shipments.
- **Auto-Reimbursement** — Automatic reimbursement profiles and rules for shipping-related losses.

## What Does Not Live Here

The following are explicitly outside the Shipping Service. Code and data
for these features belong to other services or domains.

### Orders & Brand Order State

- **Brand Order ↔ Shipment Association** — Owned by Orders. The link between brand orders and shipments
  (shipment items) is not owned here.
- **Brand Order State Transitions** — Owned by Orders. The Shipping Service emits shipment events; the orders
  service consumes them to advance brand order state.
- **Order Creation & Management** — Owned by Orders. The Shipping Service receives brand-order data as input but
  does not own order lifecycle.
- **Cart & Checkout** — Owned by Carts. Shipping estimates are provided via RPC but checkout orchestration is
  not owned here.
- **Packing Slips** — Owned by Orders.
- **Splitting Brand Orders into Fulfillment Requests** — Owned by Orders. The Shipping Service receives
  fulfillment order requests and coordinates any vendor data and integrations to carry out those fulfillment
  requests, but does not decide how brand orders are split into fulfillment requests.

### Cost Adjustments & Presentation

- **User-Facing Shipment Cost** — The Shipping Service exposes raw shipment costs. The orders service owns all
  cost adjustments that depend on order context (free shipping, shipping caps, retailer adjustments) before presenting
  costs to users.
- **Brand Shipping Subsidies** — Owned by monolith (`backend-brand-shipping-subsidies`). Subsidy computation and
  funding are outside this boundary.

### Tariffs & Tax

- **Tariff Code Overrides & Validation** — Not owned here; tariff-code logic and product-to-tariff-code associations
  live elsewhere.
- **Tax Item Persistence** — Tax items are not persisted or managed by this service.

### Address & Location

- **Addresses** — Addresses are consumed as replicated views or fetched via RPC; they are not owned in this service.
- **Address Validation** — Not owned here, except where EasyPost vendor calls are required specifically for
  shipment purchase.
- **Shipping Origin** — Shipping origin data (a wrapper around addresses with extra metadata) is not owned here.

### Payments & Money Movement

- **Payment Processing** — Owned by Payments. Shipping cost settlement and brand payouts are not owned here.

## Authoritative Data

The Shipping Service is the source of truth for:

- Shipment records, state, and lifecycle events.
- Shipment trackers and tracking events.
- Shipment issues and resolutions.
- Shipment documents, document batches, and uploads.
- Shipping rates retrieved from carriers.
- EasyPost shipment records and end-shipper associations.
- Ship with Faire availability, margin discounts, and rate overrides.
- Fulfillment requests and fulfillment-shipment associations.
- Brand shipping profiles and carrier preferences.
- Scheduled pickup records.
- Third-party billing profiles and carrier account numbers.
- Shipment insurance records and purchase attempts.
- Auto-reimbursement profiles.
- Shipment physical measurements (package dimensions and weights).
- DTF invoice tracking-code costs, including net charges, carrier invoice IDs, tracking codes, and shipment tokens.

Data owned by other services (addresses, brand-order details, product
dimensions, payment instruments, shipment items) is accessed via RPC or
replicated views; it is never updated here.
