// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

import com.faire.common.Token
import com.faire.common.TokenCharGenerators
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductCreationSource

/**
 * Provides a simple interface for adjusting inventory counts in an asynchronous way.
 */
@TagProductArea(ProductArea.INVENTORY)
interface ProductInventoryAdjuster {

    /**
     * Adjust the committed units asynchronously. This method is idempotent based on [idempotenceToken].
     *
     * This is safe to use within transactions.
     *
     * @see [InventoryIdempotenceTokenComputer.computeIdempotenceToken]
     */
    fun adjustCommittedUnitsAsync(
        idempotenceToken: String = TokenCharGenerators.SECURE.generate(),
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        adjustments: Map<Token<PRODUCT_OPTION>, InventoryAdjustment.Adjustment>,
        changeSource: ProductCreationSource? = null,
        inventoryLocationToken: Token<INVENTORY_LOCATION>? = null,
    )

    /**
     * Adjust the on-hand _and_ committed units asynchronously. This method is idempotent based on [idempotenceToken].
     *
     * This is safe to use within transactions.
     *
     * @see [InventoryIdempotenceTokenComputer.computeIdempotenceToken]
     */
    fun adjustOnHandAndCommittedUnitsEquallyAsync(
        idempotenceToken: String = TokenCharGenerators.SECURE.generate(),
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        adjustments: Map<Token<PRODUCT_OPTION>, InventoryAdjustment.Adjustment>,
        changeSource: ProductCreationSource? = null,
        inventoryLocationToken: Token<INVENTORY_LOCATION>? = null,
    )

    /**
     * Adjust the on-hand asynchronously. This method is idempotent based on [idempotenceToken].
     *
     * This is safe to use within transactions.
     *
     * @see [InventoryIdempotenceTokenComputer.computeIdempotenceToken]
     */
    fun adjustOnHandUnitsAsync(
        idempotenceToken: String = TokenCharGenerators.SECURE.generate(),
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        adjustments: Map<Token<PRODUCT_OPTION>, InventoryAdjustment.Adjustment>,
        changeSource: ProductCreationSource? = null,
        inventoryLocationToken: Token<INVENTORY_LOCATION>? = null,
    )

    fun moveCommittedUnitsAsync(
        idempotenceToken: String = TokenCharGenerators.SECURE.generate(),
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        unitsByOptionToken: Map<Token<PRODUCT_OPTION>, Long>,
        fromInventoryLocationToken: Token<INVENTORY_LOCATION>,
        toInventoryLocationToken: Token<INVENTORY_LOCATION>,
        changeSource: ProductCreationSource? = null,
    )
}
