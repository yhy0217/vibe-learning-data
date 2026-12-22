package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.pdp.producers.suggested_orders.ProductOrderHistory.PreviousOrder
import com.faire.pdp.producers.suggested_orders.ProductOrderHistory.PreviousOrderItem
import org.joda.time.DateTime

private const val ORDER_HISTORY_FETCH_MULTIPLIER = 2

/**
 * Groups a retailer's recent brand-order line items for one product into the shared
 * [ProductOrderHistory] contract, newest brand order first ([groupBy] preserves the input order).
 * Shared between the monolith and Layout `ProductOrderHistoryProducer`s, whose query-result row types
 * differ but carry the same fields.
 */
object ProductOrderHistoryResolver {
    fun maxBrandOrdersToFetch(suggestedOrdersCap: Int): Int = suggestedOrdersCap * ORDER_HISTORY_FETCH_MULTIPLIER

    fun <T> toProductOrderHistory(
        orderItems: List<T>,
        brandOrderToken: (T) -> Token<BRAND_ORDER>,
        brandOrderCreatedAt: (T) -> DateTime,
        productOptionToken: (T) -> Token<PRODUCT_OPTION>,
        quantity: (T) -> Long,
        productCollectionToken: (T) -> Token<PREPACK>?,
    ): ProductOrderHistory {
        return ProductOrderHistory(
            orders = orderItems.groupBy(brandOrderToken).map { (token, itemsInOrder) ->
                PreviousOrder(
                    brandOrderToken = token,
                    orderedAt = brandOrderCreatedAt(itemsInOrder.first()),
                    items = itemsInOrder.map { item ->
                        PreviousOrderItem(
                            productOptionToken = productOptionToken(item),
                            quantity = quantity(item),
                            prepackToken = productCollectionToken(item),
                        )
                    },
                )
            },
        )
    }
}
