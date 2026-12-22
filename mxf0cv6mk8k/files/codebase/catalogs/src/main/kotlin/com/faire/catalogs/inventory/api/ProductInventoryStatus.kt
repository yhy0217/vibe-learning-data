package com.faire.catalogs.inventory.api

/**
 * Per-product inventory signal status (rollup from option-level statuses).
 * Written by the signal computation service via
 * [com.faire.catalogs.persistence.entities.DbCatalogProductInventorySignals.inventoryStatus].
 */
enum class ProductInventoryStatus {
    UNKNOWN,
    IN_STOCK,
    LOW_STOCK,
    OUT_OF_STOCK,
}
