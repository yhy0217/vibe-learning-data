package com.faire.layout_compiler.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.WithBrands
import com.faire.layout_compiler.producers.FinalUpdatedRecommenderDataProducer.FinalUpdatedRecommenderData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import jakarta.inject.Inject
import jakarta.inject.Singleton

@RunOnRequestThread
@Singleton
class RecommenderDataBrandTokensProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        @FinalUpdatedRecommenderData updatedRecommenderData: List<RecommenderData>,
        context: LayoutCompilerContext,
    ): Set<Token<BRAND>> {
        return updatedRecommenderData
            .filterIsInstance<WithBrands>()
            .flatMap { context.getEffectiveRecoveryKeys(it) }
            .mapToSet { it.token }
    }
}
