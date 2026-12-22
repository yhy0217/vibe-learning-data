package com.faire.carts.producers

import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.NotApplicable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.toToken
import com.faire.proto.carts.BrandCart

internal object ReadyToCheckoutBrandCartsFilter {
    fun filterReadyToCheckout(
        brandCarts: List<BrandCart>,
        checkoutBlockedReasonByBrandCartToken: Map<Token<BRAND_CART>, CheckoutBlockedReason>,
    ): List<BrandCart> {
        return brandCarts.filter {
            it.items.isNotEmpty() && checkoutBlockedReasonByBrandCartToken[it.token!!.toToken()] == NotApplicable
        }
    }
}
