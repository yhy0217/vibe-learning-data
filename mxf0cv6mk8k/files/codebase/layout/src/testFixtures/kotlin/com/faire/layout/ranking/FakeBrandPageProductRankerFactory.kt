package com.faire.layout.ranking

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.inference.generated.callers.BrandPageProductGridDeepLearningV0Caller
import com.faire.ranking.Ranker
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.ranking.RecommendationBrandPageRankerContext
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * No-op [Ranker.Factory] for the V0 brand-page product ranker used by tests that need the
 * binding to exist but don't exercise ranking behavior. Returns candidates unchanged.
 */
@Singleton
class FakeBrandPageProductRankerFactory @Inject constructor() :
    Ranker.Factory<
        RecommendationBrandPageRankerContext,
        BrandPageProductGridDeepLearningV0Caller,
        Token<PRODUCT>,
        RecommenderRetailer,
        > {
    override fun create(
        caller: BrandPageProductGridDeepLearningV0Caller,
        audience: RecommenderRetailer,
        context: RecommendationBrandPageRankerContext,
    ): Ranker<BrandPageProductGridDeepLearningV0Caller, Token<PRODUCT>, RecommenderRetailer> =
        object : Ranker<BrandPageProductGridDeepLearningV0Caller, Token<PRODUCT>, RecommenderRetailer> {
            override fun batchRank(candidates: List<Token<PRODUCT>>): List<Token<PRODUCT>> = candidates

            override fun scoreCandidates(
                chunk: List<Token<PRODUCT>>,
            ): Map<Token<PRODUCT>, Map<String, Double>> = mapOf()

            override fun getScoringSize(): Int = 100
        }
}
