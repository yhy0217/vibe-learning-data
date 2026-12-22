package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.core.event.Event
import com.faire.core.event.EventStreamName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

@TagProductArea(ProductArea.SHIPPING)
@EventStreamName("calculate-cart-shipping-estimates")
internal data class CalculateCartShippingEstimateEvent(
    val cartToken: Token<CART>,
    val brandToken: Token<BRAND>,
) : Event {
    override fun shardingKey(): String {
        return cartToken.id + brandToken.id
    }
}
