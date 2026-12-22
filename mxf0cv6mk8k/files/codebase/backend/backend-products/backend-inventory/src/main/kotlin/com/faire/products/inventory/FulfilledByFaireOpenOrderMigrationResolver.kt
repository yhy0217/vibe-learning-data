// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION

private const val IDEMPOTENCE_TOKEN_OPERATION = "FulfilledByFaireMultiLocationOpenOrderMigration"

internal object FulfilledByFaireOpenOrderMigrationResolver {
    data class OpenOrderItem(
        val productToken: Token<PRODUCT>,
        val productOptionToken: Token<PRODUCT_OPTION>,
        val quantity: Long,
    )

    fun committedUnitsByProduct(items: List<OpenOrderItem>): Map<Token<PRODUCT>, Map<Token<PRODUCT_OPTION>, Long>> {
        return items.groupBy { it.productToken }.mapValues { (_, productItems) ->
            productItems.groupingBy { it.productOptionToken }.fold(0L) { total, item -> total + item.quantity }
        }
    }

    fun committedMoveAdjustments(
        unitsByOptionToken: Map<Token<PRODUCT_OPTION>, Long>,
        fromLocationToken: Token<INVENTORY_LOCATION>,
        toLocationToken: Token<INVENTORY_LOCATION>,
    ): List<InventoryServiceClient.OptionAdjustment> {
        return unitsByOptionToken.flatMap { (optionToken, units) ->
            listOf(
                InventoryServiceClient.OptionAdjustment(
                    productOptionToken = optionToken,
                    onHandAdjustment = null,
                    committedAdjustment = InventoryAdjustment.Adjustment(units),
                    inventoryLocationToken = toLocationToken,
                ),
                InventoryServiceClient.OptionAdjustment(
                    productOptionToken = optionToken,
                    onHandAdjustment = null,
                    committedAdjustment = InventoryAdjustment.Adjustment(-units),
                    inventoryLocationToken = fromLocationToken,
                ),
            )
        }
    }

    fun idempotenceToken(
        brandOrderToken: Token<BRAND_ORDER>,
        productToken: Token<PRODUCT>,
        toLocationToken: Token<INVENTORY_LOCATION>,
    ): String {
        return listOf(
            IDEMPOTENCE_TOKEN_OPERATION,
            brandOrderToken.id,
            productToken.id,
            toLocationToken.id,
        ).joinToString("|")
    }
}
