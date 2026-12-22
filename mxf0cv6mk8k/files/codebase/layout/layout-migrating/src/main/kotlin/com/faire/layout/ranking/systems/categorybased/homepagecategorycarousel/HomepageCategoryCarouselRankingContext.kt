package com.faire.layout.ranking.systems.categorybased.homepagecategorycarousel

import com.faire.category.CategoryValidator
import com.faire.category.navigation.NavigationTreeService
import com.faire.layout.ranking.systems.categorybased.homepagecategorycarousel.features.HomepageCategoryCarouselUserInteractionFeaturesContext
import com.faire.ranking.RankingCategory
import com.faire.ranking.RankingSessionData
import com.faire.ranking.fromCategory
import com.faire.recommendations.activity.UserInteractionLogger
import com.faire.search.ranking.MetaDataDeserializer
import com.faire.search.ranking.RankingContextMetaData
import com.faire.search.ranking.RankingContextType
import com.faire.search.ranking.RankingSessionDataFetcher
import com.faire.search.ranking.SerializableContext
import com.faire.search.ranking.model.CandidateScoringModel
import com.faire.search.ranking.model.transform.CandidateSetTransformer
import com.faire.search.ranking.systems.categorybased.common.CategoryRankingContext
import com.faire.search.ranking.systems.categorybased.homepagecategorycarousel.features.HomepageCategoryCarouselFeaturesContext
import com.faire.search.retailers.SearchRetailerFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Ranking for homepage category carousels
 */
class HomepageCategoryCarouselRankingContext(
    sourceName: String,
    featuresContext: HomepageCategoryCarouselFeaturesContext,
    userInteractionFeaturesContext: HomepageCategoryCarouselUserInteractionFeaturesContext,
    val candidateScorer: CandidateScoringModel<RankingCategory>? = null,
    val candidateSetTransformer: CandidateSetTransformer<RankingCategory>? = null,
) : CategoryRankingContext<
    HomepageCategoryCarouselFeaturesContext,
    HomepageCategoryCarouselUserInteractionFeaturesContext,
    >(
    sourceName = sourceName,
    categoryBasedFeaturesContext = featuresContext,
    userInteractionContext = userInteractionFeaturesContext,
),
    SerializableContext<RankingCategory> {

    override fun toMetaData(rankedCandidates: List<RankingCategory>): RankingContextMetaData {
        val featuresContext = getFeaturesContext()
        return RankingContextMetaData(
            sourceName = getSource(),
            contextType = RankingContextType.HOMEPAGE_CATEGORY_CAROUSEL_RANKING_CONTEXT.name,
            retailerToken = featuresContext.rankingSessionData.retailerToken,
            categoryPathIdentifiers = rankedCandidates.map { it.pathIdentifier },
            userVisitId = getUserInteractionFeaturesContext().userInteractionLog.visitId,
            containerName = featuresContext.containerName,
        )
    }

    /**
     * Factory for building [HomepageCategoryCarouselRankingContext]
     */
    @Singleton
    class Factory @Inject internal constructor(
        private val userInteractionLogger: UserInteractionLogger,
        private val categoryValidator: CategoryValidator,
        private val searchRetailerFetcher: SearchRetailerFetcher,
        private val rankingSessionDataFetcher: RankingSessionDataFetcher,
        private val navigationTreeService: NavigationTreeService,
    ) : MetaDataDeserializer<HomepageCategoryCarouselRankingContext> {
        fun create(
            sourceName: String,
            retailer: RankingSessionData.RankingSessionDataRetailer?,
            categories: List<RankingCategory>,
            containerName: String? = null,
            candidateScorer: CandidateScoringModel<RankingCategory>? = null,
            candidateSetTransformer: CandidateSetTransformer<RankingCategory>? = null,
        ): HomepageCategoryCarouselRankingContext {
            val featuresContext = HomepageCategoryCarouselFeaturesContext(
                categories = categories,
                containerName = containerName,
                rankingSessionData = rankingSessionDataFetcher.get(retailer),
            )

            val userInteractionFeaturesContext = HomepageCategoryCarouselUserInteractionFeaturesContext(
                featuresContext,
                userInteractionLogger.getUserInteractions(),
            )

            return HomepageCategoryCarouselRankingContext(
                sourceName,
                featuresContext,
                userInteractionFeaturesContext,
                candidateScorer,
                candidateSetTransformer,
            )
        }

        override fun getRankingContextType(): RankingContextType {
            return RankingContextType.HOMEPAGE_CATEGORY_CAROUSEL_RANKING_CONTEXT
        }

        override fun createFromMetaData(metaData: RankingContextMetaData): HomepageCategoryCarouselRankingContext {
            val retailerToken = metaData.retailerToken
            val categoryPathIdentifiers = metaData.categoryPathIdentifiers

            requireNotNull(retailerToken) { "Retailer token is null in HomepageCategoryCarouselRankingContext" }
            requireNotNull(categoryPathIdentifiers) {
                "Category path identifiers is null in HomepageCategoryCarouselRankingContext"
            }

            val navigationTree = navigationTreeService.getTree(retailerToken)
            val categories = categoryPathIdentifiers
                .mapNotNull { categoryPathIdentifier ->
                    categoryValidator.findValidCategory(categoryPathIdentifier, navigationTree)
                }
                .map { RankingCategory.fromCategory(it) }

            val rankingSessionDataRetailer = searchRetailerFetcher.getSearchRetailer(retailerToken)?.let {
                RankingSessionData.RankingSessionDataRetailer.fromSearchRetailer(it)
            }
            return create(
                sourceName = metaData.sourceName,
                retailer = rankingSessionDataRetailer,
                categories = categories,
                containerName = metaData.containerName,
            )
        }
    }
}
