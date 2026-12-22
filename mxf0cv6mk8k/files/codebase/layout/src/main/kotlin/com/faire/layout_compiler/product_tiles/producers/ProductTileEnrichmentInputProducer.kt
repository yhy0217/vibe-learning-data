package com.faire.layout_compiler.product_tiles.producers

import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_tiles.container.ContainerConfiguration
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.policy.ProductTilePolicy
import com.faire.layout_compiler.ComponentRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProducts
import com.faire.layout_compiler.getRecommenderByContext
import com.faire.layout_compiler.producers.AdjustedRecommenderDataProducer.AdjustedRecommenderData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import jakarta.inject.Inject
import jakarta.inject.Singleton

@RunOnRequestThread
@Singleton
class ProductTileEnrichmentInputProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        @AdjustedRecommenderData adjustedRecommenderData: List<RecommenderData>,
        context: LayoutCompilerContext,
    ): List<ProductContainerEnrichmentInput> {
        return adjustedRecommenderData
            .filterIsInstance<RecommenderDataWithProducts>()
            .mapNotNull { toEnrichmentInput(it, context) }
    }

    private fun toEnrichmentInput(
        recommenderData: RecommenderDataWithProducts,
        context: LayoutCompilerContext,
    ): ProductContainerEnrichmentInput? {
        val recommenderClassName = recommenderData.recommenderClassName?.takeUnless { it.isBlank() } ?: return null
        val products = recommenderData.effectiveProducts(context)
        if (products.isEmpty()) return null

        val recommender = recommenderData.getRecommenderByContext(context)
        return ProductContainerEnrichmentInput(
            containerKey = ContainerKey(recommenderClassName),
            configuration = ContainerConfiguration(
                productTilePolicy = productTilePolicy(recommender),
                minTilesToShow = recommender?.getMinTileOverride(),
                maxTilesToShow = recommender?.getMaxTileOverride(),
            ),
            productArea = recommender?.getRecommenderProductArea() ?: ProductArea.PRODUCT_TILE,
            products = products,
        )
    }

    private fun productTilePolicy(recommender: ComponentRecommender<*, *>?): ProductTilePolicy {
        return (recommender?.config ?: RecommenderConfig.DEFAULT).productTilePolicy
    }
}
