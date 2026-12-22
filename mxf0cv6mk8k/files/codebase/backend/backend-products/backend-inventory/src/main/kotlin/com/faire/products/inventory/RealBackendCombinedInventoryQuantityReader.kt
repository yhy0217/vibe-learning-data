// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.product.inventory.ProductOptionInventoryUnitQueries
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher.InventoryInformation
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class RealBackendCombinedInventoryQuantityReader @Inject constructor() :
    BackendCombinedInventoryQuantityReader {
    override fun getCombinedAvailableInventoryInfoInSession(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, InventoryInformation> {
        if (productOptionTokens.isEmpty()) {
            return mapOf()
        }

        return ProductOptionInventoryUnitQueries
            .listFromProductOptionTokens(session, productOptionTokens)
            .associate { unit -> unit.token to InventoryInformation(unit.availableUnits, unit.updatedAt) }
    }
}
