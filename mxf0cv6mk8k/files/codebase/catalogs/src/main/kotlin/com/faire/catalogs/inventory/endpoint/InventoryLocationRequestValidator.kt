package com.faire.catalogs.inventory.endpoint

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.common.Token
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.Transactor
import com.faire.product.OwningBrandCache
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class InventoryLocationRequestValidator @Inject constructor(
    private val transactor: Transactor,
    private val owningBrandCache: OwningBrandCache,
) {
    fun requireLocationBelongsToProductBrand(
        productToken: Token<PRODUCT>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ) {
        val brandToken = owningBrandCache.getOwningBrand(productToken)
        val locationBrandToken = transactor.callPrimaryReadOnly { session ->
            InventoryLocationQueries.findByTokenOrNull(session, inventoryLocationToken)?.brandToken
        }
        if (locationBrandToken != brandToken) {
            throw notFound(
                entityToken = inventoryLocationToken,
                message = "Inventory location ${inventoryLocationToken.id} not found for brand ${brandToken.id}",
            )
        }
    }
}
