package com.faire.carts.v2.cart_summary

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.INSTRUMENT_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Brand
import com.faire.proto.data.CartDisclaimerContext
import com.faire.proto.data.CartDisclaimerContext.Surface.SIDE_CART_SUMMARY
import com.faire.proto.data.CartItem
import com.faire.proto.data.ProtoEstimateShippingOptions
import com.faire.proto.data.ProtoOrderBody
import com.faire.proto.data.ProtoOrderOptions
import com.faire.proto.data.ShippingEstimatePolicy.GUARANTEED_FREE_SHIPPING_ONLY
import com.faire.proto.retailers.free_shipping.InsiderBrandBenefits
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@TagProductArea(ProductArea.CART)
@Singleton
internal class CartSummaryOrderBodyFactory @Inject constructor() {
    fun create(
        cartToken: Token<CART>,
        eligibleAndAdditionalCartItems: EligibleAndAdditionalCartItems,
        brandsByToken: Map<Token<BRAND>, Brand>,
        insiderBenefitsByBrandToken: Map<Token<BRAND>, InsiderBrandBenefits>,
        shippingAddressToken: Token<ADDRESS>?,
        instrumentLinkToken: Token<INSTRUMENT_LINK>?,
        requestedShipDatesByBrandToken: Map<String, Long>,
        promoCodes: List<String>,
        estimateShipping: Boolean,
        displayCurrency: CurrencyUnit,
        isDutiesTaxesFeesRefreshEnabled: Boolean,
        isSideCart: Boolean,
        requestedBrandTokens: List<Token<BRAND>>,
    ): ProtoOrderBody {
        return ProtoOrderBody(
            mainCartItems = eligibleAndAdditionalCartItems.eligibleCartItems.map { it.withoutCustomizations() },
            additionalIndividualCartItems = eligibleAndAdditionalCartItems.additionalCartItems.map {
                it.withoutCustomizations()
            },
            brandsByToken = brandsByToken.mapKeys { it.key.id },
            insiderBenefitsByBrandToken = insiderBenefitsByBrandToken.mapKeys { it.key.id },
            shippingAddressToken = shippingAddressToken?.id,
            instrumentLinkToken = instrumentLinkToken?.id,
            displayCurrencyCode = displayCurrency.code,
            cartToken = cartToken.id,
            options = ProtoOrderOptions(
                requestedShipDatesByBrandToken = requestedShipDatesByBrandToken,
                promoCodes = promoCodes,
                estimateIndividualOrders = true,
                withInsiderBenefitUpsell = false,
                estimateShippingOptions = ProtoEstimateShippingOptions(
                    estimateShipping = estimateShipping,
                    cacheShippingEstimate = false,
                    shippingEstimatePolicy = GUARANTEED_FREE_SHIPPING_ONLY,
                    isUpfunnel = false,
                    skipFaireFundedGuaranteedShipping = true,
                ),
                refreshDutiesTaxesFees = isDutiesTaxesFeesRefreshEnabled,
                cartDisclaimers = if (isSideCart) {
                    CartDisclaimerContext(
                        surface = SIDE_CART_SUMMARY,
                        brandTokens = requestedBrandTokens.map { it.id },
                    )
                } else {
                    null
                },
            ),
        )
    }

    private fun CartItem.withoutCustomizations(): CartItem = copy(customizations = listOf())
}
