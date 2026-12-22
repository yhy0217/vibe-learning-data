package com.faire.reorder_hub.producers

import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.GetReorderHubPageSDUIFilteredComponentsResponse
import com.faire.proto.data.LayoutComponents
import com.faire.proto.data.ReorderHubProductSearchResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class GetReorderHubPageSDUIFilteredComponentsResponseProducer @Inject constructor() : Producer {
    @Produces
    fun produce(
        @TileLayoutComponents tileLayoutComponents: LayoutComponents?,
        @EmptyLayoutComponents emptyLayoutComponents: LayoutComponents?,
        response: ReorderHubProductSearchResponse,
        @FilterKeys filterKeys: List<String>,
    ): GetReorderHubPageSDUIFilteredComponentsResponse {
        return GetReorderHubPageSDUIFilteredComponentsResponse(
            paginationData = response.paginationData,
            layoutComponents = tileLayoutComponents ?: emptyLayoutComponents,
            showFilters = response.rpcProducts.isNotEmpty() || filterKeys.isNotEmpty(),
        )
    }
}
