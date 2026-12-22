package com.faire.reorder_hub.producers.product_tiles

import com.faire.layout.ProductForEnrichment
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ReorderHubProductSearchResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RpcProductProducer @Inject constructor() : Producer {
    @Produces
    fun produces(response: ReorderHubProductSearchResponse): List<ProductForEnrichment> {
        return response.rpcProducts.map { ProductForEnrichment.fromProto(it) }
    }
}
