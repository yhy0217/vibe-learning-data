package com.faire.carts.v2.cart_summary

import com.faire.carts.v2.CartSummaryResult
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.CartSummaryResponseV2
import com.faire.proto.data.Disclaimer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.CART)
@Singleton
class CartSummaryResultProducer @Inject internal constructor() : Producer {
    @Produces
    fun produce(
        cartToken: Token<CART>,
        cartSummary: CartSummaryResponseV2.CartSummary,
        disclaimer: Disclaimer?,
        brandCartSummaries: Map<String, CartSummaryResponseV2.BrandCartSummary>,
        brandCarts: List<BrandCart>,
    ): CartSummaryResult {
        return CartSummaryResult(
            cartToken = cartToken,
            cartSummary = cartSummary,
            disclaimer = disclaimer,
            brandCartSummaries = brandCartSummaries,
            cartItemsCount = brandCarts.sumOf { it.items.size },
            brandCartsCount = brandCarts.size,
        )
    }
}
