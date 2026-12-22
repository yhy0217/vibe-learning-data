package com.faire.carts.producers

import com.faire.proto.data.CartItemWithoutProductFields

internal object CartSummaryActiveCartItems {
    fun isActiveCartSummaryItem(cartItem: CartItemWithoutProductFields): Boolean =
        (cartItem.cartItem!!.quantity ?: 0L) > 0L && cartItem.cartItem!!.savedForLater != true
}
