package com.faire.layout_compiler.product_tiles.producers

import com.faire.enrichment.products.DebugAlignmentKeys
import com.faire.enrichment.products.RetrievalAndRankingDebugInfoAligner
import com.faire.layout.ProductForEnrichment
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Supplies the product-key order that matches search [com.faire.proto.data.RetrievalAndRankingDebugInfo]
 * arrays, before [RpcEnrichmentProductProducer] drops products missing from wire/layout data.
 */
@Singleton
internal class LayoutDebugAlignmentKeysProducer @Inject constructor() : Producer {
    @Produces
    fun produces(products: List<ProductForEnrichment>): DebugAlignmentKeys {
        return DebugAlignmentKeys(
            keys = products.mapNotNull { product ->
                RetrievalAndRankingDebugInfoAligner.productKey(product.impressionId, product.token.id)
            },
        )
    }
}
