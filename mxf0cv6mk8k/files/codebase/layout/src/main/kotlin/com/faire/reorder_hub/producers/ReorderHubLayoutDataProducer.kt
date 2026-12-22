package com.faire.reorder_hub.producers

import com.faire.layout.LeanProductTilesWithBrands
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.GetReorderHubPageSDUIFilteredComponentsResponse
import com.faire.proto.data.ReorderHubProductSearchResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ReorderHubLayoutDataProducer @Inject constructor() : Producer {
    @Produces
    fun produce(
        response: GetReorderHubPageSDUIFilteredComponentsResponse,
        leanProductTilesWithBrands: LeanProductTilesWithBrands,
        searchResponse: ReorderHubProductSearchResponse,
    ): ReorderHubLayoutData {
        return ReorderHubLayoutData(
            response = response,
            leanProductTilesWithBrands = leanProductTilesWithBrands,
            postSlottingCandidateSetId = searchResponse.postSlottingCandidateSetId,
        )
    }
}
