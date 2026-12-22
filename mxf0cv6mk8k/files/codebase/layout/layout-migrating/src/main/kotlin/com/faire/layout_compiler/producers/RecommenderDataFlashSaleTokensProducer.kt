package com.faire.layout_compiler.producers

import com.faire.common.Token
import com.faire.common.TokenType.FLASH_SALE
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithFlashSaleTiles
import com.faire.layout_compiler.producers.FinalUpdatedRecommenderDataProducer.FinalUpdatedRecommenderData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import jakarta.inject.Inject
import jakarta.inject.Singleton

@RunOnRequestThread
@Singleton
class RecommenderDataFlashSaleTokensProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        @FinalUpdatedRecommenderData updatedRecommenderData: List<RecommenderData>,
        context: LayoutCompilerContext,
    ): List<Token<FLASH_SALE>> {
        return updatedRecommenderData.asSequence()
            .filterIsInstance<RecommenderDataWithFlashSaleTiles>()
            .flatMap { context.getEffectiveRecoveryKeys(it) }
            .toList()
    }
}
