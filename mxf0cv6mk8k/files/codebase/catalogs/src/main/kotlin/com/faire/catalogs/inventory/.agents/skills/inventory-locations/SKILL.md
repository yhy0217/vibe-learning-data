---
name: inventory-locations
description: >-
  Behavior guide for catalogs inventory locations (`inventory_locations`): the unmapped BRAND location created on
  first brand replication, keeping the BRAND location mapped onto the brand's default shipping origin, the
  `brand_shipping_origins` replica, the FAIRE location for Fulfilled by Faire multi-location brands, and reading a
  brand's locations. Use when changing InventoryLocationService, CatalogBrandEventConsumer's location creation,
  CatalogsBrandShippingOriginEventConsumer, SyncInventoryLocationsToDefaultShippingOriginJobHandler,
  FaireManagedInventoryLocationCreator, InternalFindOrCreateFaireInventoryLocation, InternalGetInventoryLocations,
  DbInventoryLocation, or DbCatalogsBrandShippingOrigin.
metadata:
  product_area: INVENTORY
  spec_kind: feature-guide
paths:
  - "catalogs/src/main/kotlin/com/faire/catalogs/inventory/service/InventoryLocationService.kt"
  - "catalogs/src/main/kotlin/com/faire/catalogs/inventory/events/CatalogsBrandShippingOriginEventConsumer.kt"
  - "catalogs/src/main/kotlin/com/faire/catalogs/inventory/SyncInventoryLocationsToDefaultShippingOriginJobHandler.kt"
  - "catalogs/src/main/kotlin/com/faire/catalogs/inventory/service/FaireManagedInventoryLocationCreator.kt"
  - "catalogs/src/main/kotlin/com/faire/catalogs/inventory/service/RealInventoryLocationReader.kt"
  - "catalogs/src/main/kotlin/com/faire/catalogs/inventory/endpoint/InternalFindOrCreateFaireInventoryLocationAction.kt"
  - "catalogs/src/main/kotlin/com/faire/catalogs/inventory/endpoint/InternalGetInventoryLocationsAction.kt"
  - "catalogs/src/main/kotlin/com/faire/catalogs/inventory/persistence/entities/DbCatalogsBrandShippingOrigin.kt"
  - "catalogs/src/main/kotlin/com/faire/catalogs/inventory/persistence/entities/DbInventoryLocation.kt"
  - "catalogs/catalogs-products/catalogs-products-persistence/src/main/kotlin/com/faire/catalogs/persistence/replicated/events/CatalogBrandEventConsumer.kt"
---

# Inventory locations

## Feature summary

Catalogs stores a brand's inventory against inventory locations. A location is managed either by the brand
(`BRAND`, the brand's own stock) or by Faire (`FAIRE`, the warehouse stock of a Fulfilled by Faire brand). Each
location points at one of the brand's shipping origins, except the first BRAND location, which exists before the
brand has any origin.

## Location rules

- Every brand MUST always have exactly one BRAND location.
- A brand MUST have zero or one FAIRE location. It gets one when it enrolls in Fulfilled by Faire with multi-location
  inventory on, and keeps it after off-boarding because locations are never deleted.

The database enforces neither rule; the creation rules in [product requirements](references/product-requirements.md)
keep both true.

## Scope and boundaries

In scope: creating the unmapped BRAND location, keeping the BRAND location on the brand's default shipping origin,
the catalogs replica of shipping origins, creating the FAIRE location, and reading a brand's locations.

Out of scope:

- Inventory amounts per location, and which location an inventory read or write uses. The inventory service
  decides that, not this feature.
- Moving an FbF brand's products and open orders onto the FAIRE location. The monolith's
  `MoveFulfilledByFaireBrandToMultiLocationJobHandler` does that; it only calls this feature's find-or-create RPC.
- Shipping origin names, addresses, and deletion rules, which the shipping service owns.

## Terminology

- **BRAND location / FAIRE location:** a location whose `managedBy` is `BRAND` or `FAIRE`.
- **Unmapped location:** a location with no shipping origin.
- **Live default:** the replicated shipping origin that is not deleted and is the brand's default for a given
  `managedBy`, newest `sourceCreatedAt` first.

## References

- [Product requirements](references/product-requirements.md): the rules for creating, remapping, replicating, and
  reading locations, failure behaviour, and invariants.
- [Technical details](references/technical-details.md): where to work, data, settings, pitfalls, and how to test.
