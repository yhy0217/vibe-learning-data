package com.faire.layout.ranking

import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.layout.ranking.systems.brandbased.homepagebrandcarousel.HomepageBrandCarouselRankingContext
import com.faire.layout.ranking.systems.brandbased.homepagebrandcarousel.RealTimeHomepageBrandCarouselRanker
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.LocaleKey
import com.faire.proto.data.Category
import com.faire.ranking.RankingBrand
import com.faire.ranking.RankingSessionData
import com.faire.recommendations.RecommenderRetailer
import com.faire.search.ranking.RealTimeRankingResponseWithMetaData
import com.faire.search.ranking.job.FeaturesComputeJob
import com.faire.search.ranking.model.CandidateScoringModel
import com.faire.search.ranking.model.transform.CandidateSetTransformer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
@TagProductArea(ProductArea.DISCOVERY_RECOMMENDATIONS)
class RealTimeBrandRanker @Inject internal constructor(
    private val realTimeHomepageBrandCarouselRanker: RealTimeHomepageBrandCarouselRanker,
    private val brandCarouselRankingContext: HomepageBrandCarouselRankingContext.Factory,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    @CurrentUser private val currencyLocaleKeyProvider: ActionScoped<CurrencyLocaleKey>,
) : AbstractRealTimeCandidateRanker<RankingBrand>() {

    override fun getRankingResponse(
        sourceName: String,
        retailer: RecommenderRetailer,
        candidates: List<RankingBrand>,
        category: Category?,
        containerName: String?,
        candidateScorer: CandidateScoringModel<RankingBrand>?,
        candidateSetTransformer: CandidateSetTransformer<RankingBrand>?,
        requestId: String?,
    ): RealTimeRankingResponseWithMetaData<RankingBrand> {
        val context = brandCarouselRankingContext.create(
            sourceName = sourceName,
            retailer = RankingSessionData.RankingSessionDataRetailer.fromRecommenderRetailer(retailer),
            brands = candidates,
            category = category,
            queryProcessResults = null,
            containerName = containerName,
            candidateScorer = candidateScorer,
            candidateSetTransformer = candidateSetTransformer,
        )
        return realTimeHomepageBrandCarouselRanker.rankResults(context)
    }

    override fun publishFeaturesComputeJob(
        requestId: String,
        rankingResponse: RealTimeRankingResponseWithMetaData<RankingBrand>,
        impressions: List<RankingBrand>,
    ) {
        val rankingContextMetaData = rankingResponse.rankingContextMetaData
        if (rankingContextMetaData != null) {
            val candidateIdentifierSet = impressions.mapToSet { it.token }
            featuresComputeJobPublisher.publish(
                listOf(
                    FeaturesComputeJob(
                        requestId = requestId,
                        rankingContextMetaData = rankingContextMetaData.copy(
                            brandTokens = rankingContextMetaData.brandTokens?.filter { it in candidateIdentifierSet },
                        ),
                        modelFeatures = rankingResponse.modelFeatures,
                        localeKey = localeKeyProvider.get(),
                        currencyLocaleKey = currencyLocaleKeyProvider.get(),
                    ),
                ),
            )
        }
    }
}
