package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE_MULTI_LOCATION

internal object FulfillmentInventorySyncDecisionResolver {

    // A null inventoryLocationToken is the brand's single BRAND location.
    internal data class SyncDecision(
        val fulfillmentStrategy: ProductOptionFulfillmentStrategy,
        val inventoryLocationToken: Token<INVENTORY_LOCATION>?,
        val onHandQuantity: InventoryQuantity,
    )

    /** Returns the writes for one product option, or null when the sync must leave the option untouched. */
    fun resolveSyncDecision(
        onHandQuantity: Long,
        allowSalesWhenOutOfStock: Boolean,
        currentStrategy: ProductOptionFulfillmentStrategy?,
        multiLocationContext: FulfillmentMultiLocationContext,
    ): SyncDecision? {
        if (currentStrategy != FULFILLED_BY_FAIRE_MULTI_LOCATION) {
            return resolveSyncDecisionForNonMultiLocation(
                onHandQuantity = onHandQuantity,
                allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
                currentStrategy = currentStrategy,
            )
        }
        val faireLocationToken = checkNotNull(multiLocationContext.faireInventoryLocationToken) {
            "Multi location option for ${multiLocationContext.brandToken} requires a FAIRE inventory location"
        }
        return SyncDecision(
            fulfillmentStrategy = currentStrategy,
            inventoryLocationToken = faireLocationToken,
            onHandQuantity = InventoryQuantity.Quantity.get(onHandQuantity.coerceAtLeast(0L)),
        )
    }

    private fun resolveSyncDecisionForNonMultiLocation(
        onHandQuantity: Long,
        allowSalesWhenOutOfStock: Boolean,
        currentStrategy: ProductOptionFulfillmentStrategy?,
    ): SyncDecision? {
        if (onHandQuantity > 0L) {
            return SyncDecision(
                fulfillmentStrategy = FULFILLED_BY_FAIRE,
                inventoryLocationToken = null,
                onHandQuantity = InventoryQuantity.Quantity.get(onHandQuantity),
            )
        }
        if (currentStrategy != FULFILLED_BY_FAIRE) {
            return null
        }
        val resetBrandOnHandQuantity = if (allowSalesWhenOutOfStock) {
            InventoryQuantity.Untracked
        } else {
            InventoryQuantity.Quantity.get(0L)
        }
        return SyncDecision(
            fulfillmentStrategy = FULFILLED_BY_BRAND,
            inventoryLocationToken = null,
            onHandQuantity = resetBrandOnHandQuantity,
        )
    }
}
