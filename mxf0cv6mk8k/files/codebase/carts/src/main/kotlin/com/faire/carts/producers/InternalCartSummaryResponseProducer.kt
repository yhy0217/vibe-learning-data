package com.faire.carts.producers

import com.faire.carts.InternalCartSummaryServiceApi
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason
import com.faire.carts.producers.qualifiers.CheckoutableBrandCarts
import com.faire.carts.producers.qualifiers.RequestedShipDates
import com.faire.carts.v2.BrandStats
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.InternalCartSummaryRequest
import com.faire.proto.carts.InternalCartSummaryResponse
import com.faire.proto.retailers.free_shipping.InsiderBrandBenefits
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class InternalCartSummaryResponseProducer @Inject constructor(
    private val internalCartSummaryServiceApi: InternalCartSummaryServiceApi,
) : Producer {
    @Produces
    fun produces(
        @CheckoutableBrandCarts brandCarts: List<BrandCart>,
        @RequestedShipDates requestedShipDatesByBrandToken: Map<String, Long>,
        insiderBenefitsByBrandToken: Map<Token<BRAND>, InsiderBrandBenefits>,
        checkoutBlockedReasonByBrandCartToken: Map<Token<BRAND_CART>, CheckoutBlockedReason>,
        brandStatsByBrandToken: Map<Token<BRAND>, BrandStats>,
    ): InternalCartSummaryResponse {
        val cartItems = ReadyToCheckoutBrandCartsFilter.filterReadyToCheckout(
            brandCarts,
            checkoutBlockedReasonByBrandCartToken,
        ).flatMap { brandCart ->
            brandStatsByBrandToken[brandCart.brandToken!!.toToken<BRAND>()]?.aboveMinimumItems(brandCart.items)
                ?: brandCart.items
        }

        val cartSummaryResponse = internalCartSummaryServiceApi.getCartSummary(
            request = InternalCartSummaryRequest(
                cartItems = cartItems,
                requestedShipDatesByBrandToken = requestedShipDatesByBrandToken,
                insiderBenefitsByBrandToken = insiderBenefitsByBrandToken.mapKeys { it.key.id },
            ),
        ).execute()

        if (!cartSummaryResponse.isSuccessful) return InternalCartSummaryResponse()

        return cartSummaryResponse.body() ?: InternalCartSummaryResponse()
    }
}
