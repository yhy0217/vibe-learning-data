package com.faire.layout.ranking

import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.layout.ranking.systems.categorybased.homepagecategorycarousel.HomepageCategoryCarouselRankingContext
import com.faire.layout.ranking.systems.categorybased.homepagecategorycarousel.RealTimeHomepageCategoryCarouselRanker
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.LocaleKey
import com.faire.proto.data.Category
import com.faire.ranking.RankingCategory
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
class RealTimeCategoryRanker @Inject internal constructor(
    private val realTimeHomepageCategoryCarouselRanker: RealTimeHomepageCategoryCarouselRanker,
    private val categoryCarouselRankingContext: HomepageCategoryCarouselRankingContext.Factory,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    @CurrentUser private val currencyLocaleKeyProvider: ActionScoped<CurrencyLocaleKey>,
) : AbstractRealTimeCandidateRanker<RankingCategory>() {

    override fun getRankingResponse(
        sourceName: String,
        retailer: RecommenderRetailer,
        candidates: List<RankingCategory>,
        category: Category?,
        containerName: String?,
        candidateScorer: CandidateScoringModel<RankingCategory>?,
        candidateSetTransformer: CandidateSetTransformer<RankingCategory>?,
        requestId: String?,
    ): RealTimeRankingResponseWithMetaData<RankingCategory> {
        val context = categoryCarouselRankingContext.create(
            sourceName = sourceName,
            retailer = RankingSessionData.RankingSessionDataRetailer.fromRecommenderRetailer(retailer),
            categories = candidates,
            containerName = containerName,
            candidateScorer = candidateScorer,
            candidateSetTransformer = candidateSetTransformer,
        )
        return realTimeHomepageCategoryCarouselRanker.rankResults(context)
    }

    override fun publishFeaturesComputeJob(
        requestId: String,
        rankingResponse: RealTimeRankingResponseWithMetaData<RankingCategory>,
        impressions: List<RankingCategory>,
    ) {
        val rankingContextMetaData = rankingResponse.rankingContextMetaData
        if (rankingContextMetaData != null) {
            val candidateIdentifierSet = impressions.mapToSet { it.getIdentifier() }
            featuresComputeJobPublisher.publish(
                listOf(
                    FeaturesComputeJob(
                        requestId = requestId,
                        rankingContextMetaData = rankingContextMetaData.copy(
                            categoryPathIdentifiers = rankingContextMetaData.categoryPathIdentifiers
                                ?.filter { it in candidateIdentifierSet },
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
