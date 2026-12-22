package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.event.Event
import com.faire.core.event.EventStreamName

@EventStreamName("refresh-cart-tax-details")
data class RefreshCartTaxDetailsEvent(
    val cartToken: Token<CART>,
    @Deprecated("This field will be ignored by the consumer soon, tax details are now calculated at brand cart level")
    val modifiedCartItemTokens: Set<Token<CART_ITEM>>,
    val brandToken: Token<TokenType.BRAND>,
) : Event {
    override fun shardingKey(): String {
        return "${cartToken.id}:${brandToken.id}"
    }
}
