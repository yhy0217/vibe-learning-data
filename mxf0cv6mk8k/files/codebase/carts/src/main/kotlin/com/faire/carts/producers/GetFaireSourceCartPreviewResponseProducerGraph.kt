package com.faire.carts.producers

import com.faire.badges.producers.ProductsByRenderingConfigProducer
import com.faire.brand.promos.producers.BrandCatalogPromoCollectionsProducer
import com.faire.brand.promos.producers.BrandPromoCollectionFilteringServiceRetailerProducer
import com.faire.brand.promos.producers.CartsFaireFundedPromoProducer
import com.faire.brands.producers.BrandMinimumsRetailerProducer
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.availability.CartItemsForAvailabilityCheckProducer
import com.faire.carts.filter_sections.producers.FilterArgumentsProducer
import com.faire.carts.producers.BrandCartsProducer.ShouldIncludeEmptyBrandCarts
import com.faire.carts.producers.qualifiers.BrandsBlockedByExclusivity
import com.faire.carts.producers.qualifiers.CheckoutableBrandCarts
import com.faire.carts.producers.qualifiers.DdpAdjustedApplicableBenefitsByBrand
import com.faire.carts.producers.qualifiers.DdpWhitelistedByBrandToken
import com.faire.carts.producers.qualifiers.HasInsiderWaivedThresholdOffer
import com.faire.carts.producers.qualifiers.IsEligibleForInsiderTracking
import com.faire.carts.producers.qualifiers.IsFbfBenefitsRetailer
import com.faire.carts.producers.qualifiers.IsInDoubleDashWindow
import com.faire.carts.producers.qualifiers.IsSavedForLaterFaireSourceEnabled
import com.faire.carts.producers.qualifiers.RequestedShipDates
import com.faire.carts.producers.qualifiers.ShowVerticalImagery
import com.faire.carts.producers.qualifiers.UserSessionCanPlaceOrder
import com.faire.carts.v2.CartRetailer
import com.faire.core.localization.producers.LocaleKeyProducer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.ActionScopedCurrencyUnitProducer
import com.faire.core.session.CurrentUser
import com.faire.core.session.SessionDataProducer
import com.faire.enrichment.brands.producers.BrandMinimumOrderAmountProducer
import com.faire.enrichment.products.producers.BadgeListProducer
import com.faire.enrichment.products.producers.BrandProductPromoPriceCalculatorProducer
import com.faire.enrichment.products.producers.ProductContentDecisionProducer
import com.faire.enrichment.products.producers.RawListingQualitySuggestions
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.Produces
import com.faire.product.producers.ProductContentSuggestionProducer
import com.faire.promos.BrandPromoProductDataProducer
import com.faire.proto.carts.GetFaireSourceCartPreviewResponse

@TagProductArea(ProductArea.CART)
@ProducerGraph
@CartFetcherExecutor
@Dependency(ActionScopedCurrencyUnitProducer::class, CurrentUser::class)
@Dependency(AugmentedCartItemsProducer::class)
@Dependency(AutoCapitalizationProducer::class)
@Dependency(BadgeListProducer::class)
@Dependency(BrandCartCheckoutBlockedReasonProducer::class)
@Dependency(BrandCartPreviewDiscountedTotalsProducer::class)
@Dependency(BrandCartReviewsProducer::class)
@Dependency(BrandCartsProducer::class)
@Dependency(BrandCatalogPromoCollectionsProducer::class)
@Dependency(BrandExclusivityRestrictionsProducer::class, BrandsBlockedByExclusivity::class)
@Dependency(BrandMinimumOrderAmountProducer::class)
@Dependency(BrandMinimumsRetailerProducer::class)
@Dependency(BrandProductPromoPriceCalculatorProducer::class)
@Dependency(BrandPromoCollectionFilteringServiceRetailerProducer::class)
@Dependency(BrandPromoDescriptionsRetailerProducer::class)
@Dependency(BrandPromoProductDataProducer::class)
@Dependency(BrandRestrictionsProducer::class)
@Dependency(BrandStatsProducer::class)
@Dependency(BrandTokensProducer::class)
@Dependency(CartItemV2Producer::class)
@Dependency(CartItemsForAvailabilityCheckProducer::class)
@Dependency(CartProductImageCandidatesProducer::class)
@Dependency(CartProductLeadTimeOverridesProducer::class)
@Dependency(CartProductOptionsProducer::class)
@Dependency(CartProductsProducer::class)
@Dependency(CartsBanditMergedProductContentSuggestionsProducer::class)
@Dependency(CartsFaireFundedPromoProducer::class)
@Dependency(CheckoutableBrandCartsComposite::class, CheckoutableBrandCarts::class)
@Dependency(CompositeCartBrandInsiderBenefitsProducer::class)
@Dependency(CompositeCartItemsWithoutProductFieldsProducer::class)
@Dependency(DdpAdjustedApplicableBenefitsByBrandProducer::class, DdpAdjustedApplicableBenefitsByBrand::class)
@Dependency(DdpWhitelistedByBrandTokenProducer::class, DdpWhitelistedByBrandToken::class)
@Dependency(EnrichmentBrandProducer::class)
@Dependency(FaireSourceBrandCartsProducer::class)
@Dependency(FaireSourceCartBrandsProducer::class)
@Dependency(FaireSourceCartMatchesUserQueryProducer::class, FaireSourceCartQuery::class)
@Dependency(FaireSourceCartReviewStateProducer::class)
@Dependency(FaireSourceCheckoutBlockedTooltipProducer::class)
@Dependency(FaireSourceInsiderInformationMessageProducer::class)
@Dependency(FilterArgumentsProducer::class)
@Dependency(GetFaireSourceCartPreviewResponseProducer::class)
@Dependency(HasInsiderWaivingThresholdOfferProducer::class, HasInsiderWaivedThresholdOffer::class)
@Dependency(IsEligibleForInsiderTrackingProducer::class, IsEligibleForInsiderTracking::class)
@Dependency(IsFbfBenefitsRetailerProducer::class, IsFbfBenefitsRetailer::class)
@Dependency(IsInDoubleDashWindowProducer::class, IsInDoubleDashWindow::class)
@Dependency(IsSavedForLaterFaireSourceEnabledProducer::class, IsSavedForLaterFaireSourceEnabled::class)
@Dependency(LocaleKeyProducer::class, CurrentUser::class)
@Dependency(NoopAutoResolvedCartItemsWithoutProductFields::class)
@Dependency(OpenSizingStyleKeysProducer::class)
@Dependency(PaginatedBrandCartsProducer::class, FaireSourceCartQuery::class)
@Dependency(ProductBrandPromoProducer::class)
@Dependency(ProductContentDecisionProducer::class)
@Dependency(ProductContentSuggestionProducer::class, RawListingQualitySuggestions::class)
@Dependency(ProductsByRenderingConfigProducer::class)
@Dependency(RequestedShipDatesProducer::class, RequestedShipDates::class)
@Dependency(RetailerProducer::class)
@Dependency(SessionCanPlaceOrderProducer::class, UserSessionCanPlaceOrder::class)
@Dependency(SessionDataProducer::class)
@Dependency(ShowVerticalImageryProducer::class, ShowVerticalImagery::class)
internal interface GetFaireSourceCartPreviewResponseProducerGraph : Producer {
    @Produces
    fun produce(
        cartRetailer: CartRetailer,
        validatedGetCartRequest: ValidatedGetCartRequest,
        @MinimumReachedFilterApplied minimumReachedFilterApplied: Boolean,
        @ShouldIncludeEmptyBrandCarts includeEmptyBrandCarts: Boolean = false,
    ): GetFaireSourceCartPreviewResponse
}
