package com.faire.reorder_hub.producers

import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ReorderHubProductSearchResponse
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.SearchProductsClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ReorderHubProductSearchResponseProducer @Inject constructor(
    private val searchClient: SearchProductsClient,
) : Producer {
    @Produces
    fun produces(
        @RequestId requestId: String,
        @Query query: String?,
        @FilterKeys filterKeys: List<String>,
        paginationData: RequestPaginationData,
        @ReturnRetrievalAndRankingDebugInfo returnRetrievalAndRankingDebugInfo: Boolean,
    ): ReorderHubProductSearchResponse {
        return searchClient.fetchReorderHubProducts(
            requestId = requestId,
            query = query,
            filterKeys = filterKeys,
            paginationData = paginationData,
            returnRetrievalAndRankingDebugInfo = returnRetrievalAndRankingDebugInfo,
            productContainerDefinition = ProductContainerDefinition(
                productSurfaceContainer = ProductSurfaceContainer.REORDER_HUB_PRODUCT_GRID,
                productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
            ),
        )
    }
}
