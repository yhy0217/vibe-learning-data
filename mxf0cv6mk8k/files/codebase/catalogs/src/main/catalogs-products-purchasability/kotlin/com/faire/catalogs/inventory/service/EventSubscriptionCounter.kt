package com.faire.catalogs.inventory.service

import com.faire.catalogs.persistence.queries.EventSubscriptionQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.EventSubscriptionType
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Used to fetch information on event subscriptions by product option tokens.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class EventSubscriptionCounter @Inject internal constructor(
    private val transactor: Transactor,
) {
    fun getBackInStockCounts(productOptionTokens: List<Token<PRODUCT_OPTION>>): Map<Token<PRODUCT_OPTION>, Long> {
        return transactor.callPrimaryReadOnly { session ->
            EventSubscriptionQueries.incompleteSubscriptionCountByProductOptionTokens(
                session = session,
                eventType = EventSubscriptionType.BACK_IN_STOCK,
                productOptionTokens = productOptionTokens,
            )
        }
    }
}
