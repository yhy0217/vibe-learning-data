package com.faire.carts.v2.checkout_summary.producers

import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.OrderCalculatorRpcClient
import com.faire.carts.v2.cart_summary.qualifiers.IsDutiesTaxesFeesRefreshEnabled
import com.faire.carts.v2.checkout_summary.CheckoutSummaryRecoverFromUnpaid
import com.faire.carts.v2.checkout_summary.qualifiers.CheckoutSummaryCalculatorCartItems
import com.faire.carts.v2.checkout_summary.qualifiers.CheckoutSummaryFromEnrollmentModal
import com.faire.carts.v2.checkout_summary.qualifiers.CheckoutSummaryIsCheckoutInterstitial
import com.faire.carts.v2.checkout_summary.qualifiers.CheckoutSummaryIsPerfDarkRead
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.INSTRUMENT_LINK
import com.faire.common.TokenType.RETAILER_STORE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.LoadStrategy
import com.faire.proto.data.CartItem
import com.faire.proto.data.PaymentTerm
import com.faire.proto.data.ShippingEstimatePolicy
import com.faire.proto.data.ShippingMethod
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@TagProductArea(ProductArea.CHECKOUT)
@Singleton
class CheckoutSummaryCalculatedOrderRpcProducer @Inject internal constructor(
    private val orderCalculatorRpcClient: OrderCalculatorRpcClient,
    private val checkoutSummaryOrderBodyFactory: CheckoutSummaryOrderBodyFactory,
) : Producer {
    @Produces
    fun produce(
        cartToken: Token<CART>,
        @CheckoutSummaryCalculatorCartItems cartItems: List<CartItem>,
        insiderMembershipAndBenefitsData: InsiderMembershipAndBenefitsData,
        shippingAddressToken: Token<ADDRESS>?,
        instrumentLinkToken: Token<INSTRUMENT_LINK>?,
        selectedRetailerStore: Token<RETAILER_STORE>?,
        requestedShipDatesByBrandToken: Map<String, Long>,
        promoCodes: List<String>,
        shippingMethod: ShippingMethod?,
        selectedPaymentTerm: PaymentTerm?,
        shippingEstimatePolicy: ShippingEstimatePolicy,
        @CurrentUser displayCurrency: CurrencyUnit,
        @IsDutiesTaxesFeesRefreshEnabled isDutiesTaxesFeesRefreshEnabled: Boolean,
        @CheckoutSummaryIsCheckoutInterstitial isCheckoutInterstitial: Boolean,
        @CheckoutSummaryIsPerfDarkRead isPerfDarkRead: Boolean,
        @CheckoutSummaryRecoverFromUnpaid recoverFromUnpaid: Boolean?,
        @CheckoutSummaryFromEnrollmentModal fromEnrollmentModal: Boolean,
        loadStrategy: LoadStrategy?,
        brandStats: Map<Token<BRAND>, BrandStats>,
    ): CheckoutSummaryRpcResult {
        val request = checkoutSummaryOrderBodyFactory.create(
            cartToken = cartToken,
            cartItems = cartItems,
            insiderMembershipAndBenefitsData = insiderMembershipAndBenefitsData,
            shippingAddressToken = shippingAddressToken,
            instrumentLinkToken = instrumentLinkToken,
            selectedRetailerStore = selectedRetailerStore,
            requestedShipDatesByBrandToken = requestedShipDatesByBrandToken,
            promoCodes = promoCodes,
            shippingMethod = shippingMethod,
            selectedPaymentTerm = selectedPaymentTerm,
            shippingEstimatePolicy = shippingEstimatePolicy,
            displayCurrency = displayCurrency,
            isDutiesTaxesFeesRefreshEnabled = isDutiesTaxesFeesRefreshEnabled,
            isCheckoutInterstitial = isCheckoutInterstitial,
            isPerfDarkRead = isPerfDarkRead,
            recoverFromUnpaid = recoverFromUnpaid,
            fromEnrollmentModal = fromEnrollmentModal,
            loadStrategy = loadStrategy,
            itemTotalByBrand = brandStats.mapValues { it.value.itemTotal },
        )

        return CheckoutSummaryRpcResultValidator.validate(orderCalculatorRpcClient.calculate(request))
    }
}
