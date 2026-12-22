// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.inventory

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

private const val MAX_TOKENS_PER_QUERY = 1000

object ProductOptionInventoryUnitQueries : EntityWithTokenQueries<DbBackendProductOptionInventoryUnit, PRODUCT_OPTION>(
    DbBackendProductOptionInventoryUnit::class.java,
) {
    fun listFromProductOptionTokens(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): List<DbBackendProductOptionInventoryUnit> {
        return productOptionTokens.chunked(MAX_TOKENS_PER_QUERY).flatMap { tokens ->
            session.createYawnCriteria(DbBackendProductOptionInventoryUnitTable) { inventoryUnits ->
                addIn(inventoryUnits.token, tokens)
            }.list()
        }
    }
}
