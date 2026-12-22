package com.faire.layout_compiler.producers

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProducts
import com.faire.layout_compiler.producers.FinalUpdatedRecommenderDataProducer.FinalUpdatedRecommenderData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import jakarta.inject.Inject
import jakarta.inject.Singleton

@RunOnRequestThread
@Singleton
class RecommenderDataProductTokensProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        @FinalUpdatedRecommenderData updatedRecommenderData: List<RecommenderData>,
        context: LayoutCompilerContext,
    ): List<Token<TokenType.PRODUCT>> {
        return updatedRecommenderData
            .asSequence()
            .filterIsInstance<RecommenderDataWithProducts>()
            .flatMap { it.effectiveProducts(context) }
            .map { it.token }
            .toList()
    }
}
