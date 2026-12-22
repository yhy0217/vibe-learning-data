package com.faire.layout_compiler.producers

import com.faire.brand.reviews.ShouldComputeBrandRatings
import com.faire.enrichment.products.producers.FaireSourceLabelProducer
import com.faire.enrichment.products.producers.LeanProductTileProducer.IncludeMarketBadge
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.brand_tiles.producers.BrandTileImpressionIdProducer.BrandTilesWithoutImpressionIds
import com.faire.layout_compiler.brand_tiles.producers.BrandTileProducer
import com.faire.layout_compiler.brand_tiles.producers.BrandTokenForBrandTileProducer.BrandTokensForBrandTiles
import com.faire.layout_compiler.brand_tiles.producers.FollowedBrandsProducer
import com.faire.layout_compiler.brand_tiles.producers.FollowedBrandsProducer.FollowedBrands
import com.faire.layout_compiler.brand_tiles.producers.IncludeProductPromoFallback
import com.faire.layout_compiler.brand_tiles.producers.LayoutCompilerContextRenderingConfigContextProducer
import com.faire.layout_compiler.brand_tiles.producers.MarketListButtonStatesProducer
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.producers.AdjustedRecommenderDataProducer.AdjustedRecommenderData
import com.faire.layout_compiler.producers.CalculatedRecommenderDataProducer.CalculatedRecommenderData
import com.faire.layout_compiler.producers.ComponentRecommenderForCalculationProducer.ComponentRecommendersForCalculation
import com.faire.layout_compiler.producers.FilteredRecommenderDataProducer.FilteredRecommenderData
import com.faire.layout_compiler.producers.FinalUpdatedRecommenderDataProducer.FinalUpdatedRecommenderData
import com.faire.layout_compiler.producers.UpdatedRecommenderDataProducer.UpdatedRecommenderData
import com.faire.layout_compiler.product_tiles.LayoutRpcProductTileDataWithBrandsProducerGraph
import com.faire.layout_compiler.product_tiles.producers.EnhancedProductsProducer.ProductsAlreadyEnhanced
import com.faire.layout_compiler.product_tiles.producers.ProvidedLayoutEntitiesProducer
import com.faire.layout_compiler.product_tiles.producers.VisibleProductTileDataProducer
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.BrandTile
import com.faire.proto.data.QuickAddProductTile
import com.faire.proto.data.RetrievalAndRankingDebugInfo
import com.faire.proto.data.ViewLayout

@Dependency(AdjustedRecommenderDataProducer::class, AdjustedRecommenderData::class)
@Dependency(BrandExclusionRulesProducer::class)
@Dependency(BrandTileProducer::class, BrandTilesWithoutImpressionIds::class)
@Dependency(CalculatedRecommenderDataProducer::class, CalculatedRecommenderData::class)
@Dependency(ComponentDisplayPageProducer::class)
@Dependency(ComponentRecommenderForCalculationProducer::class, ComponentRecommendersForCalculation::class)
@Dependency(FaireSourceLabelProducer::class)
@Dependency(FetchedRecommenderDataFromDbProducer::class)
@Dependency(FilteredRecommenderDataProducer::class, FilteredRecommenderData::class)
@Dependency(FinalUpdatedRecommenderDataProducer::class, FinalUpdatedRecommenderData::class)
@Dependency(FollowedBrandsProducer::class, FollowedBrands::class)
@Dependency(LayoutCategoryTreeProducer::class)
@Dependency(LayoutCompilerContextRenderingConfigContextProducer::class)
@Dependency(LayoutFlashSaleTileProducer::class)
@Dependency(LayoutNavigationTreeProducer::class)
@Dependency(LayoutRpcProductTileDataWithBrandsProducerGraph::class)
@Dependency(MarketListButtonStatesProducer::class)
@Dependency(NoopRecommenderDataProducer::class)
@Dependency(ProvidedLayoutEntitiesProducer::class)
@Dependency(RecommenderDataBrandTilesProducer::class)
@Dependency(RecommenderDataBrandTokensProducer::class, BrandTokensForBrandTiles::class)
@Dependency(RecommenderDataCategoryTilesProducer::class)
@Dependency(RecommenderDataFlashSaleTokensProducer::class)
@Dependency(RecommenderDataImageFanTilesProducer::class)
@Dependency(RecommenderDataInsightTilesProducer::class)
@Dependency(RecommenderDataProducer::class)
@Dependency(RecommenderDataProductTileDataProducer::class)
@Dependency(RecommenderDataProductTileDataToComponentsProducer::class)
@Dependency(RecommenderDataProductTokensProducer::class)
@Dependency(RecommenderDataProductsByBadgeRenderingConfigProducer::class)
@Dependency(RecommenderDataRpcProductsProducer::class)
@Dependency(RestrictedProductRuleProducer::class)
@Dependency(UpdatedRecommenderDataProducer::class, UpdatedRecommenderData::class)
@Dependency(ViewLayoutProducer::class)
@Dependency(VisibleProductTileDataProducer::class)
@Dependency(WireBrandsProducer::class)
@Dependency(WireFlashSalesProducer::class)
@Dependency(WireProductsProducer::class)
@Dependency(ZipCodeProtectedBrandsProducer::class)
internal interface BaseLayoutCompilerSubgraph : Producer {
    @Produces
    fun produce(
        context: LayoutCompilerContext,
        layoutCalculatorContext: LayoutCalculatorContext,
        retrievalAndRankingDebugInfo: RetrievalAndRankingDebugInfo?,
        @ShouldComputeBrandRatings shouldComputeBrandRatings: Boolean,
        @ProductsAlreadyEnhanced productsAlreadyEnhanced: Boolean = false,
        @IncludeMarketBadge shouldIncludeMarketBadge: Boolean = true,
        quickAddProductTiles: Map<String, QuickAddProductTile> = mapOf(),
        containerStyle: BrandTile.ContainerStyle = BrandTile.ContainerStyle.DEFAULT,
        @IncludeProductPromoFallback includeProductPromoFallback: Boolean = false,
    ): ViewLayout
}
