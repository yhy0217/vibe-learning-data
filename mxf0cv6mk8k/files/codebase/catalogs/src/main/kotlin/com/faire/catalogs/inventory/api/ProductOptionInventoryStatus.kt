package com.faire.catalogs.inventory.api

/**
 * Per-option inventory signal status. Written by the signal computation service
 * via [com.faire.catalogs.persistence.entities.DbCatalogProductOptionInventorySignals.inventoryStatus].
 *
 * Stored as VARCHAR via `@Enumerated(EnumType.STRING)` and never deserialized from a proto, so no
 * UNKNOWN sentinel is required. Cf. [com.faire.proto.product.ProductInventoryStatus] in
 * brand-product.proto, which is wire-facing and follows proto-3's required-zero convention.
 */
enum class ProductOptionInventoryStatus {
    IN_STOCK,
    LOW_STOCK,
    OUT_OF_STOCK,
}
