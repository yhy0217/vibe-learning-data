package com.faire.layout.recommendations.brand.ranker_applier

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.inference.generated.callers.ConsolidatedBrandRankerDeepLearningV0Caller
import com.faire.inference.generated.callers.ConsolidatedBrandRankerDeepLearningV1Caller
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.pipeline.PipelineTestJobPublisher
import com.faire.layout.ranking.ConsolidatedBrandRankerDlV1AssignmentResolver
import com.faire.layout.ranking.RecommendationConsolidatedV01BrandRankerContext
import com.faire.proto.data.Brand
import com.faire.ranking.Ranker
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.recommenders.GenericRecommenderConstants.MAX_RANKER_INPUT
import com.faire.recommendations.recommenders.brand.ranker_applier.InferenceBrandRankerApplier
import jakarta.inject.Inject
import jakarta.inject.Singleton

class LayoutInferenceBrandRankerApplier(
    private val requestId: String,
    private val maxBrandsToTake: Int,
    private val sourceBrandToken: Token<BRAND>?,
    private val retailer: RecommenderRetailer,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val recommendationConsolidatedDeepLearningV0BrandRankerFactory: Ranker.Factory<
        RecommendationConsolidatedV01BrandRankerContext,
        ConsolidatedBrandRankerDeepLearningV0Caller,
        Token<BRAND>,
        RecommenderRetailer,
        >,
    private val recommendationConsolidatedDeepLearningV1BrandRankerFactory: Ranker.Factory<
        RecommendationConsolidatedV01BrandRankerContext,
        ConsolidatedBrandRankerDeepLearningV1Caller,
        Token<BRAND>,
        RecommenderRetailer,
        >,
    private val consolidatedBrandRankerDlV1AssignmentResolver: ConsolidatedBrandRankerDlV1AssignmentResolver,
    private val pipelineTestJobPublisher: PipelineTestJobPublisher,
) : InferenceBrandRankerApplier {
    override fun rank(
        rawEntities: List<Token<BRAND>>,
        sourceName: String,
    ): List<Token<BRAND>> {
        val currentBrand = sourceBrandToken?.let { Brand(token = layoutEntitiesProvider.getLayoutBrand(it).token) }
        val context = RecommendationConsolidatedV01BrandRankerContext(
            requestId = requestId,
            resultsToTake = maxBrandsToTake,
            currentBrand = currentBrand,
        )
        val candidates = rawEntities.take(MAX_RANKER_INPUT)
        if (candidates.isEmpty()) {
            return listOf()
        }
        pipelineTestJobPublisher.maybePublishJob(
            requestId = requestId,
            sourceName = sourceName,
            retailer = retailer,
            brandTokens = candidates,
            sourceBrandToken = sourceBrandToken,
        )
        val ranker = if (consolidatedBrandRankerDlV1AssignmentResolver.isEnabled(retailer.token)) {
            recommendationConsolidatedDeepLearningV1BrandRankerFactory.create(
                caller = ConsolidatedBrandRankerDeepLearningV1Caller,
                audience = retailer,
                context = context,
            )
        } else {
            recommendationConsolidatedDeepLearningV0BrandRankerFactory.create(
                caller = ConsolidatedBrandRankerDeepLearningV0Caller,
                audience = retailer,
                context = context,
            )
        }
        return ranker.batchRank(candidates)
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val layoutEntitiesProvider: LayoutEntitiesProvider,
        private val recommendationConsolidatedDeepLearningV0BrandRankerFactory: Ranker.Factory<
            RecommendationConsolidatedV01BrandRankerContext,
            ConsolidatedBrandRankerDeepLearningV0Caller,
            Token<BRAND>,
            RecommenderRetailer,
            >,
        private val recommendationConsolidatedDeepLearningV1BrandRankerFactory: Ranker.Factory<
            RecommendationConsolidatedV01BrandRankerContext,
            ConsolidatedBrandRankerDeepLearningV1Caller,
            Token<BRAND>,
            RecommenderRetailer,
            >,
        private val consolidatedBrandRankerDlV1AssignmentResolver: ConsolidatedBrandRankerDlV1AssignmentResolver,
        private val pipelineTestJobPublisher: PipelineTestJobPublisher,
    ) : InferenceBrandRankerApplier.Factory {
        override fun create(
            audience: RecommenderRetailer,
            data: InferenceBrandRankerApplier.InferenceBrandRankerApplierData,
        ): InferenceBrandRankerApplier {
            return LayoutInferenceBrandRankerApplier(
                requestId = data.requestId,
                maxBrandsToTake = data.maxBrandsToTake,
                sourceBrandToken = data.sourceBrandToken,
                retailer = audience,
                layoutEntitiesProvider = layoutEntitiesProvider,
                recommendationConsolidatedDeepLearningV0BrandRankerFactory =
                recommendationConsolidatedDeepLearningV0BrandRankerFactory,
                recommendationConsolidatedDeepLearningV1BrandRankerFactory =
                recommendationConsolidatedDeepLearningV1BrandRankerFactory,
                consolidatedBrandRankerDlV1AssignmentResolver = consolidatedBrandRankerDlV1AssignmentResolver,
                pipelineTestJobPublisher = pipelineTestJobPublisher,
            )
        }
    }
}
