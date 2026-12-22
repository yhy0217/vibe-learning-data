package com.faire.carts.validators

import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.proto.data.CartItemIssue

internal interface CartItemsBulkValidator {
    /**
     * Validate the list of provided cart items, and create a CartItemIssue that represents this validation rule for each
     * item failing validation.
     */
    fun validateAndCreateIssues(
        cartItemsToValidate: Collection<CartItemForValidation>,
        // TODO(quinn): Clean this up to just always send all cart items. The superset contains all items in the brand cart, whereas
        //  the validation set only contains specific cart items being processed (e.g. updated)
        cartItemSuperset: Set<CartItemForValidation>,
        retailer: CartRetailer,
    ): Map<Token<CART_ITEM>, CartItemIssue>
}
