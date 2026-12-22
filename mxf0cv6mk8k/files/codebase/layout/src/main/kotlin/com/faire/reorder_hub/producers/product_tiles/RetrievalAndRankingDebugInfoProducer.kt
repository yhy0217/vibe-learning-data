package com.faire.reorder_hub.producers.product_tiles

import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ReorderHubProductSearchResponse
import com.faire.proto.data.RetrievalAndRankingDebugInfo
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RetrievalAndRankingDebugInfoProducer @Inject constructor() : Producer {
    @Produces
    fun produces(response: ReorderHubProductSearchResponse): RetrievalAndRankingDebugInfo? = response.retrievalAndRankingDebugInfo
}
