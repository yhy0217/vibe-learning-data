package com.faire.layout_compiler.producers

import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithCategoryTiles
import com.faire.layout_compiler.getRecommenderByContext
import com.faire.layout_compiler.layout_enrichment.CategoryLayoutElementDataPopulator
import com.faire.layout_compiler.producers.AdjustedRecommenderDataProducer.AdjustedRecommenderData
import com.faire.layout_compiler.producers.LayoutNavigationTreeProducer.NavigationTree
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.CategoryTile
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class RecommenderDataCategoryTilesProducer @Inject internal constructor(
    private val categoryLayoutElementDataPopulator: CategoryLayoutElementDataPopulator,
) : Producer {
    @Produces
    fun produces(
        @AdjustedRecommenderData adjustedRecommenderData: List<RecommenderData>,
        context: LayoutCompilerContext,
        navigationTree: NavigationTree,
    ): Map<String, CategoryTile> {
        if (navigationTree.tree == null) return mapOf()

        return adjustedRecommenderData
            .asSequence()
            .filterIsInstance<RecommenderDataWithCategoryTiles>()
            .filter { shouldPopulateRecommenderDataTiles(it, context) }
            .map { recommenderData ->
                categoryLayoutElementDataPopulator.toCategoryTilesMap(
                    retailerToken = context.retailerTokenOptional,
                    recommenderData = recommenderData,
                    navigationTree = navigationTree.tree,
                    refRequestId = context.requestId!!,
                    context = context,
                )
            }.fold(mapOf()) { acc, mapOfTiles -> acc + mapOfTiles }
    }

    private fun shouldPopulateRecommenderDataTiles(
        recommenderData: RecommenderDataWithCategoryTiles,
        context: LayoutCompilerContext,
    ): Boolean {
        return recommenderData.getRecommenderByContext(context)?.populateTokenBasedLayoutData() != false &&
            context.getEffectiveRecoveryKeys(recommenderData).isNotEmpty()
    }
}
