package com.faire.layout_compiler.brand_tiles.producers

import com.faire.brand.reviews.BrandReviewSummariesProducer
import com.faire.brand.reviews.ShouldComputeBrandRatings
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.ActionScopedCurrencyUnitProducer
import com.faire.core.session.CurrentUser
import com.faire.core.session.SessionDataProducer
import com.faire.enrichment.brands.producers.BrandInsiderBenefitsProducer
import com.faire.enrichment.brands.producers.BrandMinimumOrderAmountProducer
import com.faire.enrichment.brands.producers.DisplayableBrandMinimumOrderAmountByBrandToken
import com.faire.enrichment.brands.producers.DisplayableBrandMinimumOrderAmountProducer
import com.faire.enrichment.brands.producers.InsiderLabelsProducer
import com.faire.enrichment.brands.producers.InsiderLabelsProducer.ForInsiderBenefitServiceRetailer
import com.faire.enrichment.products.producers.DedupFreeShipping
import com.faire.enrichment.products.producers.DedupeFreeShippingForTileProducer
import com.faire.enrichment.products.producers.FaireSourceLabelProducer
import com.faire.enrichment.products.producers.FormattedBrandReviewRatingProducer
import com.faire.enrichment.products.producers.FreeShippingReasonsProducer
import com.faire.enrichment.products.producers.LeanProductTileProducer.PromotionalBrands
import com.faire.enrichment.products.producers.RenderingConfigContext
import com.faire.enrichment.products.producers.VisibleFaireSourceLabelProducer
import com.faire.enrichment.products.producers.VisibleFaireSourceLabelsByBrandToken
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.LayoutEnrichmentExecutor
import com.faire.layout_compiler.brand_tiles.producers.BrandTileImpressionIdProducer.BrandTilesWithoutImpressionIds
import com.faire.layout_compiler.brand_tiles.producers.BrandTokenForBrandTileProducer.BrandTokensForBrandTiles
import com.faire.layout_compiler.brand_tiles.producers.FollowedBrandsProducer.FollowedBrands
import com.faire.layout_compiler.brand_tiles.producers.IncludeProductPromoFallback
import com.faire.layout_compiler.brand_tiles.producers.MarketListButtonStatesProducer
import com.faire.layout_compiler.product_tiles.adapters.BrandMinimumRetailerProducer
import com.faire.layout_compiler.product_tiles.adapters.BrandPromoDescriptionsRetailerProducer
import com.faire.layout_compiler.product_tiles.adapters.EnrichmentBrandProducer
import com.faire.layout_compiler.product_tiles.adapters.FreeShippingServiceBrandsProducer
import com.faire.layout_compiler.product_tiles.adapters.FreeShippingServiceRetailerProducer
import com.faire.layout_compiler.product_tiles.adapters.InsiderBenefitServiceRetailerProducer
import com.faire.layout_compiler.product_tiles.adapters.InsiderBenefitsFetcherBrandsProducer
import com.faire.layout_compiler.product_tiles.producers.BrandsHighlightedForEventProducer
import com.faire.layout_compiler.product_tiles.producers.InsiderRetailerMilestoneProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutCatalogPromoCollectionsProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutFaireFundedPromoProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutRetailerProducer
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.Produces
import com.faire.proto.data.BrandTile
import com.faire.proto.layout.LayoutBrand
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder.Companion.InsiderLabelSurface
import java.time.Duration

@ProducerGraph
@TagProductArea(ProductArea.BRAND_TILE)
@LayoutEnrichmentExecutor
@Dependency(ActionScopedCurrencyUnitProducer::class, CurrentUser::class)
@Dependency(BrandInsiderBenefitsProducer::class)
@Dependency(BrandMinimumOrderAmountProducer::class)
@Dependency(BrandMinimumRetailerProducer::class)
@Dependency(BrandPromoDescriptionsRetailerProducer::class)
@Dependency(BrandReviewSummariesProducer::class)
@Dependency(BrandTileImpressionIdProducer::class)
@Dependency(BrandTileProducer::class, BrandTilesWithoutImpressionIds::class)
@Dependency(BrandTokenForBrandTileProducer::class)
@Dependency(BrandsHighlightedForEventProducer::class, PromotionalBrands::class)
@Dependency(DedupeFreeShippingForTileProducer::class, DedupFreeShipping::class)
@Dependency(DisplayableBrandMinimumOrderAmountProducer::class, DisplayableBrandMinimumOrderAmountByBrandToken::class)
@Dependency(EnrichmentBrandProducer::class)
@Dependency(FaireSourceLabelProducer::class)
@Dependency(FollowedBrandsProducer::class, FollowedBrands::class)
@Dependency(FormattedBrandReviewRatingProducer::class)
@Dependency(FreeShippingReasonsProducer::class)
@Dependency(FreeShippingServiceBrandsProducer::class)
@Dependency(FreeShippingServiceRetailerProducer::class)
@Dependency(InsiderBenefitServiceRetailerProducer::class)
@Dependency(InsiderBenefitsFetcherBrandsProducer::class)
@Dependency(InsiderLabelsProducer::class)
@Dependency(InsiderRetailerMilestoneProducer::class, ForInsiderBenefitServiceRetailer::class)
@Dependency(LayoutCatalogPromoCollectionsProducer::class)
@Dependency(LayoutFaireFundedPromoProducer::class)
@Dependency(LayoutRetailerProducer::class)
@Dependency(MarketListButtonStatesProducer::class)
@Dependency(SessionDataProducer::class)
@Dependency(VisibleFaireSourceLabelProducer::class, VisibleFaireSourceLabelsByBrandToken::class)
internal interface LayoutBrandTileProducerGraph : Producer {
    @Produces
    fun produce(
        brands: List<LayoutBrand>,
        @BrandTokensForBrandTiles brandTokens: Set<Token<BRAND>>,
        @ShouldComputeBrandRatings shouldComputeBrandRatings: Boolean,
        displayPage: ComponentDisplayPage,
        renderingConfigContext: RenderingConfigContext? = null,
        insiderLabelSurface: InsiderLabelSurface = InsiderLabelSurface.TILES,
        containerStyle: BrandTile.ContainerStyle = BrandTile.ContainerStyle.DEFAULT,
        @IncludeProductPromoFallback includeProductPromoFallback: Boolean = false,
    ): Map<Token<BRAND>, BrandTile>

    override val timeout: Duration?
        get() = Duration.ofSeconds(5)
}
