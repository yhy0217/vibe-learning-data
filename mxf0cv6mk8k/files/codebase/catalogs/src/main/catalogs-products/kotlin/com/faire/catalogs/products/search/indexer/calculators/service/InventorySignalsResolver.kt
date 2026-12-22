package com.faire.catalogs.products.search.indexer.calculators.service

import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT

/**
 * Maps the raw `product_inventory_signals` row fields to [InventorySignalsUpdateProduct].
 *
 * `inventoryStatus` is `null` when there is no signal row, or the row holds `UNKNOWN` (the
 * persistence default before the signal pipeline computes a real value).
 */
internal object InventorySignalsResolver {
    fun resolve(
        productToken: Token<PRODUCT>,
        inventoryStatus: ProductInventoryStatus?,
        isSellingFast: Boolean?,
    ): InventorySignalsUpdateProduct = InventorySignalsUpdateProduct(
        token = productToken.id,
        inventoryStatus = inventoryStatus?.takeUnless { it == ProductInventoryStatus.UNKNOWN },
        isSellingFast = isSellingFast ?: false,
    )
}
