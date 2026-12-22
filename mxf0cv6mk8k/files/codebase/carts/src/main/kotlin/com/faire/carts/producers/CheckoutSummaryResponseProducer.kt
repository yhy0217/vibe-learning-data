package com.faire.carts.producers

import com.faire.address.Country
import com.faire.carts.InsiderCheckoutMessage
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryBrokerageFeesByBrand
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryMinimumAmountByBrandToken
import com.faire.carts.v2.cart_summary.qualifiers.IsDutiesTaxesFeesRefreshEnabled
import com.faire.carts.v2.checkout_summary.producers.CheckoutSummaryInsiderCheckoutInformationMessage
import com.faire.carts.v2.checkout_summary.producers.CheckoutSummaryRpcResult
import com.faire.carts.v2.checkout_summary.producers.CheckoutSummaryZeroOrderMessage
import com.faire.carts.v2.checkout_summary.producers.ConfettiData
import com.faire.carts.v2.checkout_summary.qualifiers.CheckoutSummaryEligibleCartItems
import com.faire.carts.v2.checkout_summary.qualifiers.DdpCoveredDutiesBrandTokens
import com.faire.carts.v2.checkout_summary.qualifiers.UpfrontDtfBrandTokens
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.money.sumByFaireMoney
import com.faire.core.session.CurrentUser
import com.faire.orders.CalculatedOrder
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.CheckoutSummaryResponseV2
import com.faire.proto.carts.CheckoutSummaryResponseV2.BrandCheckoutData
import com.faire.proto.data.CartItem
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.MessagingBannerComponent
import com.faire.proto.data.ProtoCheckoutShippingAndBanner
import com.faire.proto.data.Retailer
import com.faire.proto.data.ShippingMethod
import com.faire.proto.data.TaxDetail
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@TagProductArea(ProductArea.CHECKOUT)
@Singleton
internal class CheckoutSummaryResponseProducer @Inject constructor(
    private val checkoutSummaryCartSummaryBuilder: CheckoutSummaryCartSummaryBuilder,
) : Producer {
    @Produces
    fun produce(
        cartToken: Token<CART>,
        rpcResult: CheckoutSummaryRpcResult,
        retailer: Retailer,
        @CurrentUser displayCurrency: CurrencyUnit,
        calculatedOrder: CalculatedOrder,
        shippingMethod: ShippingMethod?,
        shippingAndBanner: ProtoCheckoutShippingAndBanner,
        checkoutSummaryShipping: CheckoutSummaryShipping,
        brandsCheckoutData: Map<String, BrandCheckoutData>,
        @CartSummaryMinimumAmountByBrandToken minimumAmountByBrandToken: Map<Token<BRAND>, FaireMoney>,
        estimatedDutiesAndTaxesForBrand: Map<Token<BRAND>, List<TaxDetail>?>,
        @CartSummaryBrokerageFeesByBrand brokerageFeesByBrand: Map<Token<BRAND>, FaireMoney>,
        @UpfrontDtfBrandTokens upfrontDtfBrandTokens: Set<Token<BRAND>>,
        @DdpCoveredDutiesBrandTokens ddpCoveredDutiesBrandTokens: Set<Token<BRAND>>,
        destinationCountry: Country?,
        @IsDutiesTaxesFeesRefreshEnabled isDutiesTaxesFeesRefreshEnabled: Boolean,
        confettiData: ConfettiData,
        @CheckoutSummaryInsiderCheckoutInformationMessage insiderCheckoutMessage: InsiderCheckoutMessage?,
        @CheckoutSummaryZeroOrderMessage zeroOrderMessage: InformationMessage?,
        zeroOrderBanner: MessagingBannerComponent?,
        @CheckoutSummaryEligibleCartItems eligibleCartItems: List<CartItem>,
    ): CheckoutSummaryResponseV2 {
        val totalBrokerageFees = calculatedOrder.brandOrdersGroups.keys.sumByFaireMoney(displayCurrency) { brandToken ->
            brokerageFeesByBrand[brandToken] ?: moneyOf(0L, displayCurrency)
        }
        val cartSummary = checkoutSummaryCartSummaryBuilder.build(
            retailer = retailer,
            displayCurrency = displayCurrency,
            calculatedOrder = calculatedOrder,
            shippingMethod = shippingMethod,
            shippingAndBanner = shippingAndBanner,
            minimumAmountByBrandToken = minimumAmountByBrandToken,
            showInsiderCheckoutUpsell = rpcResult.insiderCheckout.showInsiderCheckoutUpsell == true,
            estimatedDutiesAndTaxesForBrand = estimatedDutiesAndTaxesForBrand,
            totalBrokerageFees = totalBrokerageFees,
            upfrontDtfBrandTokens = upfrontDtfBrandTokens,
            ddpCoveredDutiesBrandTokens = ddpCoveredDutiesBrandTokens,
            destinationCountry = destinationCountry,
            isDutiesTaxesFeesRefreshEnabled = isDutiesTaxesFeesRefreshEnabled,
            useBrandTotalLabel = eligibleCartItems.mapToSet { it.brandToken }.size == 1,
        )
        val blockedStateAndBrandInputs = rpcResult.blockedStateAndBrandInputs
        val isCheckoutBlocked = blockedStateAndBrandInputs.isCheckoutBlocked == true
        val upsellDecision = rpcResult.upsellDecision
        val checkoutDisclaimers = upsellDecision.suppressedFairePayType
            ?.let { suppressed -> rpcResult.disclaimerCandidates.filterNot { it.type == suppressed } }
            ?: rpcResult.disclaimerCandidates

        return CheckoutSummaryResponseV2(
            cartToken = cartToken.id,
            cartSummary = cartSummary,
            brandsCheckoutData = brandsCheckoutData,
            brandsCheckoutOrder = brandsCheckoutData.keys.toList(),
            appliedPromoCodeResponse = rpcResult.appliedPromoCodeResponse,
            exceedsTermsCreditAvailable = rpcResult.termsAndAuthHold.exceedsTermsCreditAvailable == true,
            shippingMethods = checkoutSummaryShipping.shippingMethods,
            paymentTermSelectorData = rpcResult.termsAndAuthHold.paymentTermSelectorData,
            showConfettiAnimation = confettiData.showConfettiAnimation,
            authHoldDisclaimer = rpcResult.termsAndAuthHold.authHoldDisclaimer,
            checkoutSummaryConfettiDetail = confettiData.confettiDetail,
            checkoutDisclaimers = checkoutDisclaimers,
            insiderInformationMessage = insiderCheckoutMessage?.message
                ?.takeUnless { upsellDecision.suppressInsiderMessage == true },
            instrumentLink = rpcResult.checkoutInstrument.instrumentLink,
            alternativeInstrumentLink = rpcResult.checkoutInstrument.alternativeInstrumentLink,
            blockedInstrumentAction = rpcResult.checkoutInstrument.blockedInstrumentAction,
            useBankTransfer = rpcResult.useBankTransfer,
            bankTransferPaymentEmailAddress = rpcResult.checkoutInstrument.bankTransferPaymentEmailAddress,
            paymentInformationDisclaimers = rpcResult.checkoutInstrument.paymentInformationDisclaimers,
            zeroOrderMessage = zeroOrderMessage,
            zeroOrderBanner = zeroOrderBanner,
            shippingCostEstimate = checkoutSummaryShipping.shippingCostEstimate,
            guaranteedShippingCostBreakdown = checkoutSummaryShipping.guaranteedShippingCostBreakdown,
            shippingCostSignature = rpcResult.checkoutSignatures.shippingCostSignature,
            orderSignature = rpcResult.checkoutSignatures.orderSignature,
            isCheckoutBlocked = isCheckoutBlocked,
            checkoutBlockedBanner = blockedStateAndBrandInputs.checkoutBlockedBanner.takeIf { isCheckoutBlocked },
        )
    }
}
