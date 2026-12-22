package com.faire.layout.ranking.systems.brandbased.homepagebrandcarousel

import com.faire.category.CategoryValidator
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.ranking.fromLayoutBrand
import com.faire.layout.ranking.systems.brandbased.homepagebrandcarousel.features.HomepageBrandCarouselFeaturesContext
import com.faire.layout.ranking.systems.brandbased.homepagebrandcarousel.features.HomepageBrandCarouselUserInteractionFeaturesContext
import com.faire.proto.data.Category
import com.faire.ranking.RankingBrand
import com.faire.ranking.RankingCategory
import com.faire.ranking.RankingSessionData
import com.faire.ranking.fromCategory
import com.faire.recommendations.activity.UserInteractionLogger
import com.faire.search.queryprocessing.QueryProcessResults
import com.faire.search.ranking.MetaDataDeserializer
import com.faire.search.ranking.RankingContextMetaData
import com.faire.search.ranking.RankingContextType
import com.faire.search.ranking.RankingSessionDataFetcher
import com.faire.search.ranking.SerializableContext
import com.faire.search.ranking.model.CandidateScoringModel
import com.faire.search.ranking.model.transform.CandidateSetTransformer
import com.faire.search.ranking.systems.brandbased.common.BrandRankingContext
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Ranking for homepage brand carousels
 */
class HomepageBrandCarouselRankingContext(
    sourceName: String,
    featuresContext: HomepageBrandCarouselFeaturesContext,
    userInteractionFeaturesContext: HomepageBrandCarouselUserInteractionFeaturesContext,
    val candidateScorer: CandidateScoringModel<RankingBrand>? = null,
    val candidateSetTransformer: CandidateSetTransformer<RankingBrand>? = null,
) : BrandRankingContext<HomepageBrandCarouselFeaturesContext, HomepageBrandCarouselUserInteractionFeaturesContext>(
    sourceName = sourceName,
    brandBasedFeaturesContext = featuresContext,
    userInteractionContext = userInteractionFeaturesContext,
),
    SerializableContext<RankingBrand> {

    override fun toMetaData(rankedCandidates: List<RankingBrand>): RankingContextMetaData {
        val featuresContext = getFeaturesContext()
        return RankingContextMetaData(
            sourceName = getSource(),
            contextType = RankingContextType.HOMEPAGE_BRAND_CAROUSEL_RANKING_CONTEXT.name,
            retailerToken = featuresContext.rankingSessionData.retailerToken,
            brandTokens = rankedCandidates.map { it.token },
            userVisitId = getUserInteractionFeaturesContext().userInteractionLog.visitId,
            categoryPathIdentifier = featuresContext.category?.pathIdentifier,
            containerName = featuresContext.containerName,
            queryProcessResults = featuresContext.queryProcessResults,
        )
    }

    /**
     * Factory for building [HomepageBrandCarouselRankingContext]
     */
    @Singleton
    class Factory @Inject internal constructor(
        private val userInteractionLogger: UserInteractionLogger,
        private val categoryValidator: CategoryValidator,
        private val layoutEntitiesProvider: LayoutEntitiesProvider,
        private val rankingSessionDataFetcher: RankingSessionDataFetcher,
    ) : MetaDataDeserializer<HomepageBrandCarouselRankingContext> {
        fun create(
            sourceName: String,
            retailer: RankingSessionData.RankingSessionDataRetailer?,
            brands: List<RankingBrand>,
            category: Category? = null,
            queryProcessResults: QueryProcessResults? = null,
            containerName: String? = null,
            candidateScorer: CandidateScoringModel<RankingBrand>? = null,
            candidateSetTransformer: CandidateSetTransformer<RankingBrand>? = null,
        ): HomepageBrandCarouselRankingContext {
            val featuresContext = HomepageBrandCarouselFeaturesContext(
                brands = brands,
                category = category?.let { RankingCategory.fromCategory(it) },
                queryProcessResults = queryProcessResults,
                containerName = containerName,
                rankingSessionData = rankingSessionDataFetcher.get(retailer),
            )

            val userInteractionFeaturesContext = HomepageBrandCarouselUserInteractionFeaturesContext(
                homepageBrandCarouselFeaturesContext = featuresContext,
                userInteractionLog = userInteractionLogger.getUserInteractions(),
            )

            return HomepageBrandCarouselRankingContext(
                sourceName,
                featuresContext,
                userInteractionFeaturesContext,
                candidateScorer,
                candidateSetTransformer,
            )
        }

        override fun getRankingContextType(): RankingContextType {
            return RankingContextType.HOMEPAGE_BRAND_CAROUSEL_RANKING_CONTEXT
        }

        override fun createFromMetaData(metaData: RankingContextMetaData): HomepageBrandCarouselRankingContext {
            val retailerToken = metaData.retailerToken
            val brandTokens = metaData.brandTokens
            val categoryPathIdentifier = metaData.categoryPathIdentifier

            requireNotNull(retailerToken) { "Retailer token is null in HomepageBrandCarouselRankingContext" }
            requireNotNull(brandTokens) {
                "Brand tokens is null in HomepageBrandCarouselRankingContext"
            }
            requireNotNull(categoryPathIdentifier) {
                "Category path identifier is null in HomepageBrandCarouselRankingContext"
            }

            val brandsMap = layoutEntitiesProvider.getLayoutBrandsByToken(brandTokens.toSet())
            val retailer = layoutEntitiesProvider.getLayoutRetailer(retailerToken)?.let {
                RankingSessionData.RankingSessionDataRetailer.fromLayoutRetailer(it)
            }
            return create(
                sourceName = metaData.sourceName,
                retailer = retailer,
                brands = brandTokens.mapNotNull { brandToken ->
                    brandsMap[brandToken]?.let { RankingBrand.fromLayoutBrand(it) }
                },
                category = categoryValidator.findValidCategory(categoryPathIdentifier),
                containerName = metaData.containerName,
                queryProcessResults = metaData.queryProcessResults,
            )
        }
    }
}
