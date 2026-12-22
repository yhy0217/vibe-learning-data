package com.faire.layout_compiler.product_tiles.producers

import com.faire.enrichment.products.producers.ProductImpressionIds
import com.faire.layout.ProductForEnrichment
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Builds [ProductImpressionIds] from the impression ids the layout service already carries on its
 * [ProductForEnrichment]s and stamps onto rendered tiles (see RpcEnrichmentProductProducer). Wiring this into
 * the layout tile graph keeps the impression id logged on a bandit decision aligned with the tile's
 * impression id, the same invariant ProductImpressionIdsProducer provides in the monolith graph.
 */
@Singleton
class LayoutRpcProductImpressionIdsProducer @Inject internal constructor() : Producer {
    @Produces
    fun produces(products: List<ProductForEnrichment>): ProductImpressionIds {
        val byProductToken = products
            .mapNotNull { product -> product.impressionId?.let { impressionId -> product.token to impressionId } }
            .toMap()
        return ProductImpressionIds(byProductToken)
    }
}
