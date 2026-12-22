package com.faire.carts.producers

import com.faire.badges.producers.ProductsByRenderingConfigProducer
import com.faire.brand.promos.producers.BrandCatalogPromoCollectionsProducer
import com.faire.brand.promos.producers.BrandPromoCollectionFilteringServiceRetailerProducer
import com.faire.brand.promos.producers.CartsFaireFundedPromoProducer
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.availability.CartItemAvailabilityComposite
import com.faire.carts.availability.CartItemsForAvailabilityCheckProducer
import com.faire.carts.availability.UnavailableCartItemUpdatesProducer
import com.faire.carts.filter_sections.producers.FilterArgumentsProducer
import com.faire.carts.producers.BrandCartsProducer.ShouldIncludeEmptyBrandCarts
import com.faire.carts.producers.qualifiers.AugmentedBrandCarts
import com.faire.carts.producers.qualifiers.AutoRemovedCartItems
import com.faire.carts.producers.qualifiers.BrandCartCheckoutDisclaimer
import com.faire.carts.producers.qualifiers.BrandCartReviewRequests
import com.faire.carts.producers.qualifiers.BrandsBlockedByExclusivity
import com.faire.carts.producers.qualifiers.CheckoutableBrandCarts
import com.faire.carts.producers.qualifiers.DdpAdjustedApplicableBenefitsByBrand
import com.faire.carts.producers.qualifiers.DdpWhitelistedByBrandToken
import com.faire.carts.producers.qualifiers.EditedCartItemTokens
import com.faire.carts.producers.qualifiers.HasInsiderWaivedThresholdOffer
import com.faire.carts.producers.qualifiers.InsiderNuxToastMessages
import com.faire.carts.producers.qualifiers.IsEligibleForInsiderTracking
import com.faire.carts.producers.qualifiers.IsFbfBenefitsRetailer
import com.faire.carts.producers.qualifiers.RequestedShipDates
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
import com.faire.enrichment.products.producers.BrandProductPromoPriceCalculatorProducer
import com.faire.enrichment.products.producers.ProductContentDecisionProducer
import com.faire.enrichment.products.producers.RawListingQualitySuggestions
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.Produces
import com.faire.product.producers.ProductContentSuggestionProducer
import com.faire.promos.BrandPromoProductDataProducer
import com.faire.retailers.insider.producers.FreeShippingStatusProducer
import com.faire.shipments.producers.GuaranteedShippingCostsEstimateProducer
import com.faire.shipments.producers.GuaranteedShippingCostsEstimateRequestProducer

@TagProductArea(ProductArea.CART)
@ProducerGraph
@CartUpdateExecutor
@Dependency(ActionScopedCurrencyUnitProducer::class, CurrentUser::class)
@Dependency(AugmentedBrandCartV2Producer::class, AugmentedBrandCarts::class)
@Dependency(AugmentedCartCollaboratorsProducer::class)
@Dependency(AugmentedCartItemsProducer::class)
@Dependency(AutoCapitalizationProducer::class)
@Dependency(AutoRemovedCartItemTokenProducer::class, AutoRemovedCartItems::class)
@Dependency(BackInStockNotificationStatusProducer::class)
@Dependency(BadgeListProducer::class)
@Dependency(BrandCartCheckoutBlockedReasonProducer::class)
@Dependency(BrandCartCheckoutDisclaimerProducer::class, BrandCartCheckoutDisclaimer::class)
@Dependency(BrandCartMinimumFieldsProducer::class)
@Dependency(BrandCartReviewRequestProducer::class, BrandCartReviewRequests::class)
@Dependency(BrandCartReviewsProducer::class)
@Dependency(BrandCartV2Producer::class)
@Dependency(BrandCartsProducer::class)
@Dependency(BrandCatalogPromoCollectionsProducer::class)
@Dependency(BrandExclusivityRestrictionsProducer::class, BrandsBlockedByExclusivity::class)
@Dependency(BrandProductPromoPriceCalculatorProducer::class)
@Dependency(BrandPromoCollectionFilteringServiceRetailerProducer::class)
@Dependency(BrandPromoProductDataProducer::class)
@Dependency(BrandRestrictionsProducer::class)
@Dependency(BrandStatsProducer::class)
@Dependency(BrandTokensProducer::class)
@Dependency(BrandVolumeDiscountsProducer::class)
@Dependency(CartBrandsProducer::class)
@Dependency(CartCollaboratorsProducer::class)
@Dependency(CartInformationProducer::class)
@Dependency(CartItemAvailabilityComposite::class)
@Dependency(CartItemDisplayProductProducer::class)
@Dependency(CartItemIssueReasonsProducer::class)
@Dependency(CartItemV2Producer::class)
@Dependency(CartItemsForAvailabilityCheckProducer::class)
@Dependency(CartItemsV2ByTokenProducer::class)
@Dependency(CartItemsV2WithCartItemUpdatesProducer::class, WithCartItemUpdates::class)
@Dependency(CartProductImageCandidatesProducer::class)
@Dependency(CartProductLeadTimeOverridesProducer::class)
@Dependency(CartProductOptionsProducer::class)
@Dependency(CartProductsProducer::class)
@Dependency(CartPromoStatusProducer::class)
@Dependency(CartStatsProducer::class)
@Dependency(CartsBanditMergedProductContentSuggestionsProducer::class)
@Dependency(CartsFaireFundedPromoProducer::class)
@Dependency(CheckoutableBrandCartsComposite::class, CheckoutableBrandCarts::class)
@Dependency(CompositeBrandMinimumsProducer::class)
@Dependency(CompositeCartBrandInsiderBenefitsProducer::class)
@Dependency(CompositeCartItemsWithoutProductFieldsProducer::class)
@Dependency(DdpAdjustedApplicableBenefitsByBrandProducer::class, DdpAdjustedApplicableBenefitsByBrand::class)
@Dependency(DdpWhitelistedByBrandTokenProducer::class, DdpWhitelistedByBrandToken::class)
@Dependency(DisclaimersProducer::class)
@Dependency(EditedCartItemTokensProducer::class, EditedCartItemTokens::class)
@Dependency(EditedShipmentKeysProducer::class)
@Dependency(FilterArgumentsProducer::class)
@Dependency(FilteredTaxonomyNamesProducer::class)
@Dependency(FreeShippingStatusProducer::class)
@Dependency(GuaranteedShippingCostsEstimateProducer::class)
@Dependency(GuaranteedShippingCostsEstimateRequestProducer::class)
@Dependency(HasInsiderWaivingThresholdOfferProducer::class, HasInsiderWaivedThresholdOffer::class)
@Dependency(InsiderFreeShippingReasonsProducer::class)
@Dependency(InsiderInformationMessageProducer::class)
@Dependency(InsiderNuxToastMessageProducer::class, InsiderNuxToastMessages::class)
@Dependency(IsEligibleForInsiderTrackingProducer::class, IsEligibleForInsiderTracking::class)
@Dependency(IsFbfBenefitsRetailerProducer::class, IsFbfBenefitsRetailer::class)
@Dependency(LocaleKeyProducer::class, CurrentUser::class)
@Dependency(NoopAutoResolvedCartItemsWithoutProductFields::class)
@Dependency(OpenSizingStyleKeysProducer::class)
@Dependency(PaginatedBrandCartsProducer::class)
@Dependency(PartitionedCartItemsV2Producer::class)
@Dependency(ProductBrandPromoProducer::class)
@Dependency(ProductContentDecisionProducer::class)
@Dependency(ProductContentSuggestionProducer::class, RawListingQualitySuggestions::class)
@Dependency(ProductsByRenderingConfigProducer::class)
@Dependency(RequestedShipDatesProducer::class, RequestedShipDates::class)
@Dependency(ResolvedRetailerShipToAddressProducer::class)
@Dependency(RetailerProducer::class)
@Dependency(RetailerRestrictionsProducer::class)
@Dependency(SessionCanPlaceOrderProducer::class, UserSessionCanPlaceOrder::class)
@Dependency(SessionDataProducer::class)
@Dependency(ShipmentGroupsProducer::class)
@Dependency(ShouldReturnCollaboratorsInfoProducer::class, ShouldReturnCollaboratorsInfo::class)
@Dependency(ShowVerticalImageryProducer::class, ShowVerticalImagery::class)
@Dependency(SupportsGuaranteedShippingProducer::class, SupportsGuaranteedShipping::class)
@Dependency(UnavailableCartItemUpdatesProducer::class)
@Dependency(UpdatedShipmentGroupsProducer::class)
internal interface CartUpdateResponseGraph : Producer {
    @Produces
    fun produces(
        cartRetailer: CartRetailer,
        validatedGetCartRequest: ValidatedGetCartRequest,
        @ShouldIncludeEmptyBrandCarts includeEmptyBrandCarts: Boolean,
    ): CartInformationProducer.CartInformation
}
