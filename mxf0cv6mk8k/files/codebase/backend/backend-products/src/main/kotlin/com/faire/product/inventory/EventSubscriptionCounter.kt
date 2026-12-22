// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.inventory

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.EventSubscriptionQueries
import com.faire.persistence.Transactor
import com.faire.proto.data.EventSubscriptionType
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Used to fetch information on event subscriptions by product option tokens.
 */
@Singleton
@TagProductArea(ProductArea.INVENTORY)
class EventSubscriptionCounter @Inject internal constructor(
    private val transactor: Transactor,
) {
    fun getBackInStockCounts(productOptionTokens: List<Token<PRODUCT_OPTION>>): Map<Token<PRODUCT_OPTION>, Long> {
        return transactor.callReplicaReadOnly { session ->
            EventSubscriptionQueries.incompleteSubscriptionCountByProductOptionTokens(
                session = session,
                eventType = EventSubscriptionType.BACK_IN_STOCK,
                productOptionTokens = productOptionTokens,
            )
        }
    }
}
