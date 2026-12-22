package com.faire.layout.ranking

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.misk.inject.KAbstractModule
import com.faire.inference.generated.callers.ConsolidatedBrandRankerDeepLearningV0Caller
import com.faire.inference.generated.callers.ConsolidatedBrandRankerDeepLearningV1Caller
import com.faire.ranking.Ranker
import com.faire.recommendations.RecommenderRetailer

object ConsolidatedBrandRankersModule : KAbstractModule() {
    override fun configure() {
        bindTypeLiteral<
            Ranker.Factory<
                RecommendationConsolidatedV01BrandRankerContext,
                ConsolidatedBrandRankerDeepLearningV0Caller,
                Token<BRAND>,
                RecommenderRetailer,
                >,
            >().to<RecommendationConsolidatedDeepLearningV0BrandRanker.Factory>()
        bindTypeLiteral<
            Ranker.Factory<
                RecommendationConsolidatedV01BrandRankerContext,
                ConsolidatedBrandRankerDeepLearningV1Caller,
                Token<BRAND>,
                RecommenderRetailer,
                >,
            >().to<RecommendationConsolidatedDeepLearningV1BrandRanker.Factory>()
    }
}
