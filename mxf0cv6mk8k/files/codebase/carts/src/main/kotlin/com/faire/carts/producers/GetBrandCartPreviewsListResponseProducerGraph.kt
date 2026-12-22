package com.faire.carts.producers

import com.faire.badges.producers.ProductsByRenderingConfigProducer
import com.faire.brand.promos.producers.BrandCatalogPromoCollectionsProducer
import com.faire.brand.promos.producers.BrandPromoCollectionFilteringServiceRetailerProducer
import com.faire.brand.promos.producers.CartsFaireFundedPromoProducer
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.availability.CartItemAvailabilityComposite
import com.faire.carts.availability.CartItemsForAvailabilityCheckProducer
import com.faire.carts.availability.UnavailableCartItemUpdatesProducer
import com.faire.carts.filter_sections.producers.CachedFilterSectionsProducer
import com.faire.carts.filter_sections.producers.CartAggregatorsProducer
import com.faire.carts.filter_sections.producers.FilterAggregationsProducer
import com.faire.carts.filter_sections.producers.FilterArgumentsProducer
import com.faire.carts.producers.BrandCartsProducer.ShouldIncludeEmptyBrandCarts
import com.faire.carts.producers.qualifiers.AutoRemovedCartItems
import com.faire.carts.producers.qualifiers.BrandCartCheckoutDisclaimer
import com.faire.carts.producers.qualifiers.BrandCartDetailsComparisonCompleted
import com.faire.carts.producers.qualifiers.BrandCartDetailsDiscrepancyCheck
import com.faire.carts.producers.qualifiers.BrandCartReviewRequests
import com.faire.carts.producers.qualifiers.BrandsBlockedByExclusivity
import com.faire.carts.producers.qualifiers.CheckoutableBrandCarts
import com.faire.carts.producers.qualifiers.DdpAdjustedApplicableBenefitsByBrand
import com.faire.carts.producers.qualifiers.DdpWhitelistedByBrandToken
import com.faire.carts.producers.qualifiers.EditedCartItemTokens
import com.faire.carts.producers.qualifiers.FilterAggregations
import com.faire.carts.producers.qualifiers.HasInsiderWaivedThresholdOffer
import com.faire.carts.producers.qualifiers.InsiderTrialCartBanner
import com.faire.carts.producers.qualifiers.IsEligibleForInsiderTracking
import com.faire.carts.producers.qualifiers.IsFbfBenefitsRetailer
import com.faire.carts.producers.qualifiers.IsOnSaleCartPrioritizationEnabled
import com.faire.carts.producers.qualifiers.PromoAlertBanner
import com.faire.carts.producers.qualifiers.ShouldReturnCollaboratorsInfo
import com.faire.carts.producers.qualifiers.ShowVerticalImagery
import com.faire.carts.producers.qualifiers.SupportsGuaranteedShipping
import com.faire.carts.producers.qualifiers.UserSessionCanPlaceOrder
import com.faire.carts.producers.qualifiers.WithCartItemUpdates
import com.faire.carts.v2.CartRetailer
import com.faire.core.localization.producers.LocaleKeyProducer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.ActionScopedCurrencyUnitProducer
import com.faire.core.session.CurrentUser
import com.faire.core.session.SessionDataProducer
import com.faire.enrichment.products.producers.BadgeListProducer
import com.faire.enrichment.products.producers.ProductContentDecisionProducer
import com.faire.enrichment.products.producers.RawListingQualitySuggestions
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.Produces
import com.faire.product.producers.ProductContentSuggestionProducer
import com.faire.proto.carts.GetBrandCartPreviewsListResponse
import com.faire.retailers.insider.producers.CartsBrandInsiderBenefitsProducer
import com.faire.retailers.insider.producers.FreeShippingStatusProducer
import com.faire.shipments.producers.GuaranteedShippingCostsEstimateProducer
import com.faire.shipments.producers.GuaranteedShippingCostsEstimateRequestProducer

@TagProductArea(ProductArea.CART)
@ProducerGraph
@CartFetcherExecutor
@Dependency(ActionScopedCurrencyUnitProducer::class, CurrentUser::class)
@Dependency(ActiveCartPromoStatusesProducer::class)
@Dependency(AugmentedCartCollaboratorsProducer::class)
@Dependency(AutoCapitalizationProducer::class)
@Dependency(AutoRemovedCartItemTokenProducer::class, AutoRemovedCartItems::class)
@Dependency(BackInStockNotificationStatusProducer::class)
@Dependency(BadgeListProducer::class)
@Dependency(BrandCartCheckoutBlockedReasonProducer::class)
@Dependency(BrandCartCheckoutDisclaimerProducer::class, BrandCartCheckoutDisclaimer::class)
@Dependency(BrandCartCheckoutTooltipProducer::class)
@Dependency(BrandCartDetailsComparisonProducer::class, BrandCartDetailsComparisonCompleted::class)
@Dependency(BrandCartMinimumFieldsProducer::class)
@Dependency(BrandCartPreviewDiscountedTotalsProducer::class)
@Dependency(BrandCartPreviewProducer::class)
@Dependency(BrandCartPromoDescriptionProducer::class)
@Dependency(BrandCartReviewRequestProducer::class, BrandCartReviewRequests::class)
@Dependency(BrandCartReviewsProducer::class)
@Dependency(BrandCartV2Producer::class)
@Dependency(BrandCatalogPromoCollectionsProducer::class)
@Dependency(BrandExclusivityRestrictionsProducer::class, BrandsBlockedByExclusivity::class)
@Dependency(BrandPromoCollectionFilteringServiceRetailerProducer::class)
@Dependency(BrandPromoDescriptionsRetailerProducer::class)
@Dependency(BrandRestrictionsProducer::class)
@Dependency(BrandStatsProducer::class)
@Dependency(BrandTokensProducer::class)
@Dependency(BrandVolumeDiscountsProducer::class)
@Dependency(CachedFilterSectionsProducer::class)
@Dependency(CachingFilterSectionsProducer::class)
@Dependency(CartAggregatorsProducer::class)
@Dependency(CartCollaboratorsProducer::class)
@Dependency(CartItemAvailabilityComposite::class)
@Dependency(CartItemDisplayProductProducer::class)
@Dependency(CartItemIssueReasonsProducer::class)
@Dependency(CartItemV2Producer::class)
@Dependency(CartItemsForAvailabilityCheckProducer::class)
@Dependency(CartItemsV2ByTokenProducer::class)
@Dependency(CartItemsV2WithCartItemUpdatesProducer::class, WithCartItemUpdates::class)
@Dependency(CartProductImageCandidatesProducer::class)
@Dependency(CartPromoAlertBannerProducer::class, PromoAlertBanner::class)
@Dependency(CartPromoStatusProducer::class)
@Dependency(CartsBanditMergedProductContentSuggestionsProducer::class)
@Dependency(CartsBrandInsiderBenefitsProducer::class)
@Dependency(CartsFaireFundedPromoProducer::class)
@Dependency(CheckoutableBrandCartsComposite::class, CheckoutableBrandCarts::class)
@Dependency(CompositeBrandCartsProducer::class)
@Dependency(CompositeBrandMinimumsProducer::class)
@Dependency(CompositeCartBrandInsiderBenefitsProducer::class)
@Dependency(ComputedBrandCartDetailsProducer::class, ComputedBrandCartDetails::class)
@Dependency(DdpAdjustedApplicableBenefitsByBrandProducer::class, DdpAdjustedApplicableBenefitsByBrand::class)
@Dependency(DdpWhitelistedByBrandTokenProducer::class, DdpWhitelistedByBrandToken::class)
@Dependency(DisclaimersProducer::class)
@Dependency(EditedCartItemTokensProducer::class, EditedCartItemTokens::class)
@Dependency(EditedShipmentKeysProducer::class)
@Dependency(FilterAggregationsProducer::class, FilterAggregations::class)
@Dependency(FilterArgumentsProducer::class)
@Dependency(FilteredTaxonomyNamesProducer::class)
@Dependency(FreeShippingStatusProducer::class)
@Dependency(GetBrandCartPreviewsListResponseProducer::class)
@Dependency(GuaranteedShippingCostsEstimateProducer::class)
@Dependency(GuaranteedShippingCostsEstimateRequestProducer::class)
@Dependency(HasInsiderWaivingThresholdOfferProducer::class, HasInsiderWaivedThresholdOffer::class)
@Dependency(InsiderFreeShippingReasonsProducer::class)
@Dependency(InsiderInformationMessageProducer::class)
@Dependency(InsiderTrialCartBannerProducer::class, InsiderTrialCartBanner::class)
@Dependency(IsEligibleForInsiderTrackingProducer::class, IsEligibleForInsiderTracking::class)
@Dependency(IsFbfBenefitsRetailerProducer::class, IsFbfBenefitsRetailer::class)
@Dependency(IsOnSaleCartPrioritizationEnabledProducer::class, IsOnSaleCartPrioritizationEnabled::class)
@Dependency(LocaleKeyProducer::class, CurrentUser::class)
@Dependency(OpenSizingStyleKeysProducer::class)
@Dependency(PartitionedCartItemsV2Producer::class)
@Dependency(PersistedBrandCartDetailsProducer::class, PersistedBrandCartDetails::class)
@Dependency(ProductContentDecisionProducer::class)
@Dependency(ProductContentSuggestionProducer::class, RawListingQualitySuggestions::class)
@Dependency(ProductsByRenderingConfigProducer::class)
@Dependency(PromoPrioritizedPaginatedBrandCartsProducer::class)
@Dependency(ResolvedRetailerShipToAddressProducer::class)
@Dependency(RetailerCoachCartBannerProducer::class)
@Dependency(RetailerProducer::class)
@Dependency(RetailerRestrictionsProducer::class)
@Dependency(SessionCanPlaceOrderProducer::class, UserSessionCanPlaceOrder::class)
@Dependency(SessionDataProducer::class)
@Dependency(ShipmentGroupsProducer::class)
@Dependency(ShouldReturnCollaboratorsInfoProducer::class, ShouldReturnCollaboratorsInfo::class)
@Dependency(ShowVerticalImageryProducer::class, ShowVerticalImagery::class)
@Dependency(SupportsGuaranteedShippingProducer::class, SupportsGuaranteedShipping::class)
@Dependency(UnavailableCartItemUpdatesProducer::class)
internal interface GetBrandCartPreviewsListResponseProducerGraph : Producer {
    @Produces
    fun produce(
        cartRetailer: CartRetailer,
        validatedGetCartRequest: ValidatedGetCartRequest,
        @ShouldIncludeEmptyBrandCarts includeEmptyBrandCarts: Boolean = false,
        @BrandCartDetailsDiscrepancyCheck discrepancyCheckMode: BrandCartDetailsDiscrepancyCheckConfig,
    ): GetBrandCartPreviewsListResponse
}
