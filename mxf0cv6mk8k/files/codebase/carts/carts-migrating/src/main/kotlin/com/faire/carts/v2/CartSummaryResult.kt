package com.faire.carts.v2

import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.proto.carts.CartSummaryResponseV2
import com.faire.proto.data.Disclaimer

data class CartSummaryResult(
    val cartToken: Token<CART>,
    val cartSummary: CartSummaryResponseV2.CartSummary,
    val disclaimer: Disclaimer?,
    val brandCartSummaries: Map<String, CartSummaryResponseV2.BrandCartSummary>,
    val cartItemsCount: Int,
    val brandCartsCount: Int,
) {
    fun toCartSummaryResponseV2(): CartSummaryResponseV2 {
        return CartSummaryResponseV2(
            cartToken = cartToken.id,
            cartSummary = cartSummary,
            disclaimer = disclaimer,
            brandCartSummaries = brandCartSummaries,
        )
    }
}
