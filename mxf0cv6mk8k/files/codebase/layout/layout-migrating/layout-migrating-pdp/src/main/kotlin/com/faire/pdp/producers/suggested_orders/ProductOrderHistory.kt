package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import org.joda.time.DateTime

/**
 * A retailer's previous orders of a single product, ordered newest first, with canceled orders and
 * items already excluded by the data producer that loaded them.
 */
data class ProductOrderHistory(
    val orders: List<PreviousOrder>,
) {
    data class PreviousOrder(
        val brandOrderToken: Token<BRAND_ORDER>,
        val orderedAt: DateTime,
        val items: List<PreviousOrderItem>,
    )

    /** Items sharing a non-null [prepackToken] were ordered together as one prepack. */
    data class PreviousOrderItem(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val quantity: Long,
        val prepackToken: Token<PREPACK>?,
    )
}
