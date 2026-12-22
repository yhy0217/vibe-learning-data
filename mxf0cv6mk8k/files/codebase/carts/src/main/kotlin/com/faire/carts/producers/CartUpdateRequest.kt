package com.faire.carts.producers

import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.proto.carts.UpdateCartRequestV2.BrandCartForUpdate
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate

internal data class CartUpdateRequest(
    val cartToken: Token<CART>,
    val cartItemsForUpdate: List<CartItemForUpdate>,
    val brandCartsForUpdate: List<BrandCartForUpdate>,
    val requestedShipDates: Map<String, Long>,
    val isForBrandInvoice: Boolean,
)
