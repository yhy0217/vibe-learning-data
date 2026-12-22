package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.event.Event
import com.faire.core.event.EventStreamName

@EventStreamName("product-update-refresh-cart-tax-details")
data class ProductUpdateRefreshCartTaxDetailsEvent(
    val cartToken: Token<CART>,
    @Deprecated("This can be passed in as empty, we're going to stop using this field")
    val modifiedCartItemTokens: Set<Token<CART_ITEM>>,
    val brandToken: Token<TokenType.BRAND>,
) : Event {
    override fun shardingKey(): String {
        return "${cartToken.id}:${brandToken.id}"
    }
}
