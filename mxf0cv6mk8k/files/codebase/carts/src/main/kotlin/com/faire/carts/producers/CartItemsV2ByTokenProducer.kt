package com.faire.carts.producers

import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.CartItemV2
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartItemsV2ByTokenProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        cartItems: List<CartItemV2>,
    ): Map<Token<CART_ITEM>, CartItemV2> = cartItems.associateBy { it.token!!.toToken() }
}
