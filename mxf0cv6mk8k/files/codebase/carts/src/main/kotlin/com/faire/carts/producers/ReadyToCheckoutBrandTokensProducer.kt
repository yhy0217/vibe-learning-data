package com.faire.carts.producers

import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason
import com.faire.carts.producers.qualifiers.CheckoutableBrandCarts
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCart
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class ReadyToCheckoutBrandTokens(val brandTokens: Set<Token<BRAND>>)

@Singleton
@TagProductArea(ProductArea.CART)
internal class ReadyToCheckoutBrandTokensProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        @CheckoutableBrandCarts brandCarts: List<BrandCart>,
        checkoutBlockedReasonByBrandCartToken: Map<Token<BRAND_CART>, CheckoutBlockedReason>,
    ): ReadyToCheckoutBrandTokens {
        val readyBrandTokens = ReadyToCheckoutBrandCartsFilter.filterReadyToCheckout(
            brandCarts = brandCarts.filter { it.state == BrandCart.State.ACTIVE },
            checkoutBlockedReasonByBrandCartToken = checkoutBlockedReasonByBrandCartToken,
        ).mapToSet { it.brandToken!!.toToken<BRAND>() }
        return ReadyToCheckoutBrandTokens(readyBrandTokens)
    }
}
