package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.filter_sections.producers.FilterArgumentsProducer
import com.faire.carts.producers.qualifiers.IsFbfBenefitsRetailer
import com.faire.carts.producers.qualifiers.RequestedShipDates
import com.faire.carts.v2.CartRetailer
import com.faire.carts.v2.cart_summary.BrokerageFeesByBrandProducer
import com.faire.carts.v2.cart_summary.CartSummaryFbfBenefitsCheckProducer
import com.faire.carts.v2.cart_summary.CartSummaryRequestedShipDatesProducer
import com.faire.carts.v2.cart_summary.CartSummaryRpcDdpCoveredDutiesBrandTokensProducer
import com.faire.carts.v2.cart_summary.CartSummaryRpcEstimatedDutiesAndTaxesForBrandProducer
import com.faire.carts.v2.cart_summary.CartSummaryRpcUpfrontDtfBrandTokensProducer
import com.faire.carts.v2.cart_summary.DedupedInsiderEligibilityByBrandProducer
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryBrokerageFeesByBrand
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryIncludeOnlySelectedItems
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryIsFbfBenefitBrandsAboveMinimum
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryMinimumAmountByBrandToken
import com.faire.carts.v2.cart_summary.qualifiers.IsDutiesTaxesFeesRefreshEnabled
import com.faire.carts.v2.checkout_summary.CheckoutSummaryIsFirstTimeInsiderSelected
import com.faire.carts.v2.checkout_summary.CheckoutSummaryRecoverFromUnpaid
import com.faire.carts.v2.checkout_summary.RequestShippingEstimatePolicy
import com.faire.carts.v2.checkout_summary.producers.CheckoutIsDutiesTaxesFeesRefreshEnabledProducer
import com.faire.carts.v2.checkout_summary.producers.CheckoutShippingEstimatePolicyProducer
import com.faire.carts.v2.checkout_summary.producers.CheckoutSummaryCalculatedOrderRpcProducer
import com.faire.carts.v2.checkout_summary.producers.CheckoutSummaryConfettiDataProducer
import com.faire.carts.v2.checkout_summary.producers.CheckoutSummaryEligibleCartItemsProducer
import com.faire.carts.v2.checkout_summary.producers.CheckoutSummaryInsiderCheckoutInformationMessage
import com.faire.carts.v2.checkout_summary.producers.CheckoutSummaryRpcCalculatedOrderProducer
import com.faire.carts.v2.checkout_summary.producers.CheckoutSummaryRpcDutiesTaxesFeesProducer
import com.faire.carts.v2.checkout_summary.producers.CheckoutSummaryRpcInsiderCheckoutDataProducer
import com.faire.carts.v2.checkout_summary.producers.CheckoutSummaryRpcInsiderCheckoutInformationMessageProducer
import com.faire.carts.v2.checkout_summary.producers.CheckoutSummaryRpcIsFirstTimeInsiderSelectedProducer
import com.faire.carts.v2.checkout_summary.producers.CheckoutSummaryZeroOrderBannerProducer
import com.faire.carts.v2.checkout_summary.producers.CheckoutSummaryZeroOrderMessage
import com.faire.carts.v2.checkout_summary.producers.CheckoutSummaryZeroOrderMessageProducer
import com.faire.carts.v2.checkout_summary.producers.DdpWhitelistedByBrandProducer
import com.faire.carts.v2.checkout_summary.producers.DtfCheckoutDisclaimerByBrandProducer
import com.faire.carts.v2.checkout_summary.producers.FreeDutiesReasonByBrandProducer
import com.faire.carts.v2.checkout_summary.producers.InsiderMembershipAndBenefitsDataProducer
import com.faire.carts.v2.checkout_summary.qualifiers.CheckoutSummaryCalculatorCartItems
import com.faire.carts.v2.checkout_summary.qualifiers.CheckoutSummaryEligibleCartItems
import com.faire.carts.v2.checkout_summary.qualifiers.CheckoutSummaryFromEnrollmentModal
import com.faire.carts.v2.checkout_summary.qualifiers.CheckoutSummaryIsCheckoutInterstitial
import com.faire.carts.v2.checkout_summary.qualifiers.CheckoutSummaryIsPerfDarkRead
import com.faire.carts.v2.checkout_summary.qualifiers.DdpCoveredDutiesBrandTokens
import com.faire.carts.v2.checkout_summary.qualifiers.DdpWhitelistedByBrandToken
import com.faire.carts.v2.checkout_summary.qualifiers.DtfCheckoutDisclaimerByBrand
import com.faire.carts.v2.checkout_summary.qualifiers.UpfrontDtfBrandTokens
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.INSTRUMENT_LINK
import com.faire.common.TokenType.RETAILER_STORE
import com.faire.core.localization.producers.LocaleKeyProducer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.ActionScopedCurrencyUnitProducer
import com.faire.core.session.CurrentUser
import com.faire.enrichment.products.producers.BrandProductPromoPriceCalculatorProducer
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.Produces
import com.faire.promos.BrandPromoProductDataProducer
import com.faire.proto.carts.CheckoutSummaryResponseV2
import com.faire.proto.carts.LoadStrategy
import com.faire.proto.data.PaymentTerm
import com.faire.proto.data.ShippingEstimatePolicy
import com.faire.proto.data.ShippingMethod

@TagProductArea(ProductArea.CHECKOUT)
@ProducerGraph
@CartFetcherExecutor
@Dependency(
    CheckoutSummaryRpcInsiderCheckoutInformationMessageProducer::class,
    CheckoutSummaryInsiderCheckoutInformationMessage::class,
)
@Dependency(ActionScopedCurrencyUnitProducer::class, CurrentUser::class)
@Dependency(AugmentedCartItemsProducer::class)
@Dependency(BrandProductPromoPriceCalculatorProducer::class)
@Dependency(BrandPromoProductDataProducer::class)
@Dependency(BrokerageFeesByBrandProducer::class, CartSummaryBrokerageFeesByBrand::class)
@Dependency(CartBrandsProducer::class)
@Dependency(CartItemsWithoutProductFieldsProducer::class)
@Dependency(CartProductLeadTimeOverridesProducer::class)
@Dependency(CartProductOptionsProducer::class)
@Dependency(CartProductsProducer::class)
@Dependency(CartSummaryAvailableCartItemsComposite::class)
@Dependency(CartSummaryBrandCartsProducer::class)
@Dependency(CartSummaryFbfBenefitsCheckProducer::class, CartSummaryIsFbfBenefitBrandsAboveMinimum::class)
@Dependency(CartSummaryPositiveQuantityBrandStatsProducer::class)
@Dependency(CartSummaryRequestedShipDatesProducer::class)
@Dependency(CartSummaryRpcDdpCoveredDutiesBrandTokensProducer::class, DdpCoveredDutiesBrandTokens::class)
@Dependency(CartSummaryRpcEstimatedDutiesAndTaxesForBrandProducer::class)
@Dependency(CartSummaryRpcUpfrontDtfBrandTokensProducer::class, UpfrontDtfBrandTokens::class)
@Dependency(CartsCheckoutInsiderRetailerProducer::class)
@Dependency(CheckoutIsDutiesTaxesFeesRefreshEnabledProducer::class, IsDutiesTaxesFeesRefreshEnabled::class)
@Dependency(CheckoutShippingEstimatePolicyProducer::class)
@Dependency(CheckoutSummaryBrandsCheckoutDataProducer::class)
@Dependency(CheckoutSummaryCalculatedOrderRpcProducer::class)
@Dependency(CheckoutSummaryCalculatorCartItemsProducer::class, CheckoutSummaryCalculatorCartItems::class)
@Dependency(CheckoutSummaryConfettiDataProducer::class)
@Dependency(CheckoutSummaryEligibleBrandsProducer::class)
@Dependency(CheckoutSummaryEligibleCartItemsProducer::class, CheckoutSummaryEligibleCartItems::class)
@Dependency(CheckoutSummaryInsiderBenefitsByBrandProducer::class)
@Dependency(CheckoutSummaryResponseProducer::class)
@Dependency(CheckoutSummaryRpcCalculatedOrderProducer::class)
@Dependency(CheckoutSummaryRpcDestinationCountryProducer::class)
@Dependency(CheckoutSummaryRpcDutiesTaxesFeesProducer::class)
@Dependency(CheckoutSummaryRpcInsiderCheckoutDataProducer::class)
@Dependency(CheckoutSummaryRpcIsFirstTimeInsiderSelectedProducer::class, CheckoutSummaryIsFirstTimeInsiderSelected::class)
@Dependency(CheckoutSummaryRpcShippingAndBannerProducer::class)
@Dependency(CheckoutSummaryShippingProducer::class)
@Dependency(CheckoutSummaryZeroOrderBannerProducer::class)
@Dependency(CheckoutSummaryZeroOrderMessageProducer::class, CheckoutSummaryZeroOrderMessage::class)
@Dependency(CompositeBrandMinimumsProducer::class, CartSummaryMinimumAmountByBrandToken::class)
@Dependency(DdpWhitelistedByBrandProducer::class, DdpWhitelistedByBrandToken::class)
@Dependency(DedupedInsiderEligibilityByBrandProducer::class)
@Dependency(DtfCheckoutDisclaimerByBrandProducer::class, DtfCheckoutDisclaimerByBrand::class)
@Dependency(FilterArgumentsProducer::class)
@Dependency(FreeDutiesReasonByBrandProducer::class)
@Dependency(InsiderMembershipAndBenefitsDataProducer::class)
@Dependency(IsFbfBenefitsRetailerProducer::class, IsFbfBenefitsRetailer::class)
@Dependency(LocaleKeyProducer::class, CurrentUser::class)
@Dependency(PaginatedBrandCartsProducer::class)
@Dependency(ProductBrandPromoProducer::class)
@Dependency(RequestedShipDatesProducer::class, RequestedShipDates::class)
@Dependency(RetailerProducer::class)
internal interface CheckoutSummaryProducerGraph : Producer {
    @Produces
    fun produce(
        cartRetailer: CartRetailer,
        validatedGetCartRequest: ValidatedGetCartRequest,
        cartToken: Token<CART>,
        @CartSummaryIncludeOnlySelectedItems includeOnlySelectedItems: Boolean,
        loadStrategy: LoadStrategy?,
        shippingAddressToken: Token<ADDRESS>?,
        instrumentLinkToken: Token<INSTRUMENT_LINK>?,
        selectedRetailerStore: Token<RETAILER_STORE>?,
        promoCodes: List<String>,
        shippingMethod: ShippingMethod?,
        selectedPaymentTerm: PaymentTerm?,
        @RequestShippingEstimatePolicy requestShippingEstimatePolicy: ShippingEstimatePolicy?,
        @CheckoutSummaryRecoverFromUnpaid recoverFromUnpaid: Boolean?,
        @CheckoutSummaryFromEnrollmentModal fromEnrollmentModal: Boolean,
        @CheckoutSummaryIsCheckoutInterstitial isCheckoutInterstitial: Boolean,
        @CheckoutSummaryIsPerfDarkRead isPerfDarkRead: Boolean,
    ): CheckoutSummaryResponseV2
}
