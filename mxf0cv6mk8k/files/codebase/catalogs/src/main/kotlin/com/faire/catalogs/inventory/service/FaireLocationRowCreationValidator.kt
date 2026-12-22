package com.faire.catalogs.inventory.service

import com.faire.api.ApiException
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationAvailableInventoryUnitQueries
import com.faire.common.Token
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.persistence.ReadSession
import com.faire.products.inventory.InventoryQuantity

internal object FaireLocationRowCreationValidator {
    fun requireOnHandCreatedFirst(
        session: ReadSession,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
        onHandResetsByProductOptionToken: Map<Token<PRODUCT_OPTION>, InventoryQuantity> = mapOf(),
    ) {
        if (inventoryLocationToken == null || productOptionTokens.isEmpty()) {
            return
        }
        val location = InventoryLocationQueries.findByTokenOrNull(session, inventoryLocationToken)
        if (location?.managedBy != InventoryLocationManagedBy.FAIRE) {
            return
        }
        val existingOptionTokens = ProductOptionLocationAvailableInventoryUnitQueries
            .findByProductOptionTokensAndInventoryLocationToken(
                session = session,
                productOptionTokens = productOptionTokens,
                inventoryLocationToken = inventoryLocationToken,
            )
            .mapToSet { it.productOptionToken }
        val rejectedOptionTokens = (productOptionTokens - existingOptionTokens).filter {
            onHandResetsByProductOptionToken[it] !is InventoryQuantity.Quantity
        }
        if (rejectedOptionTokens.isNotEmpty()) {
            throw ApiException.preconditionFailed(
                "Inventory location ${inventoryLocationToken.id} is managed by Faire and has no inventory for " +
                    "options ${rejectedOptionTokens.map { it.id }}. Only an on-hand reset to a quantity can add them.",
            )
        }
    }
}
