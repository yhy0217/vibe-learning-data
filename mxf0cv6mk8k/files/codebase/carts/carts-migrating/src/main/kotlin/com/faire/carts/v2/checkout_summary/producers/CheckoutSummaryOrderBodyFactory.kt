package com.faire.carts.v2.checkout_summary.producers

import com.faire.carts.v2.isInsiderShipping
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.INSTRUMENT_LINK
import com.faire.common.TokenType.RETAILER_STORE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.LoadStrategy
import com.faire.proto.data.CartItem
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.PaymentTerm
import com.faire.proto.data.ProtoCheckoutSummaryOptions
import com.faire.proto.data.ProtoEstimateShippingOptions
import com.faire.proto.data.ProtoInsiderCheckoutContext
import com.faire.proto.data.ProtoOrderBody
import com.faire.proto.data.ProtoOrderOptions
import com.faire.proto.data.ShippingEstimatePolicy
import com.faire.proto.data.ShippingMethod
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@TagProductArea(ProductArea.CHECKOUT)
@Singleton
internal class CheckoutSummaryOrderBodyFactory @Inject constructor(
    private val shippingCacheResolver: CheckoutSummaryWave2ShippingCacheResolver,
) {
    fun create(
        cartToken: Token<CART>,
        cartItems: List<CartItem>,
        insiderMembershipAndBenefitsData: InsiderMembershipAndBenefitsData,
        shippingAddressToken: Token<ADDRESS>?,
        instrumentLinkToken: Token<INSTRUMENT_LINK>?,
        selectedRetailerStore: Token<RETAILER_STORE>?,
        requestedShipDatesByBrandToken: Map<String, Long>,
        promoCodes: List<String>,
        shippingMethod: ShippingMethod?,
        selectedPaymentTerm: PaymentTerm?,
        shippingEstimatePolicy: ShippingEstimatePolicy,
        displayCurrency: CurrencyUnit,
        isDutiesTaxesFeesRefreshEnabled: Boolean,
        isCheckoutInterstitial: Boolean,
        isPerfDarkRead: Boolean,
        recoverFromUnpaid: Boolean?,
        fromEnrollmentModal: Boolean,
        loadStrategy: LoadStrategy?,
        itemTotalByBrand: Map<Token<BRAND>, FaireMoney>,
    ): ProtoOrderBody {
        val cacheReadDecision = shippingCacheResolver.resolveForCheckoutSummary(
            isCheckoutInterstitial = isCheckoutInterstitial,
            isPerfDarkRead = isPerfDarkRead,
        )

        return ProtoOrderBody(
            mainCartItems = cartItems.map { it.copy(customizations = listOf()) },
            insiderBenefitsByBrandToken = insiderMembershipAndBenefitsData.insiderBenefitsByBrand
                .mapKeys { it.key.id },
            shippingAddressToken = shippingAddressToken?.id,
            instrumentLinkToken = instrumentLinkToken?.id,
            displayCurrencyCode = displayCurrency.code,
            cartToken = cartToken.id,
            useStoreDefaultShippingAddressFallback = true,
            selectedRetailerStore = selectedRetailerStore?.id,
            options = ProtoOrderOptions(
                requestedShipDatesByBrandToken = requestedShipDatesByBrandToken,
                promoCodes = promoCodes,
                estimateIndividualOrders = false,
                withInsiderBenefitUpsell = shippingMethod.isInsiderShipping(),
                estimateShippingOptions = ProtoEstimateShippingOptions(
                    estimateShipping = true,
                    cacheShippingEstimate = !isCheckoutInterstitial && !isPerfDarkRead,
                    useCachedShippingEstimate = cacheReadDecision.shouldReadFromCache,
                    shippingEstimatePolicy = shippingEstimatePolicy,
                    isUpfunnel = false,
                    skipFaireFundedGuaranteedShipping = false,
                    maxCacheEntryAgeMillis = cacheReadDecision.maxCacheEntryAgeMillis,
                ),
                refreshDutiesTaxesFees = isDutiesTaxesFeesRefreshEnabled,
                validatePromoCodesOnPrimary = true,
                checkoutSummary = ProtoCheckoutSummaryOptions(
                    insiderCheckout = ProtoInsiderCheckoutContext(
                        recoverFromUnpaid = recoverFromUnpaid,
                        fromEnrollmentModal = fromEnrollmentModal,
                    ),
                    selectedPaymentTerm = selectedPaymentTerm,
                    shippingMethod = shippingMethod,
                    insiderMembershipState = insiderMembershipAndBenefitsData.insiderMembershipState,
                    loadStrategy = loadStrategy ?: LoadStrategy.FULL,
                    isCheckoutInterstitial = isCheckoutInterstitial,
                    itemTotalByBrandToken = itemTotalByBrand.mapKeys { it.key.id },
                ),
            ),
        )
    }
}
