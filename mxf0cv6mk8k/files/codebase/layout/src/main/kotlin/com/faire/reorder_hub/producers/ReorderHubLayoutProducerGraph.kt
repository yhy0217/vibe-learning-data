package com.faire.reorder_hub.producers

import com.faire.brand.reviews.ShouldComputeBrandRatings
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.enrichment.products.producers.LeanProductTileProducer.IncludeMarketBadge
import com.faire.enrichment.products.producers.RenderingConfigContext
import com.faire.layout_compiler.product_tiles.LayoutRpcProductTileDataWithBrandsProducerGraph
import com.faire.layout_compiler.product_tiles.adapters.LeanProductTilesWithBrandsFromProductTileDataProducer
import com.faire.layout_compiler.product_tiles.producers.EnhancedProductsProducer.ProductsAlreadyEnhanced
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.ProducerGraphExecutorQualifier
import com.faire.producers.api.Produces
import com.faire.proto.data.RequestPaginationData
import com.faire.reorder_hub.producers.product_tiles.IncludeMarketBadgeProducer
import com.faire.reorder_hub.producers.product_tiles.ProductTokenProducer
import com.faire.reorder_hub.producers.product_tiles.ProductTokensByRenderingConfigProducer
import com.faire.reorder_hub.producers.product_tiles.ProductsAlreadyEnhancedProducer
import com.faire.reorder_hub.producers.product_tiles.ProvidedLayoutEntitiesProducer
import com.faire.reorder_hub.producers.product_tiles.ReorderHubDisplayPageProducer
import com.faire.reorder_hub.producers.product_tiles.RetrievalAndRankingDebugInfoProducer
import com.faire.reorder_hub.producers.product_tiles.RpcProductProducer
import com.faire.reorder_hub.producers.product_tiles.ShouldComputeBrandRatingsProducer
import jakarta.inject.Qualifier

@Dependency(EmptyLayoutComponentsProducer::class, EmptyLayoutComponents::class)
@Dependency(FlowLayoutProducer::class)
@Dependency(GetReorderHubPageSDUIFilteredComponentsResponseProducer::class)
@Dependency(IncludeMarketBadgeProducer::class, IncludeMarketBadge::class)
@Dependency(LayoutRpcProductTileDataWithBrandsProducerGraph::class)
@Dependency(LeanProductTilesWithBrandsFromProductTileDataProducer::class)
@Dependency(PageTemplateProducer::class)
@Dependency(ProductTokenProducer::class)
@Dependency(ProductTokensByRenderingConfigProducer::class)
@Dependency(ProductsAlreadyEnhancedProducer::class, ProductsAlreadyEnhanced::class)
@Dependency(ProvidedLayoutEntitiesProducer::class)
@Dependency(ReorderHubDisplayPageProducer::class)
@Dependency(ReorderHubLayoutDataProducer::class)
@Dependency(ReorderHubProductSearchResponseProducer::class)
@Dependency(ReorderHubProductTileComponentsProducer::class)
@Dependency(RetrievalAndRankingDebugInfoProducer::class)
@Dependency(RpcProductProducer::class)
@Dependency(ShouldComputeBrandRatingsProducer::class, ShouldComputeBrandRatings::class)
@Dependency(TileLayoutComponentsProducer::class, TileLayoutComponents::class)
@ProducerGraph
@ReorderHubLayoutProducerGraphExecutor
@TagProductArea(ProductArea.REORDER_HUB)
internal interface ReorderHubLayoutProducerGraph : Producer {
    @Produces
    fun produce(
        @RequestId requestId: String,
        @Query query: String?,
        @FilterKeys filterKeys: List<String>,
        paginationData: RequestPaginationData,
        @ReturnRetrievalAndRankingDebugInfo returnRetrievalAndRankingDebugInfo: Boolean,
        renderingConfigContext: RenderingConfigContext? = null,
    ): ReorderHubLayoutData
}

@Qualifier
@ProducerGraphExecutorQualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS, AnnotationTarget.VALUE_PARAMETER)
internal annotation class ReorderHubLayoutProducerGraphExecutor

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class Query

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class ReturnRetrievalAndRankingDebugInfo

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class RequestId

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class FilterKeys
