package com.faire.carts.producers

import com.faire.brand.promos.producers.BrandCatalogPromoCollectionsProducer
import com.faire.brand.promos.producers.BrandPromoCollectionFilteringServiceRetailerProducer
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.filter_sections.producers.FilterArgumentsProducer
import com.faire.carts.producers.qualifiers.AutoRemovedCartItems
import com.faire.carts.producers.qualifiers.HasEligibleInsiderMembership
import com.faire.carts.producers.qualifiers.IsFbfBenefitsRetailer
import com.faire.carts.producers.qualifiers.PositiveQuantityBrandStats
import com.faire.carts.producers.qualifiers.RequestedShipDates
import com.faire.carts.v2.CartRetailer
import com.faire.carts.v2.CartSummaryResult
import com.faire.carts.v2.cart_summary.BrokerageFeesByBrandProducer
import com.faire.carts.v2.cart_summary.CartSummaryBrandCartSummariesProducer
import com.faire.carts.v2.cart_summary.CartSummaryCalculatedOrderRpcProducer
import com.faire.carts.v2.cart_summary.CartSummaryFbfBenefitsCheckProducer
import com.faire.carts.v2.cart_summary.CartSummaryInternalProducer
import com.faire.carts.v2.cart_summary.CartSummaryIsDutiesTaxesFeesRefreshEnabledProducer
import com.faire.carts.v2.cart_summary.CartSummaryRequestedShipDatesProducer
import com.faire.carts.v2.cart_summary.CartSummaryResultProducer
import com.faire.carts.v2.cart_summary.CartSummaryRpcDdpCoveredDutiesBrandTokensProducer
import com.faire.carts.v2.cart_summary.CartSummaryRpcDestinationCountryProducer
import com.faire.carts.v2.cart_summary.CartSummaryRpcDutiesTaxesFeesProducer
import com.faire.carts.v2.cart_summary.CartSummaryRpcEstimatedDutiesAndTaxesForBrandProducer
import com.faire.carts.v2.cart_summary.CartSummaryRpcOrderWithIndividualOrdersProducer
import com.faire.carts.v2.cart_summary.CartSummaryRpcUpfrontDtfBrandTokensProducer
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryBrokerageFeesByBrand
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryEstimateShipping
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryIncludeOnlySelectedItems
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryIsFaireSourceCart
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryIsFbfBenefitBrandsAboveMinimum
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryIsSideCart
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryMinimumAmountByBrandToken
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryRequestedBrandTokens
import com.faire.carts.v2.cart_summary.qualifiers.IsDutiesTaxesFeesRefreshEnabled
import com.faire.carts.v2.checkout_summary.qualifiers.DdpCoveredDutiesBrandTokens
import com.faire.carts.v2.checkout_summary.qualifiers.UpfrontDtfBrandTokens
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.INSTRUMENT_LINK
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
import com.faire.proto.carts.LoadStrategy
import com.faire.proto.data.Brand
import com.faire.retailers.insider.producers.CartsDetailedBrandInsiderBenefitsProducer
import com.faire.retailers.insider.producers.InsiderBenefitsServiceRetailerProducer

@TagProductArea(ProductArea.CART)
@ProducerGraph
@CartFetcherExecutor
@Dependency(ActionScopedCurrencyUnitProducer::class, CurrentUser::class)
@Dependency(AugmentedCartItemsProducer::class)
@Dependency(AutoRemovedCartItemsWithoutProductFieldsProducer::class, AutoRemovedCartItems::class)
@Dependency(BrandCatalogPromoCollectionsProducer::class)
@Dependency(BrandProductPromoPriceCalculatorProducer::class)
@Dependency(BrandPromoCollectionFilteringServiceRetailerProducer::class)
@Dependency(BrandPromoProductDataProducer::class)
@Dependency(BrandTokensProducer::class)
@Dependency(BrokerageFeesByBrandProducer::class, CartSummaryBrokerageFeesByBrand::class)
@Dependency(CartBrandsProducer::class)
@Dependency(CartItemsWithoutProductFieldsProducer::class)
@Dependency(CartProductLeadTimeOverridesProducer::class)
@Dependency(CartProductOptionsProducer::class)
@Dependency(CartProductsProducer::class)
@Dependency(CartSummaryAvailableCartItemsComposite::class)
@Dependency(CartSummaryBrandCartSummariesProducer::class)
@Dependency(CartSummaryBrandCartsProducer::class)
@Dependency(CartSummaryBrandStatsProducer::class)
@Dependency(CartSummaryCalculatedOrderRpcProducer::class)
@Dependency(CartSummaryFbfBenefitsCheckProducer::class, CartSummaryIsFbfBenefitBrandsAboveMinimum::class)
@Dependency(CartSummaryInternalProducer::class)
@Dependency(CartSummaryIsDutiesTaxesFeesRefreshEnabledProducer::class, IsDutiesTaxesFeesRefreshEnabled::class)
@Dependency(CartSummaryPositiveQuantityBrandStatsProducer::class, PositiveQuantityBrandStats::class)
@Dependency(CartSummaryPositiveQuantityEligibleAndAdditionalCartItemsProducer::class)
@Dependency(CartSummaryRequestedShipDatesProducer::class)
@Dependency(CartSummaryResultProducer::class)
@Dependency(CartSummaryRpcDdpCoveredDutiesBrandTokensProducer::class, DdpCoveredDutiesBrandTokens::class)
@Dependency(CartSummaryRpcDestinationCountryProducer::class)
@Dependency(CartSummaryRpcDutiesTaxesFeesProducer::class)
@Dependency(CartSummaryRpcEstimatedDutiesAndTaxesForBrandProducer::class)
@Dependency(CartSummaryRpcOrderWithIndividualOrdersProducer::class)
@Dependency(CartSummaryRpcUpfrontDtfBrandTokensProducer::class, UpfrontDtfBrandTokens::class)
@Dependency(CartSummarySideCartDisclaimerProducer::class)
@Dependency(CartsDetailedBrandInsiderBenefitsProducer::class)
@Dependency(CompositeBrandMinimumsProducer::class, CartSummaryMinimumAmountByBrandToken::class)
@Dependency(FilterArgumentsProducer::class)
@Dependency(HasEligibleInsiderMembershipProducer::class, HasEligibleInsiderMembership::class)
@Dependency(InsiderBenefitsFetcherBrandsProducer::class)
@Dependency(InsiderBenefitsServiceRetailerProducer::class)
@Dependency(InsiderFreeShippingEligibleByBrandProducer::class)
@Dependency(InsiderFreeShippingReasonsProducer::class)
@Dependency(IsFbfBenefitsRetailerProducer::class, IsFbfBenefitsRetailer::class)
@Dependency(LocaleKeyProducer::class, CurrentUser::class)
@Dependency(PaginatedBrandCartsProducer::class)
@Dependency(ProductBrandPromoProducer::class)
@Dependency(RequestedShipDatesProducer::class, RequestedShipDates::class)
@Dependency(RetailerProducer::class)
internal interface CartSummaryProducerGraph : Producer {
    @Produces
    fun produce(
        cartRetailer: CartRetailer,
        validatedGetCartRequest: ValidatedGetCartRequest,
        cartToken: Token<CART>,
        @CartSummaryIsSideCart isSideCart: Boolean,
        @CartSummaryRequestedBrandTokens requestedBrandTokens: List<Token<BRAND>>,
        @CartSummaryIsFaireSourceCart isFaireSourceCart: Boolean,
        @CartSummaryIncludeOnlySelectedItems includeOnlySelectedItems: Boolean,
        loadStrategy: LoadStrategy?,
        @CartSummaryEstimateShipping estimateShipping: Boolean,
        shippingAddressToken: Token<ADDRESS>?,
        instrumentLinkToken: Token<INSTRUMENT_LINK>?,
        promoCodes: List<String>,
        brandsByToken: Map<Token<BRAND>, Brand>,
    ): CartSummaryResult
}
