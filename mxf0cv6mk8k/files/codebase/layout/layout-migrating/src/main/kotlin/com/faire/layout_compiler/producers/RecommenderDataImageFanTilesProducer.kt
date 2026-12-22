package com.faire.layout_compiler.producers

import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithImageFanTiles
import com.faire.layout_compiler.getRecommenderByContext
import com.faire.layout_compiler.layout_enrichment.ImageFanTilePopulator
import com.faire.layout_compiler.producers.AdjustedRecommenderDataProducer.AdjustedRecommenderData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.LayoutElementImageFanTile
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class RecommenderDataImageFanTilesProducer @Inject internal constructor(
    private val imageFanTileLayoutElementDataPopulator: ImageFanTilePopulator,
) : Producer {
    @Produces
    fun produces(
        @AdjustedRecommenderData adjustedRecommenderData: List<RecommenderData>,
        context: LayoutCompilerContext,
    ): Map<String, LayoutElementImageFanTile> {
        return adjustedRecommenderData
            .asSequence()
            .filterIsInstance<RecommenderDataWithImageFanTiles>()
            .filter { shouldPopulateTiles(it, context) }
            .map { recommenderData ->
                imageFanTileLayoutElementDataPopulator.toLayoutElementImageFanTileMap(context, recommenderData)
            }.fold(mapOf()) { acc, mapOfTiles -> acc + mapOfTiles }
    }

    private fun shouldPopulateTiles(recommenderData: RecommenderDataWithImageFanTiles, context: LayoutCompilerContext): Boolean {
        return recommenderData.getRecommenderByContext(context)?.populateTokenBasedLayoutData() != false &&
            context.getEffectiveRecoveryKeys(recommenderData).isNotEmpty()
    }
}
