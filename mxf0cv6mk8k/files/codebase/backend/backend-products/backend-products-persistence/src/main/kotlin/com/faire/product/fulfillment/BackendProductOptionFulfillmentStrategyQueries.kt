// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.fulfillment

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy

object BackendProductOptionFulfillmentStrategyQueries :
    EntityQueries<DbBackendProductOptionFulfillmentStrategy>(DbBackendProductOptionFulfillmentStrategy::class.java) {

    fun findByProductOptionTokens(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): List<DbBackendProductOptionFulfillmentStrategy> {
        if (productOptionTokens.isEmpty()) return listOf()
        return session.createYawnCriteria(DbBackendProductOptionFulfillmentStrategyTable) { fulfillmentStrategy ->
            addIn(fulfillmentStrategy.productOptionToken, productOptionTokens)
        }.list()
    }

    fun findStrategyByOptionTokens(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, ProductOptionFulfillmentStrategy> {
        return findByProductOptionTokens(session, productOptionTokens)
            .associate { it.productOptionToken to it.fulfillmentStrategy }
    }
}
