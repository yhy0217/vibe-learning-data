package com.faire.carts.actions

import com.faire.api.requireRequest
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.proto.carts.BatchUpdateCartItemSelectedRequest

private const val MAX_CART_ITEMS_PER_REQUEST = 50

internal object BatchUpdateCartItemSelectedRequestValidator {
    fun validateAndGetSelectedByCartItemToken(
        request: BatchUpdateCartItemSelectedRequest,
    ): Map<Token<CART_ITEM>, Boolean> {
        val selectedByCartItemToken = request.selectedByCartItemToken
        requireRequest(selectedByCartItemToken.isNotEmpty()) { "selectedByCartItemToken must not be empty" }
        requireRequest(selectedByCartItemToken.size <= MAX_CART_ITEMS_PER_REQUEST) {
            "selectedByCartItemToken must not contain more than $MAX_CART_ITEMS_PER_REQUEST cart items"
        }

        return selectedByCartItemToken.mapKeys { (cartItemToken, _) -> cartItemToken.toToken<CART_ITEM>() }
    }
}
