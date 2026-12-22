package com.faire.layout.ranking.models

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ranking.LayoutInferenceCandidateScoringModel
import com.faire.ranking.RankingCategory
import com.faire.ranking.models.CategoryRecommendationScorer
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.categories.RetailerCategoryEmbeddingScorer
import com.faire.retailers.StyleQuizStoreTypeFetcher
import com.faire.search.ranking.model.candidatescore.CandidateScore
import com.faire.search.ranking.model.candidatescore.ModelCandidateScore
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Scores categories based on the given feature vector
 */
@TagProductArea(ProductArea.DISCOVERY_RECOMMENDATIONS)
class HomepageCategoryScorer private constructor(
    private val scorer: CategoryRecommendationScorer,
    private val retailer: RecommenderRetailer,
    private val retailerCategoryEmbeddingScorer: RetailerCategoryEmbeddingScorer,
    private val requestId: String,
    private val storeType: String?,
) : LayoutInferenceCandidateScoringModel<RankingCategory>() {
    override fun scoreCandidates(candidates: List<RankingCategory>): List<ModelCandidateScore> {
        return retailerCategoryEmbeddingScorer.score(
            scorer = scorer,
            retailerToken = retailer.token,
            country = retailer.country,
            storeType = storeType,
            requestId = requestId,
            pathIdentifiers = candidates.map { it.pathIdentifier },
        ).map { score ->
            ModelCandidateScore(
                typedScore = CandidateScore.Score.Known(score),
                modelName = getName(),
            )
        }
    }

    override fun getFinalModelFeatures(enableDsl: Boolean): Set<String> {
        return setOf(scorer.finalModelFeatureName)
    }

    override fun getName(): String = "MultiTowerEmbeddingV1RetailerCategoryModel"

    @Singleton
    class Factory @Inject internal constructor(
        private val retailerCategoryEmbeddingScorer: RetailerCategoryEmbeddingScorer,
        private val styleQuizStoreTypeFetcher: StyleQuizStoreTypeFetcher,
    ) {
        fun create(
            requestId: String,
            scorer: CategoryRecommendationScorer,
            retailer: RecommenderRetailer,
        ): HomepageCategoryScorer {
            return HomepageCategoryScorer(
                scorer = scorer,
                retailer = retailer,
                retailerCategoryEmbeddingScorer = retailerCategoryEmbeddingScorer,
                requestId = requestId,
                storeType = styleQuizStoreTypeFetcher.getStyleQuizStoreType(retailer.token),
            )
        }
    }
}
