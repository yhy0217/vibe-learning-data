package com.faire.recommendations.brand.ranker_applier

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.events.ImpressionsRecorder
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.ranking.RealTimeCandidateRanker
import com.faire.layout.ranking.fromLayoutBrand
import com.faire.layout.ranking.models.HomepageBrandScorer
import com.faire.ranking.RankingBrand
import com.faire.ranking.models.BrandRecommendationScorer
import com.faire.recommendations.RecommenderAudience
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.recommenders.brand.ranker_applier.EmbeddingBrandRankerApplier
import com.faire.settings.RankingSettingV2
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

class RealEmbeddingBrandRankerApplier(
    private val settings: Settings,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val brandRanker: RealTimeCandidateRanker<RankingBrand>,
    private val retailer: RecommenderRetailer,
    private val maxBrandsToTake: Int,
    private val brandScorer: BrandRecommendationScorer,
    private val homepageBrandScorerFactory: HomepageBrandScorer.Factory,
) : EmbeddingBrandRankerApplier {
    override fun rank(
        rawEntities: List<Token<BRAND>>,
        sourceName: String,
    ): List<Token<BRAND>> {
        val maxBrandsToRank = settings.get(RankingSettingV2.MAX_RECORDS_TO_RANK_WITH_REALTIME_RANKER)
        val brandTokensToRank = rawEntities.take(maxBrandsToRank)

        val tokenToBrands = layoutEntitiesProvider.getLayoutBrandsByToken(brandTokensToRank)
        val searchBrands = brandTokensToRank
            .mapNotNull { tokenToBrands[it] }
            .map { RankingBrand.fromLayoutBrand(it) }

        return brandRanker.rankResultsAndLogImpressions(
            sourceName = sourceName,
            retailer = retailer,
            candidates = searchBrands,
            candidatesToTake = maxBrandsToTake,
            shouldLogImpressionFeatures = settings.get(RankingSettingV2.SHOULD_LOG_HOMEPAGE_IMPRESSION_FEATURES),
            impressionsLogger = {},
            candidateScorer = homepageBrandScorerFactory.create(
                requestId = ImpressionsRecorder.generateRequestId(),
                scorer = brandScorer,
                retailer = retailer,
            ),
        ).map { it.token }
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val settings: Settings,
        private val layoutEntitiesProvider: LayoutEntitiesProvider,
        private val brandRanker: RealTimeCandidateRanker<RankingBrand>,
        private val homepageBrandScorerFactory: HomepageBrandScorer.Factory,
    ) : EmbeddingBrandRankerApplier.Factory {
        override fun create(
            audience: RecommenderAudience,
            data: EmbeddingBrandRankerApplier.EmbeddingBrandRankerApplierData,
        ): EmbeddingBrandRankerApplier {
            require(audience is RecommenderRetailer) { "EmbeddingBrandRankerApplier requires a logged-in retailer" }
            return RealEmbeddingBrandRankerApplier(
                settings = settings,
                layoutEntitiesProvider = layoutEntitiesProvider,
                brandRanker = brandRanker,
                retailer = audience,
                maxBrandsToTake = data.maxBrandsToTake,
                brandScorer = data.brandScorerName,
                homepageBrandScorerFactory = homepageBrandScorerFactory,
            )
        }
    }
}
