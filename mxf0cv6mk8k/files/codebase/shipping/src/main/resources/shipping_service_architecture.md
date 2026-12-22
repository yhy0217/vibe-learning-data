# Shipping Service Purpose and Architecture

The code in the `:shipping` module is holds the code that will be deployed into a new backend service.
The application code is currently ongoing migration from the `:backend` (monolith) service, and shares
a database with the monolith service.

Note: In this document 'orders' service is used interchangeably with 'monolith'.

## Overview

### Shipping Service Heuristics

The guiding heuristics to inform the implementation decisions of what will live in the shipment
service are as follows:

- All calls to external shipping integrations will flow through the shipping service
- All webhooks or alerts from external shipping integrations will flow through the shipping service
- The shipping service will be the only service that must differentiate between shipment carriers and
  providers
- Persistence
  - The shipment service will be the primary data source for creation and updates of shipment
    entities
  - The shipment service will persist a minimum subset of user address data (reference data,
    required fields for external shipment vendor calls)
    - Rationale: Shipments will not serve as the source of truth for address data, as that would
      introduce tight coupling between shipments and many other core flows, which is not appropriate
      for this service as it widens the scope of core user journeys that the service impacts.
    - Because addresses required by the shipment service may be added shortly before shipment or
      shipment estimation (add a new address before checkout or fulfillment), the shipment service
      should expect to need to fall back and fetch address data if it has not been replicated yet.
  - The shipment service will not persist brand order data or own data transitions for order data
    - Rationale: Having the shipment service declare what updates should occur to brand orders
      introduces tight coupling between services where it is not required. The shipments service can
      emit events regarding what happened to the shipment and backend-monolith can determine
      appropriate state transitions on brand orders in response.

The shipment service will be responsible for the following product functionality:

- Shipment purchase
- Shipment persistence
- Shipment tracking updates
- Insurance updates
- Shipping cost estimates

Notable responsibilities that will **not** be in scope:

- Association between brand order and shipments
- Tariff code overrides/validation
- Associating products to tariff codes
- Tax item persistence
- Order item persistence
- **Address validation** — The shipment service may be part of address validation when the calls
  require EasyPost, or when there are unique validation requirements regarding shipment purchase.
- **Shipping origin** — This is a wrapper with extra data around addresses. Benefits of moving this
  to the new service without moving address data over aren't clear.

## Data Access

During code migration, the shipping service will be allowed to read from and write to a subset of
the monolith database tables. Shipping service code can only interact with entities for the tables
below:

### Read-only tables

- shipment_items
- brands
- brand_orders
- order_items
- retailers
- return_orders
- addresses

### Read/write tables

- shipments
- ship_with_faire_margin_discounts
- brand_milestones
- brand_shipping_preferences
- auto_reimbursement_profiles
- shipments
- shipment_document_batches
- shipment_documents
- shipment_insurances
- shipment_insurance_purchase_attempts
- shipment_trackers
- task_runs
- third_party_billing_account_numbers
- third_party_billing_profiles
- job_tickets
- shipments_to_easy_post_shipments
- shipment_tracker_associations
- easy_post_shipments

## Persistence Updates/Migrations

### `DbAddress` (replicated)

`DbAddress` will remain in the monolith without being replicated initially. Address data will be
passed in the request data or fetched via RPC.

- Once `DbAddress` is replicated to the shipments service, the shipping service should use
  replicated data where possible but fall back to the monolith for an address if the relevant
  address (referenced by token in requests) is not available.
- Because shipping addresses are often added shortly before they are used (eg add an address then
  estimate shipping), this pattern will proactively address replication lag concerns.

### `DbShipment` (migrate)

Stores shipment data.

**Migration**: Move to shipment service, do not replicate to other services.

**Referenced entities:**

- `DbAddress`: See above
- `DbSampleRequest`: Many to one
  - Persists sample requests, association indicates the shipment is part of a sample request
  - **Migration**: Maintain `DbSampleRequest` in the monolith. Persist `Token<SampleRequest>` on
    `DbShipment`, which can be used by the monolith to fetch shipments for a sample request.
- `DbMakerBuybackReturn`: Many to one
  - Persists the buyback return that the shipment is associated with
  - **Migration**: Maintain `DbMakerBuybackReturn` in the monolith. Persist
    `Token<MakerBuybackReturn>` on `DbShipment`
- `DbReturnOrder`: One to one
  - Persists the return order that the shipment is associated with
  - **Migration**: Maintain `DbReturnOrder` in the monolith. Persist `Token<ReturnOrder>` on
    `DbShipment`
- `DbEasyPostShipment`: One to one
  - **Owned by** the shipping service (`:shipping`). Orders keeps a read-only replica
    (`DbConcreteOrderEasyPostShipment`) that the monolith `DbShipment` joins onto.
- `DbPhysicalMeasurements`: One to one
  - **Migration**: Move to shipment service (see below)
- `DbShipmentInsurance`: One to one
  - **Owned by** the shipping service (`:shipping`). Orders keeps a read-only replica of cost fields.
- `DbShipmentTracker`: One to many
  - **Migration**: Move to shipment service (see below)
- `DbScheduledPickupShipment`: One to one
  - **Migration**: Move to shipment service (see below)

### `DbShipmentItem`

Connects brand order to `DbShipment`.

**Migration**: Owned by orders service.

**Referenced entities:**

- `DbShipment`: See above, migrated to shipment service
- `DbBrandOrder`: Many to one
  - Persists brand order data
  - **Migration**: Maintain `DbBrandOrder` in the monolith. Persist `Token<BrandOrder>` on
    `DbShipmentItem`
- `DbPurchaseOrder`: One to one
  - Persists brand order data
  - **Migration**: Maintain `DbPurchaseOrder` in the monolith. Persist `Token<PurchaseOrder>` on
    `DbShipmentItem`
- `DbMakerBuybackReturn`: One to one
  - Persists brand order data
  - **Migration**: Maintain `DbMakerBuybackReturn` in the monolith. Persist
    `Token<MakerBuybackReturn>` on `DbShipmentItem`

### `DbEasyPostShipment`

Stores EasyPost-specific information related to a single shipment.

**Owned by** the shipping service (`:shipping`). Do not replicate a writable copy to other services;
orders maps a read-only replica (`DbConcreteOrderEasyPostShipment`) of the parcel, customs, forms,
account and order id fields.

### `DbEasyPostEndShipper`

Associates a brand with an end shipper in EasyPost, required for shipment purchase.

**Owned by** the shipping service (`:shipping`). Do not replicate to other services.

### `DbShipmentInsurance`

Records shipment insurance status, including the cost of the shipment insurance.

**Owned by** the shipping service (`:shipping`). Do not replicate a writable copy to other services;
orders maps a read-only replica of cost fields.

**Referenced entities:**

- `DbShippingShipment`: One to one

### `DbShipmentInsurancePurchaseAttempt`

Records an instance where we attempted to purchase insurance for a given shipment and the status of
that attempt.

**Owned by** the shipping service (`:shipping`). Do not replicate a writable copy to other services;
orders maps a read-only replica of attempt status.

**Referenced entities:**

- `DbShippingShipment`: One to one

### `DbShipmentTracker` (migrate)

Records tracking data for a shipment, including tracking code and provider. Used for attempting to
fetch the status of an existing shipment.

**Migration**: Move to shipment service, do not replicate to other services.

**Referenced entities:**

- `DbShipment`: Many to one — See above

### `DbPhysicalMeasurements` (migrate)

Stores physical dimensions for packages.

**Migration**: Create a new table inheriting from `DbProductOptionPhysicalMeasurements`, similar to
`DbCatalogPhysicalMeasurements`. Migrate the join table `DbShipmentPhysicalMeasurements`.

### `DbScheduledPickup` (migrate)

Records data related to a scheduled pickup either for delivery or returns.

**Migration**: Move to shipment service, do not replicate to other services.

**Referenced entities:**

- `DbAddress`: Many to one
  - Associates the pickup address
  - **Migration**: Maintain `DbAddress` in the monolith. Persist `Token<Address>` on
    `DbScheduledPickup`
- `DbShipment`: Many to one — See above
- `DbRetailer`: Many to one
  - **Migration**: Maintain `DbRetailer` in the monolith. Persist `Token<Retailer>` on
    `DbScheduledPickup`

### `DbScheduledPickupShipment` (migrate)

Records pickup-specific information related to a shipment with a scheduled pickup.

**Referenced entities:**

- `DbShipment`: Many to one — See above
- `DbScheduledPickup`: Many to one — See above

### `DbShipmentDocumentUpload` (migrate)

Records the data related to a customer uploading a set of documents for a specific shipment.

**Migration**: Move to shipment service, do not replicate to other services.

**Referenced entities:**

- `DbShipment`: Many to one — See above
- `DbShipmentDocument`: Many to one
  - **Migration**: Migrate `DbShipmentDocument` entities

### `DbShipmentDocumentBatch` (migrate)

Records the data related to a customer uploading a batch of documents for a brand order.

**Migration**: Move to shipment service, do not replicate to other services.

### `DbShipmentDocument` (migrate)

Records data for a single document uploaded by a customer related to a specific shipment.

**Migration**: Move to shipment service, do not replicate to other services.

**Referenced entities:**

- `DbShipmentDocumentBatch`: Many to one — See above
