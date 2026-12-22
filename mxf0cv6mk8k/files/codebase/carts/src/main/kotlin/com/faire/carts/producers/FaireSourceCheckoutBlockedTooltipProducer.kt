package com.faire.carts.producers

import com.faire.carts.BrandCartTooltipData
import com.faire.carts.FaireSourceCheckoutTooltipService
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason
import com.faire.carts.producers.qualifiers.IsInDoubleDashWindow
import com.faire.carts.producers.qualifiers.UserSessionCanPlaceOrder
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartBrand
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.toToken
import com.faire.core.money.sumOrZeroOf
import com.faire.core.session.CurrentUser
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.FaireSourceCheckoutTooltip
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
internal class FaireSourceCheckoutBlockedTooltipProducer @Inject constructor(
    private val faireSourceCheckoutTooltipService: FaireSourceCheckoutTooltipService,
) : Producer {

    /**
     * Because the Faire Source cart is a virtual combination of brand carts, a Faire Source cart can only be quick-checkout'd if
     * all contained carts are checkoutable.
     * The only exception is the minimum, because a different minimum applies to the Faire Source cart as a whole.
     */
    @Produces
    fun produces(
        brandCarts: List<BrandCart>,
        brandStats: Map<Token<BRAND>, BrandStats>,
        cartBrands: Map<Token<BRAND>, CartBrand>,
        checkoutBlockedReasonByBrandCartToken: Map<Token<BRAND_CART>, CheckoutBlockedReason>,
        @CurrentUser currencyUnit: CurrencyUnit,
        @UserSessionCanPlaceOrder sessionCanPlaceOrder: Boolean,
        reviewState: FaireSourceCartReviewState,
        @IsInDoubleDashWindow isInDoubleDashWindow: Boolean,
    ): FaireSourceCheckoutTooltip? {
        val brandCartData = brandCarts.map { brandCart ->
            val brandCartToken = brandCart.token!!.toToken<BRAND_CART>()
            val brandToken = brandCart.brandToken!!.toToken<BRAND>()
            val brand = cartBrands.getValue(brandToken)

            BrandCartTooltipData(
                brandName = brand.name,
                checkoutBlockedReason = checkoutBlockedReasonByBrandCartToken[brandCartToken],
            )
        }

        val faireSourceCartTotal = brandStats.values.map { it.itemTotal }.sumOrZeroOf(currencyUnit)

        return faireSourceCheckoutTooltipService.computeTooltip(
            brandCarts = brandCartData,
            faireSourceCartTotal = faireSourceCartTotal,
            currencyUnit = currencyUnit,
            sessionCanPlaceOrder = sessionCanPlaceOrder,
            multiUserSupportEnabled = reviewState.multiUserSupportEnabled,
            faireSourceReviewInfo = reviewState.reviewInfo,
            isInDoubleDashWindow = isInDoubleDashWindow,
        )
    }
}
