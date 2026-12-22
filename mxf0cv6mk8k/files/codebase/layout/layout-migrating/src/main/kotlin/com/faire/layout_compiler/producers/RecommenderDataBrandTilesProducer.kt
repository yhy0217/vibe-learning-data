package com.faire.layout_compiler.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.events.ImpressionsRecorder
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithBrandTiles
import com.faire.layout_compiler.brand_tiles.producers.BrandTileImpressionIdProducer.BrandTilesWithoutImpressionIds
import com.faire.layout_compiler.producers.AdjustedRecommenderDataProducer.AdjustedRecommenderData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.BrandTile
import jakarta.inject.Inject
import jakarta.inject.Singleton

@RunOnRequestThread
@Singleton
class RecommenderDataBrandTilesProducer @Inject internal constructor(
    private val impressionsRecorder: ImpressionsRecorder,
) : Producer {
    @Produces
    fun produce(
        @AdjustedRecommenderData adjustedRecommenderData: List<RecommenderData>,
        @BrandTilesWithoutImpressionIds brandTiles: Map<Token<BRAND>, BrandTile>,
        context: LayoutCompilerContext,
    ): Map<RecommenderData, Map<Token<BRAND>, BrandTile>> {
        return adjustedRecommenderData.associateWith { recommenderData ->
            if (recommenderData !is RecommenderDataWithBrandTiles) return@associateWith mapOf()

            context.getEffectiveRecoveryKeys(recommenderData).mapNotNull { brand ->
                val brandTile = brandTiles[brand.token] ?: return@mapNotNull null
                brand.token to brandTile.copy(
                    productImages = recommenderData.productImagesByBrandToken[brand.token] ?: brandTile.productImages,
                    impressionId = brand.impressionId
                        ?: impressionsRecorder.generateImpressionId(forAdImpression = false),
                )
            }.toMap()
        }
    }
}
