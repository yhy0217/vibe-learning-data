package com.faire.product_detail_page.producers

import com.faire.brand.promos.producers.BrandCatalogPromoCollectionsProducer
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.localization.producers.LocaleKeyProducer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.NullableSessionDataProducer
import com.faire.core.session.SessionDataProducer
import com.faire.enrichment.products.producers.AutoSwatchAssignmentSettingProducer
import com.faire.enrichment.products.producers.BrandProductPromoPriceCalculatorProducer
import com.faire.enrichment.products.producers.ProductBrandPromoProducer
import com.faire.enrichment.products.producers.ProductContentDecisionProducer
import com.faire.enrichment.products.producers.RawListingQualitySuggestions
import com.faire.pdp.producers.ClientRendersVerticalImagery
import com.faire.pdp.producers.ClientRendersVerticalImageryProducer
import com.faire.pdp.producers.ShouldRedactTariffCodes
import com.faire.pdp.producers.ShouldRedactTariffCodesProducer
import com.faire.pdp.producers.brand_promos.PdpBrandPromoProductDataProducer
import com.faire.pdp.producers.suggested_orders.ProductPageRequestId
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersProductViewProducer
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersSectionProducer
import com.faire.pdp.producers.suggested_orders.VariantUpsellRankingProducer
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.ProducerGraphExecutorQualifier
import com.faire.producers.api.Produces
import com.faire.product.BrandImprovedCustomizationFieldsEnabledProducer
import com.faire.product_detail_page.producers.qualifiers.BrandPublishedProductCount
import com.faire.product_detail_page.producers.qualifiers.BrandSizeChart
import com.faire.product_detail_page.producers.qualifiers.EstimatedGetByDateRangeFormatted
import com.faire.product_detail_page.producers.qualifiers.HidePreorderableProduct
import com.faire.product_detail_page.producers.qualifiers.IsFoodAndBeverageProduct
import com.faire.product_detail_page.producers.qualifiers.IsHighlightedProductForPromotionalEvent
import com.faire.product_detail_page.producers.qualifiers.IsMidPricePointBrandApparelProduct
import com.faire.product_detail_page.producers.qualifiers.IsProductEligibleForVerticalImagery
import com.faire.product_detail_page.producers.qualifiers.PdpBrandIsApparel
import com.faire.product_detail_page.producers.qualifiers.PdpBrandMinimumOrderAmount
import com.faire.product_detail_page.producers.qualifiers.ProductExclusivityMessage
import com.faire.product_detail_page.producers.qualifiers.ProductFirstOrderBenefitPromoMessage
import com.faire.product_detail_page.producers.qualifiers.ProductFreeReturnsMessage
import com.faire.product_detail_page.producers.qualifiers.ProductRestrictionMessages
import com.faire.product_detail_page.producers.qualifiers.ProductShippingMessages
import com.faire.product_detail_page.producers.qualifiers.RetailerHasActiveExclusivityBrands
import com.faire.product_detail_page.producers.qualifiers.ShippingSectionHeader
import com.faire.product_detail_page.producers.qualifiers.SkipExclusivityComputation
import com.faire.product_detail_page.producers.qualifiers.TrialNuxBanner
import com.faire.product_detail_page.producers.qualifiers.UgcTranslationRedactedProductPageResponse
import com.faire.product_detail_page.producers.qualifiers.UnredactedProductPageResponse
import com.faire.proto.data.ProductPageResponse
import jakarta.inject.Qualifier

/**
 * The `/product-detail-page` producer graph, assembled by [LayoutProductPageResponseProducer] and redacted at
 * the terminal edge by [ProductUgcTranslationRedactorProducer] then [RedactedProductPageResponseProducer].
 *
 * Ported from the monolith's `ProductPageResponseProducerGraph` and kept in the same shape so the two can be
 * diffed: same producers, same qualifiers, sorted the same way. Where the monolith depends on
 * `RetailerBrandsExclusivityInformationProducerGraph` and its single-brand adapter, this depends on
 * [ExclusivityAgreementStateProducerGraph]: [ProductExclusivityMessageProducer] is the only consumer here, and it
 * needs only the state, not the rest of the monolith's exclusivity information.
 */
@ProducerGraph
@TagProductArea(ProductArea.PRODUCT_PAGE)
@LayoutProductPageResponseExecutor
@Dependency(AutoSwatchAssignmentSettingProducer::class)
@Dependency(BaseProductProducer::class)
@Dependency(BrandActivePromosProducer::class)
@Dependency(BrandCatalogPromoCollectionsProducer::class)
@Dependency(BrandImprovedCustomizationFieldsEnabledProducer::class)
@Dependency(BrandProducer::class)
@Dependency(BrandProductPromoPriceCalculatorProducer::class)
@Dependency(BrandPromoCollectionFilteringServiceRetailerProducer::class)
@Dependency(BrandPublishedProductCountProducer::class, BrandPublishedProductCount::class)
@Dependency(BrandSampleProgramProducer::class)
@Dependency(BrandSizeChartProducer::class, BrandSizeChart::class)
@Dependency(BrandTokenProducer::class)
@Dependency(CategorySpecificInfoProducer::class)
@Dependency(ClientRendersVerticalImageryProducer::class, ClientRendersVerticalImagery::class)
@Dependency(EnhancedProductProducer::class)
@Dependency(EstimatedGetByDateRangeFormattedProducer::class, EstimatedGetByDateRangeFormatted::class)
@Dependency(ExclusivityAgreementStateProducerGraph::class)
@Dependency(FaireFundedPromosProducer::class)
@Dependency(FeaturedPromotionalEventProducer::class)
@Dependency(FulfilledByFaireBenefitsTypeProducer::class)
@Dependency(ImportShipmentInfoContextProducer::class)
@Dependency(ImportShipmentInfoProducer::class)
@Dependency(IsFoodAndBeverageProductProducer::class, IsFoodAndBeverageProduct::class)
@Dependency(IsHighlightedProductForPromotionalEventProducer::class, IsHighlightedProductForPromotionalEvent::class)
@Dependency(IsMidPricePointBrandApparelProductProducer::class, IsMidPricePointBrandApparelProduct::class)
@Dependency(IsProductEligibleForVerticalImageryProducer::class, IsProductEligibleForVerticalImagery::class)
@Dependency(LayoutBrandToBrandProducer::class)
@Dependency(LayoutProductPageResponseProducer::class, UnredactedProductPageResponse::class)
@Dependency(LayoutRetailerToRetailerProducer::class)
@Dependency(ListingQualitySettingsToAssignProducer::class)
@Dependency(LocaleKeyProducer::class)
@Dependency(NextOrActivePromotionalEventProducer::class)
@Dependency(NullableSessionDataProducer::class)
@Dependency(OnDemandTranslatedDescriptionProducer::class)
@Dependency(PdpApplicableProductContentSuggestionsProducer::class)
@Dependency(PdpBanditMergedProductContentSuggestionsProducer::class)
@Dependency(PdpBrandIsApparelProducer::class, PdpBrandIsApparel::class)
@Dependency(PdpBrandMinimumOrderAmountProducer::class, PdpBrandMinimumOrderAmount::class)
@Dependency(PdpBrandPromoProductDataProducer::class)
@Dependency(PdpBrandReviewSummaryProducer::class)
@Dependency(PdpProductContentSuggestionsProducer::class, RawListingQualitySuggestions::class)
@Dependency(PdpProductImageCandidatesProducer::class)
@Dependency(PdpShippingInformationProducer::class)
@Dependency(PrepacksProducer::class)
@Dependency(ProductApiExceptionProducer::class)
@Dependency(ProductAttributeTagsProducer::class)
@Dependency(ProductAutoCapitalizationValuesProducer::class)
@Dependency(ProductBadgesProducer::class)
@Dependency(ProductBoardTokensProducer::class)
@Dependency(ProductBrandPromoProducer::class)
@Dependency(ProductContentDecisionProducer::class)
@Dependency(ProductCustomizationsProducer::class)
@Dependency(ProductDisclaimersProducer::class)
@Dependency(ProductExclusivityMessageProducer::class, ProductExclusivityMessage::class)
@Dependency(ProductFirstOrderBenefitPromoMessageProducer::class, ProductFirstOrderBenefitPromoMessage::class)
@Dependency(ProductFreeReturnsMessageProducer::class, ProductFreeReturnsMessage::class)
@Dependency(ProductHeaderTagBadgeSlotsProducer::class)
@Dependency(ProductInfoTextsProducer::class)
@Dependency(ProductInformationSectionGroupsProducer::class)
@Dependency(ProductLeadTimeOverrideProducer::class)
@Dependency(ProductMaxOptionPriceProducer::class)
@Dependency(ProductMetafieldsProducer::class)
@Dependency(ProductOptionsProducer::class)
@Dependency(ProductOrderHistoryProducer::class)
@Dependency(ProductPageSettingsToAssignOnViewProducer::class)
@Dependency(ProductPrepackSettingsProducer::class)
@Dependency(ProductPrepacksProducer::class)
@Dependency(ProductProducer::class)
@Dependency(ProductPurchaseInformationProducer::class)
@Dependency(ProductRestrictionMessagesProducer::class, ProductRestrictionMessages::class)
@Dependency(ProductSellThroughRateProducer::class)
@Dependency(ProductShippingMessagesProducer::class, ProductShippingMessages::class)
@Dependency(ProductTaxonomyAttributeValuesProducer::class)
@Dependency(ProductToAutoSwatchProductProducer::class)
@Dependency(ProductUgcTranslationRedactorProducer::class, UgcTranslationRedactedProductPageResponse::class)
@Dependency(ProductVideosProducer::class)
@Dependency(ProductVisualsProducer::class)
@Dependency(PromotionalEventBrandPromotionsProducer::class)
@Dependency(RedactedProductPageResponseProducer::class)
@Dependency(RetailerCartQuantitiesProducer::class)
@Dependency(RetailerCountryProducer::class)
@Dependency(RetailerHasActiveExclusivityBrandsProducer::class, RetailerHasActiveExclusivityBrands::class)
@Dependency(RetailerPosOnHandProducer::class)
@Dependency(RetailerProducer::class)
@Dependency(RetailerShipToAddressProducer::class)
@Dependency(SessionDataProducer::class)
@Dependency(ShippingSectionHeaderTextProducer::class, ShippingSectionHeader::class)
@Dependency(ShippingTimeEstimateProducer::class)
@Dependency(ShouldHidePreorderableProductProducer::class, HidePreorderableProduct::class)
@Dependency(ShouldRedactTariffCodesProducer::class, ShouldRedactTariffCodes::class)
@Dependency(ShouldSkipExclusivityComputationsProducer::class, SkipExclusivityComputation::class)
@Dependency(SingleBrandTokenToSetProducer::class)
@Dependency(SuggestedOrdersProductViewProducer::class)
@Dependency(SuggestedOrdersSectionProducer::class)
@Dependency(TaxonomyAttributesProducer::class)
@Dependency(TesterPricesProducer::class)
@Dependency(TrialNuxBannerProducer::class, TrialNuxBanner::class)
@Dependency(VariantUpsellRankingProducer::class)
@Dependency(VerifiedPriceBadgeProducer::class)
@Dependency(VolumePricingDataProducer::class)
internal interface LayoutProductPageResponseProducerGraph : Producer {
    @Produces
    fun produce(
        productToken: Token<PRODUCT>,
        @ProductPageRequestId requestId: String,
    ): ProductPageResponse
}

@Qualifier
@ProducerGraphExecutorQualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS, AnnotationTarget.VALUE_PARAMETER)
internal annotation class LayoutProductPageResponseExecutor
