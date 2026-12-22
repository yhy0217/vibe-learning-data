package com.faire.layout_compiler.product_tiles

import com.faire.brand.reviews.BrandReviewSummariesProducer
import com.faire.brand.reviews.ShouldComputeBrandRatings
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.localization.producers.LocaleKeyProducer
import com.faire.core.session.ActionScopedCurrencyUnitProducer
import com.faire.core.session.CurrentUser
import com.faire.core.session.SessionDataProducer
import com.faire.enrichment.brands.producers.BrandInsiderBenefitsProducer
import com.faire.enrichment.brands.producers.BrandMinimumOrderAmountProducer
import com.faire.enrichment.brands.producers.InsiderLabelsProducer
import com.faire.enrichment.brands.producers.InsiderLabelsProducer.ForInsiderBenefitServiceRetailer
import com.faire.enrichment.products.producers.ApplicableProductContentSuggestionsProducer
import com.faire.enrichment.products.producers.AutoSwatchAssignmentSettingProducer
import com.faire.enrichment.products.producers.BadgeListProducer
import com.faire.enrichment.products.producers.BanditMergedProductContentSuggestionsProducer
import com.faire.enrichment.products.producers.BrandProductPromoPriceCalculatorProducer
import com.faire.enrichment.products.producers.BrandTokenByProductProducer
import com.faire.enrichment.products.producers.ContextProductTileImageOrientation
import com.faire.enrichment.products.producers.DedupFreeShipping
import com.faire.enrichment.products.producers.DedupeFreeShippingForTileProducer
import com.faire.enrichment.products.producers.DefaultIsVerticalInCatNavProducer
import com.faire.enrichment.products.producers.EnrichmentProductOptionProducer
import com.faire.enrichment.products.producers.FaireSourceLabelProducer
import com.faire.enrichment.products.producers.FormattedBrandReviewRatingProducer
import com.faire.enrichment.products.producers.FreeShippingReasonsProducer
import com.faire.enrichment.products.producers.IsApparelOrFootwearProducer
import com.faire.enrichment.products.producers.IsVerticalInCatNav
import com.faire.enrichment.products.producers.LayoutProductImageCandidatesProducer
import com.faire.enrichment.products.producers.LayoutProductToAutoSwatchProductProducer
import com.faire.enrichment.products.producers.LeanProductTileProducer
import com.faire.enrichment.products.producers.LeanProductTileProducer.BasedInCountry
import com.faire.enrichment.products.producers.LeanProductTileProducer.IncludeMarketBadge
import com.faire.enrichment.products.producers.LeanProductTileProducer.PromotionalBrands
import com.faire.enrichment.products.producers.OptionCountByVariationTypeAndSwatchPreviewImagesProducer
import com.faire.enrichment.products.producers.OptionsDetailsProducer
import com.faire.enrichment.products.producers.ProductAvailabilityInfoTextProducer
import com.faire.enrichment.products.producers.ProductBrandPromoProducer
import com.faire.enrichment.products.producers.ProductBrandPromoTextProducer
import com.faire.enrichment.products.producers.ProductContentDecisionProducer
import com.faire.enrichment.products.producers.ProductPromoPricesProducer
import com.faire.enrichment.products.producers.ProductTaxonomyTypeTokensProducer
import com.faire.enrichment.products.producers.ProductTileImageOrientationProducer
import com.faire.enrichment.products.producers.ProductTileInsiderLabelSurfaceProducer
import com.faire.enrichment.products.producers.ProductTileTagsProducer
import com.faire.enrichment.products.producers.ProductTokenToIsApparel
import com.faire.enrichment.products.producers.ProductVariationMapProducer
import com.faire.enrichment.products.producers.ProductsSellThroughRatesProducer
import com.faire.enrichment.products.producers.QuickAddAndCaseSizeTextProducer
import com.faire.enrichment.products.producers.RawListingQualitySuggestions
import com.faire.enrichment.products.producers.RenderingConfigContext
import com.faire.enrichment.products.producers.ResolvedProductTileImageOrientationProducer
import com.faire.enrichment.products.producers.SearchProductTileImageOrientation
import com.faire.enrichment.products.producers.SearchProductTileImageOrientationProducer
import com.faire.enrichment.products.producers.SettingsToAssignOnAnyProductViewProducer
import com.faire.enrichment.products.producers.SettingsToAssignOnProductViewProducer
import com.faire.enrichment.products.producers.ShowPreorderableByBrandProducer
import com.faire.enrichment.products.producers.SwatchesAndOptionsProducer
import com.faire.enrichment.products.producers.UserSessionLocationProducer
import com.faire.enrichment.products.producers.VisibleFaireSourceLabelProducer
import com.faire.enrichment.products.producers.VisibleFaireSourceLabelsByBrandToken
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_listing_quality.suggestion.LayoutProductContentSuggestionsProducer
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.product_tiles.adapters.BrandBasedInCountryProducer
import com.faire.layout_compiler.product_tiles.adapters.BrandMinimumRetailerProducer
import com.faire.layout_compiler.product_tiles.adapters.BrandProductPromoPriceCalculatorProductDataProducer
import com.faire.layout_compiler.product_tiles.adapters.BrandPromoDescriptionsRetailerProducer
import com.faire.layout_compiler.product_tiles.adapters.EnrichmentBrandProducer
import com.faire.layout_compiler.product_tiles.adapters.FreeShippingServiceBrandsProducer
import com.faire.layout_compiler.product_tiles.adapters.FreeShippingServiceRetailerProducer
import com.faire.layout_compiler.product_tiles.adapters.InsiderBenefitServiceRetailerProducer
import com.faire.layout_compiler.product_tiles.adapters.InsiderBenefitsFetcherBrandsProducer
import com.faire.layout_compiler.product_tiles.adapters.ProductPreorderabilityInfoProducer
import com.faire.layout_compiler.product_tiles.producers.BadgesServiceProductsProducer
import com.faire.layout_compiler.product_tiles.producers.BrandsHighlightedForEventProducer
import com.faire.layout_compiler.product_tiles.producers.CatalogPromoCollectionsProducer
import com.faire.layout_compiler.product_tiles.producers.EnhancedProductsProducer.InitialProducts
import com.faire.layout_compiler.product_tiles.producers.EnhancedProductsProducer.ProductsAlreadyEnhanced
import com.faire.layout_compiler.product_tiles.producers.InsiderRetailerMilestoneProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutBackInStockNotificationProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutBrandProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutBrandTokenProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutDebugAlignmentKeysProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutEnhancedProductsProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutFaireFundedPromoProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutLocalizedProductDataProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutPrepackDataProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutPrepackOptionAvailableInventoryProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutPrepackOptionAvailableInventoryProducer.ForPrePack
import com.faire.layout_compiler.product_tiles.producers.LayoutProductAutoCapitalizationValuesProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutProductTileVideoProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutQuickAddOptionAvailableInventoryProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutQuickAddOptionAvailableInventoryProducer.ForQuickAdd
import com.faire.layout_compiler.product_tiles.producers.LayoutQuickAddProductProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutRetailerProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutRpcProductImpressionIdsProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutRpcProductTileDataProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutWireProductProducer
import com.faire.layout_compiler.product_tiles.producers.PreorderableProductUtilsUserProducer
import com.faire.layout_compiler.product_tiles.producers.ProductPricingDataProducer
import com.faire.layout_compiler.product_tiles.producers.ProductTokenSetProducer
import com.faire.layout_compiler.product_tiles.producers.RetailerProductBoardTokensProducer
import com.faire.layout_compiler.product_tiles.producers.RpcEnrichmentProductProducer
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.RetrievalAndRankingDebugInfo
import com.faire.scope.LegacyRenderingConfig

@Dependency(ActionScopedCurrencyUnitProducer::class, CurrentUser::class)
@Dependency(ApplicableProductContentSuggestionsProducer::class)
@Dependency(AutoSwatchAssignmentSettingProducer::class)
@Dependency(BadgeListProducer::class)
@Dependency(BadgesServiceProductsProducer::class)
@Dependency(BanditMergedProductContentSuggestionsProducer::class)
@Dependency(BrandBasedInCountryProducer::class, BasedInCountry::class)
@Dependency(BrandInsiderBenefitsProducer::class)
@Dependency(BrandMinimumOrderAmountProducer::class)
@Dependency(BrandMinimumRetailerProducer::class)
@Dependency(BrandProductPromoPriceCalculatorProducer::class)
@Dependency(BrandProductPromoPriceCalculatorProductDataProducer::class)
@Dependency(BrandPromoDescriptionsRetailerProducer::class)
@Dependency(BrandReviewSummariesProducer::class)
@Dependency(BrandTokenByProductProducer::class)
@Dependency(BrandsHighlightedForEventProducer::class, PromotionalBrands::class)
@Dependency(CatalogPromoCollectionsProducer::class)
@Dependency(DedupeFreeShippingForTileProducer::class, DedupFreeShipping::class)
@Dependency(DefaultIsVerticalInCatNavProducer::class, IsVerticalInCatNav::class)
@Dependency(EnrichmentBrandProducer::class)
@Dependency(EnrichmentProductOptionProducer::class)
@Dependency(FaireSourceLabelProducer::class)
@Dependency(FormattedBrandReviewRatingProducer::class)
@Dependency(FreeShippingReasonsProducer::class)
@Dependency(FreeShippingServiceBrandsProducer::class)
@Dependency(FreeShippingServiceRetailerProducer::class)
@Dependency(InsiderBenefitServiceRetailerProducer::class)
@Dependency(InsiderBenefitsFetcherBrandsProducer::class)
@Dependency(InsiderLabelsProducer::class)
@Dependency(InsiderRetailerMilestoneProducer::class, ForInsiderBenefitServiceRetailer::class)
@Dependency(IsApparelOrFootwearProducer::class, ProductTokenToIsApparel::class)
@Dependency(LayoutBackInStockNotificationProducer::class)
@Dependency(LayoutBrandProducer::class)
@Dependency(LayoutBrandTokenProducer::class)
@Dependency(LayoutDebugAlignmentKeysProducer::class)
@Dependency(LayoutEnhancedProductsProducer::class)
@Dependency(LayoutFaireFundedPromoProducer::class)
@Dependency(LayoutLocalizedProductDataProducer::class)
@Dependency(LayoutPrepackDataProducer::class)
@Dependency(LayoutPrepackOptionAvailableInventoryProducer::class, ForPrePack::class)
@Dependency(LayoutProductAutoCapitalizationValuesProducer::class)
@Dependency(LayoutProductContentSuggestionsProducer::class, RawListingQualitySuggestions::class)
@Dependency(LayoutProductImageCandidatesProducer::class)
@Dependency(LayoutProductTileVideoProducer::class)
@Dependency(LayoutProductToAutoSwatchProductProducer::class)
@Dependency(LayoutQuickAddOptionAvailableInventoryProducer::class, ForQuickAdd::class)
@Dependency(LayoutQuickAddProductProducer::class)
@Dependency(LayoutRetailerProducer::class)
@Dependency(LayoutRpcProductImpressionIdsProducer::class)
@Dependency(LayoutRpcProductTileDataProducer::class)
@Dependency(LayoutWireProductProducer::class, InitialProducts::class)
@Dependency(LeanProductTileProducer::class)
@Dependency(LocaleKeyProducer::class)
@Dependency(OptionCountByVariationTypeAndSwatchPreviewImagesProducer::class)
@Dependency(OptionsDetailsProducer::class)
@Dependency(PreorderableProductUtilsUserProducer::class)
@Dependency(ProductAvailabilityInfoTextProducer::class)
@Dependency(ProductBrandPromoProducer::class)
@Dependency(ProductBrandPromoTextProducer::class)
@Dependency(ProductContentDecisionProducer::class)
@Dependency(ProductPreorderabilityInfoProducer::class)
@Dependency(ProductPricingDataProducer::class)
@Dependency(ProductPromoPricesProducer::class)
@Dependency(ProductTaxonomyTypeTokensProducer::class)
@Dependency(ProductTileImageOrientationProducer::class, ContextProductTileImageOrientation::class)
@Dependency(ProductTileInsiderLabelSurfaceProducer::class)
@Dependency(ProductTileTagsProducer::class)
@Dependency(ProductTokenSetProducer::class)
@Dependency(ProductVariationMapProducer::class)
@Dependency(ProductsSellThroughRatesProducer::class)
@Dependency(QuickAddAndCaseSizeTextProducer::class)
@Dependency(ResolvedProductTileImageOrientationProducer::class)
@Dependency(RetailerProductBoardTokensProducer::class)
@Dependency(RpcEnrichmentProductProducer::class)
@Dependency(SearchProductTileImageOrientationProducer::class, SearchProductTileImageOrientation::class)
@Dependency(SessionDataProducer::class)
@Dependency(SettingsToAssignOnAnyProductViewProducer::class)
@Dependency(SettingsToAssignOnProductViewProducer::class)
@Dependency(ShowPreorderableByBrandProducer::class)
@Dependency(SwatchesAndOptionsProducer::class)
@Dependency(UserSessionLocationProducer::class)
@Dependency(VisibleFaireSourceLabelProducer::class, VisibleFaireSourceLabelsByBrandToken::class)
internal interface LayoutRpcCompositeProductTileDataProducer : Producer {
    @Produces
    fun produce(
        @ProductsAlreadyEnhanced productsAlreadyEnhanced: Boolean,
        productTokens: List<Token<PRODUCT>>,
        productsByRenderingConfig: Map<LegacyRenderingConfig, List<Token<PRODUCT>>>,
        renderingConfigContext: RenderingConfigContext? = null,
        retrievalAndRankingDebugInfo: RetrievalAndRankingDebugInfo?,
        @ShouldComputeBrandRatings shouldComputeBrandRatings: Boolean,
        @IncludeMarketBadge shouldIncludeMarketBadge: Boolean,
        products: List<ProductForEnrichment>,
        // if providedLayoutEntities is provided, the graph will use them and ignore loading products or brands
        providedLayoutEntities: ProvidedLayoutEntities? = null,
    ): Map<LegacyRenderingConfig, List<ProductTileData>>
}
