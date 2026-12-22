package com.faire.layout_compiler.producers

import com.faire.brand.reviews.BrandReviewSummaryFetcher
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.layout.LeanProductTilesWithBrands
import com.faire.layout_compiler.ComponentRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.events.ProductImpressionBadges
import com.faire.layout_compiler.producers.AdjustedRecommenderDataProducer.AdjustedRecommenderData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.BrandTile
import com.faire.proto.data.CategoryTile
import com.faire.proto.data.Component
import com.faire.proto.data.FlashSaleTile
import com.faire.proto.data.InsightTile
import com.faire.proto.data.LayoutElementImageFanTile
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.QuickAddProductTile
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.KClass

data class RecommenderComponents(
    val orderedComponents: List<Component>,
    val componentsByRecommenderClass: Map<KClass<out ComponentRecommender<*, *>>, List<Component>>,
    val productImpressionBadgesByImpressionId: Map<String, ProductImpressionBadges>,
    val postSlottingCandidateSetIdByImpressionId: Map<String, String> = mapOf(),
    val cachedRequestIdByImpressionId: Map<String, String> = mapOf(),
)

@Singleton
class RecommenderDataToComponentsProducer @Inject internal constructor(
    private val recommenderComponentsConverter: RecommenderComponentsConverter,
) : Producer {

    @Produces
    fun produces(
        context: LayoutCompilerContext,
        @AdjustedRecommenderData adjustedRecommenderData: List<RecommenderData>,
        leanProductTilesByImpressionIdByRecommenderData: Map<RecommenderData, Map<String, LeanProductTile>>,
        recommenderDataLeanProductTilesWithBrands: LeanProductTilesWithBrands,
        recommenderDataQuickAddProductTilesByToken: Map<String, QuickAddProductTile>,
        recommenderDataBrandTilesByRecommender: Map<RecommenderData, Map<Token<TokenType.BRAND>, BrandTile>>,
        recommenderDataLayoutBrandsByToken: Map<Token<TokenType.BRAND>, LayoutBrand>,
        recommenderDataBrandReviewSummaries: Map<Token<TokenType.BRAND>, BrandReviewSummaryFetcher.BrandReviewSummary>,
        recommenderDataFlashSaleTilesByToken: Map<Token<TokenType.FLASH_SALE>, FlashSaleTile>,
        recommenderDataInsightTilesByToken: Map<Token<TokenType.RETAILER_BRAND_INSIGHT>, InsightTile>,
        recommenderDataCategoryTilesMap: Map<String, CategoryTile>,
        recommenderDataImageFanTilesMap: Map<String, LayoutElementImageFanTile>,
    ): RecommenderComponents {
        val batchByRecommenderData = adjustedRecommenderData.map { data ->
            data to TileBatch.build(
                leanProductTilesByImpressionId = leanProductTilesByImpressionIdByRecommenderData[data] ?: mapOf(),
                leanProductTileBrands = recommenderDataLeanProductTilesWithBrands.brands,
                quickAddProductTilesByToken = recommenderDataQuickAddProductTilesByToken,
                brandTilesByToken = recommenderDataBrandTilesByRecommender[data] ?: mapOf(),
                layoutBrandsByToken = recommenderDataLayoutBrandsByToken,
                brandReviewSummaries = recommenderDataBrandReviewSummaries,
                insightTilesByToken = recommenderDataInsightTilesByToken,
                flashSaleTilesByToken = recommenderDataFlashSaleTilesByToken,
                categoryTilesMap = recommenderDataCategoryTilesMap,
                imageFanTilesMap = recommenderDataImageFanTilesMap,
            )
        }

        return recommenderComponentsConverter.convert(context, batchByRecommenderData)
    }
}
