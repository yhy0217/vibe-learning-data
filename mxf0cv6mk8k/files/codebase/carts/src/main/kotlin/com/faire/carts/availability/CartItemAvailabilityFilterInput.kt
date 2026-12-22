package com.faire.carts.availability

import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION

/**
 * Minimum cart-item shape the availability graph needs. Implemented by both the
 * projected row used in [CartItemAvailabilityQueries] and any caller's pass-1
 * projection that wants to feed the resolver without an extra DB round-trip.
 */
internal interface CartItemAvailabilityFilterInput {
    val cartItemToken: Token<CART_ITEM>
    val productOptionToken: Token<PRODUCT_OPTION>
    val productToken: Token<PRODUCT>
    val productCollectionToken: Token<PREPACK>?
}
