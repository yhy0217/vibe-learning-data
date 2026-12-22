package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.Event
import com.faire.core.event.EventStreamName

@EventStreamName("cart-brand-updates")
data class CartBrandUpdatesEvent(
    val cartToken: Token<CART>,
    val cartVersion: Long,
    val retailerToken: Token<RETAILER>,
    val brandUpdates: Map<Token<BRAND>, UpdateType>,
) : Event {
    override fun shardingKey(): String {
        return cartToken.id
    }

    enum class UpdateType {
        /** The brand previously didn't have any positive quantity items in the cart, but does now. */
        ADD,

        /** The brand previously had at least one positive quantity item in the cart, but doesn't now. */
        REMOVE,
    }
}
