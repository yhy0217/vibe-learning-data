package com.faire.layout_compiler.producers

import com.faire.layout.ProductForEnrichment
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProducts
import com.faire.layout_compiler.producers.AdjustedRecommenderDataProducer.AdjustedRecommenderData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class RecommenderDataRpcProductsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        @AdjustedRecommenderData adjustedRecommenderData: List<RecommenderData>,
        context: LayoutCompilerContext,
    ): List<ProductForEnrichment> {
        return adjustedRecommenderData
            .filterIsInstance<RecommenderDataWithProducts>()
            .flatMap { it.effectiveProducts(context) }
    }
}
