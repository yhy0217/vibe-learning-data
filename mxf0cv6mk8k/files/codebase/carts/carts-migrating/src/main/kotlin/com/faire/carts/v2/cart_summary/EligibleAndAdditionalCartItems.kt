package com.faire.carts.v2.cart_summary

import com.faire.proto.data.CartItem

data class EligibleAndAdditionalCartItems(
    val eligibleCartItems: List<CartItem>,
    val additionalCartItems: List<CartItem>,
)
