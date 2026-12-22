package com.faire.carts.v2.cart_summary

import com.faire.carts.v2.OrderCalculatorRpcClient
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryEstimateShipping
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryIsSideCart
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryRequestedBrandTokens
import com.faire.carts.v2.cart_summary.qualifiers.IsDutiesTaxesFeesRefreshEnabled
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.INSTRUMENT_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.ProtoOrderResult
import com.faire.proto.retailers.free_shipping.InsiderBrandBenefits
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@TagProductArea(ProductArea.CART)
@Singleton
class CartSummaryCalculatedOrderRpcProducer @Inject internal constructor(
    private val orderCalculatorRpcClient: OrderCalculatorRpcClient,
    private val cartSummaryOrderBodyFactory: CartSummaryOrderBodyFactory,
) : Producer {
    @Produces
    fun produce(
        cartToken: Token<CART>,
        eligibleAndAdditionalCartItems: EligibleAndAdditionalCartItems,
        brandsByToken: Map<Token<BRAND>, Brand>,
        insiderBenefitsByBrandToken: Map<Token<BRAND>, InsiderBrandBenefits>,
        shippingAddressToken: Token<ADDRESS>?,
        instrumentLinkToken: Token<INSTRUMENT_LINK>?,
        requestedShipDatesByBrandToken: Map<String, Long>,
        promoCodes: List<String>,
        @CartSummaryEstimateShipping estimateShipping: Boolean,
        @CurrentUser displayCurrency: CurrencyUnit,
        @IsDutiesTaxesFeesRefreshEnabled isDutiesTaxesFeesRefreshEnabled: Boolean,
        @CartSummaryIsSideCart isSideCart: Boolean,
        @CartSummaryRequestedBrandTokens requestedBrandTokens: List<Token<BRAND>>,
    ): ProtoOrderResult {
        val request = cartSummaryOrderBodyFactory.create(
            cartToken = cartToken,
            eligibleAndAdditionalCartItems = eligibleAndAdditionalCartItems,
            brandsByToken = brandsByToken,
            insiderBenefitsByBrandToken = insiderBenefitsByBrandToken,
            shippingAddressToken = shippingAddressToken,
            instrumentLinkToken = instrumentLinkToken,
            requestedShipDatesByBrandToken = requestedShipDatesByBrandToken,
            promoCodes = promoCodes,
            estimateShipping = estimateShipping,
            displayCurrency = displayCurrency,
            isDutiesTaxesFeesRefreshEnabled = isDutiesTaxesFeesRefreshEnabled,
            isSideCart = isSideCart,
            requestedBrandTokens = requestedBrandTokens,
        )

        return orderCalculatorRpcClient.calculate(request)
    }
}
