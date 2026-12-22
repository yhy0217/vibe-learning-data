package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.protos.ShippingWindow

/**
 * Data class for representing a cart item that is used for estimating shipping costs.
 */
data class CartItemForShippingCostEstimation(
    val token: Token<TokenType.CART_ITEM>,
    val brandToken: Token<TokenType.BRAND>,
    val cartToken: Token<TokenType.CART>,
    val product: Token<TokenType.PRODUCT>,
    val productOptionToken: Token<TokenType.PRODUCT_OPTION>,
    val quantity: Long,
    val shippingWindow: ShippingWindow?,
)
