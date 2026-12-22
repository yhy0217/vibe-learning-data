package com.faire.carts.v2

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER

internal data class CheckoutCartResultAndLoggingData(
    val resultCartToken: Token<CART>,
    val newLeftBehindBrandCartTokens: List<Token<BRAND_CART>>,
    val checkedOutCartLoggingData: List<CheckedOutCartLoggingData>,
    val unorderedItemCountByBrandCart: Map<Token<BRAND_CART>, Int> = mapOf(),
) {
    data class CheckedOutCartLoggingData(
        val retailerToken: Token<RETAILER>?,
        val productToken: Token<PRODUCT>,
        val cartItemToken: Token<CART_ITEM>,
        val checkedOutAt: Long,
    )
}
