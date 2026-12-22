# Product Option Inventory Architecture Analysis

## Overview

Inventory for product options in Faire is composed of three components:

- **On-Hand Units**: The total physical inventory a brand has "on the shelf"
- **Committed Units**: Inventory allocated to unfulfilled orders
- **Available Units**: The quantity available for purchase (`available = on-hand - committed`)

## 1. Service Ownership of Inventory Components

### Catalogs Service (Source of Truth)

**Location**: `catalogs/catalogs-inventory/`

The **Catalogs Service** is the primary owner and source of truth for inventory data of all three types.
Other services occasionally need to update inventory based on specific changes.
They do so by making RPC calls to catalogs service. Some services continue to serve user requests
for all 3 values, so they replicate all 3 tables.

| Component           | Owner                       | Database Entity                                                                                                                                                                                                           |
| ------------------- | --------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **On-Hand Units**   | Replicated from Catalogs    | [`DbBackendProductOptionLocationOnHandInventoryUnit`](../../backend/backend-products/backend-products-persistence/src/main/kotlin/com/faire/product/inventory/DbBackendProductOptionLocationOnHandInventoryUnit.kt)       |
| **Committed Units** | Replicated from Catalogs    | [`DbBackendProductOptionLocationCommittedInventoryUnit`](../../backend/backend-products/backend-products-persistence/src/main/kotlin/com/faire/product/inventory/DbBackendProductOptionLocationCommittedInventoryUnit.kt) |
| **Available Units** | Catalogs Service (computed) | [`DbCatalogsProductOptionAvailableInventoryUnit`](../catalogs-inventory/src/main/kotlin/com/faire/catalogs/inventory/DbCatalogsProductOptionAvailableInventoryUnit.kt)                                                    |

### Backend/Monolith Service (Replica)

**Location**: `backend/backend-products/backend-products-persistence/`

The **Backend Service** maintains replicated copies of inventory data:

| Component           | Source                   | Database Entity                                                                                                                                                                                                           |
| ------------------- | ------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **On-Hand Units**   | Replicated from Catalogs | [`DbBackendProductOptionLocationOnHandInventoryUnit`](../../backend/backend-products/backend-products-persistence/src/main/kotlin/com/faire/product/inventory/DbBackendProductOptionLocationOnHandInventoryUnit.kt)       |
| **Committed Units** | Replicated from Catalogs | [`DbBackendProductOptionLocationCommittedInventoryUnit`](../../backend/backend-products/backend-products-persistence/src/main/kotlin/com/faire/product/inventory/DbBackendProductOptionLocationCommittedInventoryUnit.kt) |
| **Available Units** | Computed locally         | [`DbBackendProductOptionInventoryUnit`](../../backend/backend-products/backend-products-persistence/src/main/kotlin/com/faire/product/inventory/DbBackendProductOptionInventoryUnit.kt)                                   |

### Orders Service (Committed Inventory Updates)

**Location**: `backend/backend-products/backend-inventory/`

The **Orders Service** is responsible for **adjusting committed inventory** based on order lifecycle events.
It does so by calling catalogs via RPC asynchronously after these triggers occur.

| Order Event             | Inventory Effect                                                     | Code                                                                                                                                                                                              |
| ----------------------- | -------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Order submitted**     | Committed increases                                                  | [`InventoryUpdatingOrderEventListener.onOrderSubmitted`](../../backend/backend-products/backend-inventory/src/main/kotlin/com/faire/products/inventory/InventoryUpdatingOrderEventListener.kt)    |
| **Order item canceled** | Committed decreases; on-hand also decreases if item is not restocked | [`InventoryUpdatingOrderEventListener.onOrderItemCanceled`](../../backend/backend-products/backend-inventory/src/main/kotlin/com/faire/products/inventory/InventoryUpdatingOrderEventListener.kt) |
| **Order edited**        | Committed adjusts up or down based on quantity change                | [`BrandOrderEditor`](../../backend/backend-orders/src/main/kotlin/com/faire/orders/brand_orders/BrandOrderEditor.kt)                                                                              |
| **Order fulfilled**     | On-hand and committed decrease equally                               | [`UpdateInventoryForBrandOrderItemsJobHandler`](../../backend/backend-orders/src/main/kotlin/com/faire/orders/brand_orders/fulfillment_state/UpdateInventoryForBrandOrderItemsJobHandler.kt)      |

```kotlin
// backend/backend-products/backend-inventory/src/main/kotlin/com/faire/products/inventory/InventoryUpdatingOrderEventListener.kt
class InventoryUpdatingOrderEventListener : OrderEventListener {
    // When order is submitted: increment committed units
    override fun onOrderSubmitted(session, dbOrder, context) {
        productInventoryAdjuster.adjustCommittedUnitsAsync(...)
    }

    // When order item is canceled: decrement committed units (or on-hand if fulfilled)
    override fun onOrderItemCanceled(session, dbOrderItem, doNotRestockItem) {
        productInventoryAdjuster.adjustCommittedUnitsAsync(...)
    }
}
```

---

## 2. Inventory Replication Across Services

### Event-Based Replication

Inventory changes are propagated via **Replication events**:

| Event                                                                                                                        | Stream Name                   | Source   | Description                           |
| ---------------------------------------------------------------------------------------------------------------------------- | ----------------------------- | -------- | ------------------------------------- |
| [`AvailableInventoryChangeEvent`](../src/main/kotlin/com/faire/catalogs/products/inventory/AvailableInventoryChangeEvent.kt) | `inventory-available-changes` | Catalogs | Computed available units for purchase |

### Consumer Services

Many services consume `AvailableInventoryChangeEvent`, including Carts, Search and Layout to maintain local
replicas in order to serve user traffic.

## 3. Database Representation of Inventory

### Catalogs Service Database Tables

#### `product_option_available_inventory_units`

```kotlin
// DbCatalogsProductOptionAvailableInventoryUnit
@Table(name = "product_option_available_inventory_units")
class DbCatalogsProductOptionAvailableInventoryUnit {
    var replicatedOnHandUnits: InventoryQuantity      // Rolled up from location on-hand rows
    var replicatedCommittedUnits: InventoryQuantity.Quantity  // Rolled up from location committed rows
    var availableUnits: InventoryQuantity  // Generated column: onHand - committed
}
```

Here, `availableUnits` is a database-generated column. The db driver does the computation when loading the entity.

We have three separate tables with duplicate values because of historical reasons when we planned for different services
to own different parts of the inventory data model. We have since settled on a model where catalogs service is the broker
for inventory, so the three tables are redundant, but remain due to the historical context.

---

## 4. Inventory Conflicts: Competing Writers

Multiple systems can write inventory for the same product option, which can lead to conflicts.

### Shopify Inventory Sync

When Shopify is enabled as the source of truth for a brand's inventory, Faire periodically pulls
Shopify's "Available" quantity and syncs it to Faire's **available** inventory through updates
to **on-hand**. Specifically, Faire back-computes `on-hand = shopify_available + committed` and
writes that to the on-hand table, so that `available = on-hand − committed` yields the Shopify value.

**Location**: `shop-integration/` → `catalogs/catalogs-inventory/`

Conflict scenario: if a brand edits inventory directly in Faire while Shopify sync is active,
the next Shopify pull will overwrite the Faire edit with Shopify's value.

### Fulfilled by Faire (FBF) and Other Automations

When a brand uses Fulfilled by Faire (warehouse fulfillment), additional automation surfaces may also
attempt to write inventory (e.g., ShipBob-driven updates, external API writes, Shopify sync).
These can conflict if more than one surface believes it owns on-hand for the same option.

**Location**: `backend/backend-orders/`

---

## Summary

| Aspect                    | Details                                                                  |
| ------------------------- | ------------------------------------------------------------------------ |
| **Source of Truth**       | Catalogs Service owns all three inventory components                     |
| **On-Hand Updates**       | Brands update via UI/API → Catalogs Service                              |
| **Committed Updates**     | Orders Service adjusts via `ProductInventoryAdjuster` → Catalogs Service |
| **Available Computation** | `available = on-hand - committed` (computed in DB)                       |
| **Replication**           | Via Replication events (`AvailableInventoryChangeEvent`)                 |
| **Consumers**             | Carts, Search, Layout, Backend (most store available units only)         |
