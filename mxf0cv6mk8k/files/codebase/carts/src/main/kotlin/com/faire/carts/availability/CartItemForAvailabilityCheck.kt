package com.faire.carts.availability

import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.proto.data.CartItem

/**
 * Minimum input needed to evaluate runtime availability for a cart item. A prepack size carries the
 * [prepackToken] it belongs to, so the pack is judged as a whole and every size shares its verdict.
 * Both producer-graph callers (by adapting CartItemV2) and direct-DB callers populate this type,
 * giving the availability graph a single shape to reason about.
 */
internal data class CartItemForAvailabilityCheck(
    val cartItemToken: Token<CART_ITEM>,
    val productToken: Token<PRODUCT>,
    val productOptionToken: Token<PRODUCT_OPTION>,
    val prepackToken: Token<PREPACK>?,
)

/**
 * Maps a loaded cart item to the input of the availability check. A loaded cart item always has the cart item,
 * product and option tokens that the mapping requires. Every path that checks [CartItem]s shares this mapping, so
 * that the cart page and the other surfaces agree on which items are unavailable.
 */
internal fun CartItem.toAvailabilityCheck(): CartItemForAvailabilityCheck {
    return CartItemForAvailabilityCheck(
        cartItemToken = token!!.toToken(),
        productToken = productToken!!.toToken(),
        productOptionToken = productOptionToken!!.toToken(),
        prepackToken = productCollectionToken?.toToken(),
    )
}
