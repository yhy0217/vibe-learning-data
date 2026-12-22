package com.faire.shipping.fulfillment.service

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.catalogs.proto.UpdateProductOptionFulfillmentStrategiesRequest
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryIdempotenceTokenComputer
import com.faire.shipping.fulfillment.service.FulfillmentInventorySyncDecisionResolver.SyncDecision
import jakarta.inject.Inject
import jakarta.inject.Singleton

/** Applies the warehouse inventory sync's [SyncDecision]s for one product. */
@Singleton
internal class FulfillmentSyncDecisionWriter @Inject constructor(
    private val catalogsServiceClient: CatalogsServiceClient,
    private val inventoryServiceClient: InventoryServiceClient,
) {
    fun write(
        productToken: Token<PRODUCT>,
        decisionByOptionToken: List<Pair<Token<PRODUCT_OPTION>, SyncDecision>>,
        inventoryIdempotenceTokenComputer: InventoryIdempotenceTokenComputer,
        operation: FulfillmentInventorySyncOperation,
    ) {
        if (decisionByOptionToken.isEmpty()) {
            return
        }

        val quantityWritesByLocationToken = decisionByOptionToken.groupBy(
            keySelector = { (_, decision) -> decision.inventoryLocationToken },
            valueTransform = { (optionToken, decision) ->
                InventoryServiceClient.OptionQuantity(
                    productOptionToken = optionToken,
                    onHandQuantity = decision.onHandQuantity,
                    committedQuantity = null,
                )
            },
        )
        for ((locationToken, quantities) in quantityWritesByLocationToken) {
            val idempotenceToken = inventoryIdempotenceTokenComputer.computeIdempotenceToken(
                operation = operation.id,
                productToken = productToken,
                inventoryLocationToken = locationToken,
            )
            inventoryServiceClient.resetInventoryUnits(
                idempotenceToken = idempotenceToken,
                productToken = productToken,
                inventoryLocationToken = locationToken,
                quantities = quantities,
                changeSource = ProductCreationSource.FULFILLED_BY_FAIRE_SOURCE,
            )
        }

        // Change strategy after inventory so that handing an option back to the brand is retry-safe.
        // If the strategy write fails here, the inventory is untracked and remains on FULFILLED_BY_FAIRE,
        // so the next sync will pick it up as needing to be swapped anyway, and retries the whole transition.
        catalogsServiceClient.updateProductOptionFulfillmentStrategies(
            UpdateProductOptionFulfillmentStrategiesRequest(
                updates = decisionByOptionToken.map { (optionToken, decision) ->
                    UpdateProductOptionFulfillmentStrategiesRequest.ProductOptionFulfillmentStrategyUpdate(
                        productOptionToken = optionToken.id,
                        fulfillmentStrategy = decision.fulfillmentStrategy,
                    )
                },
            ),
        )
    }
}
