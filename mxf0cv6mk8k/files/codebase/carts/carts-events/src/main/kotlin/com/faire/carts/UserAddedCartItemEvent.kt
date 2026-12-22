package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.event.Event
import com.faire.core.event.EventStreamName

@EventStreamName("user-added-cart-items")
data class UserAddedCartItemEvent(
    val retailerToken: Token<RETAILER>,
    val userToken: Token<USER>,
) : Event {
    override fun shardingKey(): String = userToken.id
}
