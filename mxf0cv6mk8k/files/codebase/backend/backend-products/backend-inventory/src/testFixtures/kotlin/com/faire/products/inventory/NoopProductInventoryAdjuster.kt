package com.faire.products.inventory

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.product.ProductCreationSource

object NoopProductInventoryAdjuster : ProductInventoryAdjuster {
    override fun adjustCommittedUnitsAsync(
        idempotenceToken: String,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        adjustments: Map<Token<PRODUCT_OPTION>, InventoryAdjustment.Adjustment>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) = Unit

    override fun adjustOnHandAndCommittedUnitsEquallyAsync(
        idempotenceToken: String,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        adjustments: Map<Token<PRODUCT_OPTION>, InventoryAdjustment.Adjustment>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) = Unit

    override fun adjustOnHandUnitsAsync(
        idempotenceToken: String,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        adjustments: Map<Token<PRODUCT_OPTION>, InventoryAdjustment.Adjustment>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) = Unit

    override fun moveCommittedUnitsAsync(
        idempotenceToken: String,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        unitsByOptionToken: Map<Token<PRODUCT_OPTION>, Long>,
        fromInventoryLocationToken: Token<INVENTORY_LOCATION>,
        toInventoryLocationToken: Token<INVENTORY_LOCATION>,
        changeSource: ProductCreationSource?,
    ) = Unit
}
