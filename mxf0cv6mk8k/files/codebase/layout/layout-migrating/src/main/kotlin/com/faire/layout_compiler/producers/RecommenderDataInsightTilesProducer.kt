package com.faire.layout_compiler.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_BRAND_INSIGHT
import com.faire.common.toToken
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithInsightTiles
import com.faire.layout_compiler.producers.AdjustedRecommenderDataProducer.AdjustedRecommenderData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.InsightTile
import com.faire.retailers.insights.RetailerBrandInsightsFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

@RunOnRequestThread
@Singleton
class RecommenderDataInsightTilesProducer @Inject internal constructor(
    private val retailerBrandInsightsFetcher: RetailerBrandInsightsFetcher,
) : Producer {
    @Produces
    fun produces(
        context: LayoutCompilerContext,
        @AdjustedRecommenderData adjustedRecommenderData: List<RecommenderData>,
    ): Map<Token<RETAILER_BRAND_INSIGHT>, InsightTile> {
        if (context.retailerTokenOptional == null) return mapOf()

        val insightTokens = adjustedRecommenderData
            .asSequence()
            .filterIsInstance<RecommenderDataWithInsightTiles>()
            .flatMap { context.getEffectiveRecoveryKeys(it) }
            .toList()

        if (insightTokens.isEmpty()) return mapOf()

        return retailerBrandInsightsFetcher.getInsightTilesFromTokens(
            context.retailerToken,
            insightTokens,
            truncateBrandName = false,
        ).associateBy { it.insightToken!!.toToken() }
    }
}
