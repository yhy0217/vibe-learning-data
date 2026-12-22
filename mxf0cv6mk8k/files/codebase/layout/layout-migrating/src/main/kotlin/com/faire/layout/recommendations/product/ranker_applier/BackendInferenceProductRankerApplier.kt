package com.faire.layout.recommendations.product.ranker_applier

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.inference.generated.callers.ConsolidatedRankerV2Caller
import com.faire.layout.recommendations.RecommendationConsolidatedV1ProductRankerContext
import com.faire.ranking.Ranker
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.recommenders.GenericRecommenderConstants
import com.faire.recommendations.recommenders.product.ranker_applier.InferenceProductRankerApplier
import jakarta.inject.Inject
import jakarta.inject.Singleton

class BackendInferenceProductRankerApplier(
    private val requestId: String,
    private val maxProductsToTake: Int,
    private val retailer: RecommenderRetailer?,
    private val categoryPathIdentifier: String?,
    private val sourceProductToken: Token<PRODUCT>?,
    private val retrievalPurpose: String?,
    private val recommendationConsolidatedV2ProductRankerFactory: Ranker.Factory<
        RecommendationConsolidatedV1ProductRankerContext,
        ConsolidatedRankerV2Caller,
        Token<PRODUCT>,
        RecommenderRetailer?,
        >,
) : InferenceProductRankerApplier {
    override fun rank(
        rawEntities: List<Token<PRODUCT>>,
        sourceName: String,
    ): List<Token<PRODUCT>> {
        val context = RecommendationConsolidatedV1ProductRankerContext(
            requestId = requestId,
            resultsToTake = maxProductsToTake,
            categoryPathIdentifier = categoryPathIdentifier,
            currentProductToken = sourceProductToken,
            sourceName = sourceName,
            retrievalPurpose = retrievalPurpose,
        )
        // Retailer is always defined
        val ranker = recommendationConsolidatedV2ProductRankerFactory.create(
            caller = ConsolidatedRankerV2Caller,
            audience = retailer,
            context = context,
        )

        return ranker.batchRank(rawEntities.take(GenericRecommenderConstants.MAX_RANKER_INPUT))
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val recommendationConsolidatedV2ProductRankerFactory: Ranker.Factory<
            RecommendationConsolidatedV1ProductRankerContext,
            ConsolidatedRankerV2Caller,
            Token<PRODUCT>,
            RecommenderRetailer?,
            >,
    ) : InferenceProductRankerApplier.Factory {
        override fun create(
            audience: RecommenderRetailer?,
            data: InferenceProductRankerApplier.InferenceProductRankerApplierData,
        ): InferenceProductRankerApplier {
            return BackendInferenceProductRankerApplier(
                requestId = data.requestId,
                maxProductsToTake = data.maxProductsToTake,
                retailer = audience,
                categoryPathIdentifier = data.categoryPathIdentifier,
                sourceProductToken = data.sourceProductToken,
                retrievalPurpose = data.retrievalPurpose,
                recommendationConsolidatedV2ProductRankerFactory = recommendationConsolidatedV2ProductRankerFactory,
            )
        }
    }
}
