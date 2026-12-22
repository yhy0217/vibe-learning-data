package com.faire.carts.validators

import com.faire.proto.data.CartItemIssue

internal interface CartItemValidator {
    /**
     * Whether this validator matches this cart item, i.e. it means the cart item is invalid/stale.
     */
    fun match(cartItem: CartItemForValidation, retailer: RetailerForValidation?): Boolean

    /**
     * Creates an issue that represents this validation rule.
     */
    fun createIssue(cartItem: CartItemForValidation, retailer: RetailerForValidation?): CartItemIssue
}
