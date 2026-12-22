package com.faire.layout.ranking

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.ranking.RankingBrand
import com.faire.ranking.RankingSessionData
import com.faire.recommendations.activity.UserInteractionLogger
import com.faire.search.ranking.MetaDataDeserializer
import com.faire.search.ranking.RankingContextMetaData
import com.faire.search.ranking.RankingContextType
import com.faire.search.ranking.RankingSessionDataFetcher
import com.faire.search.ranking.model.CandidateScoringModel
import com.faire.search.ranking.model.transform.CandidateSetTransformer
import com.faire.search.ranking.systems.brandbased.brandpagebrandcarousel.BrandPageBrandCarouselRankingContext
import com.faire.search.ranking.systems.brandbased.brandpagebrandcarousel.features.BrandPageBrandCarouselFeaturesContext
import com.faire.search.ranking.systems.brandbased.brandpagebrandcarousel.features.BrandPageBrandCarouselUserInteractionFeaturesContext
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Factory for creating a [BrandPageBrandCarouselRankingContext]
 */
@Singleton
class SimilarBrandsRankingContextFactory @Inject internal constructor(
    private val userInteractionLogger: UserInteractionLogger,
    private val dataLoader: DataLoader,
    private val rankingSessionDataFetcher: RankingSessionDataFetcher,
) : MetaDataDeserializer<BrandPageBrandCarouselRankingContext> {
    override fun getRankingContextType(): RankingContextType {
        return RankingContextType.BRAND_PAGE_BRAND_CAROUSEL
    }

    fun create(
        sourceName: String,
        retailer: RankingSessionData.RankingSessionDataRetailer?,
        brands: List<RankingBrand>,
        currentBrand: RankingBrand,
        candidateScorer: CandidateScoringModel<RankingBrand>? = null,
        candidateSetTransformer: CandidateSetTransformer<RankingBrand>? = null,
        visitId: String? = null,
        requestId: String? = null,
    ): BrandPageBrandCarouselRankingContext {
        val featuresContext = BrandPageBrandCarouselFeaturesContext(
            currentBrand = currentBrand,
            brands = brands,
            rankingSessionData = rankingSessionDataFetcher.get(retailer),
        )

        val userInteractionFeaturesContext = BrandPageBrandCarouselUserInteractionFeaturesContext(
            brandPageBrandCarouselFeaturesContext = featuresContext,
            userInteractionLog = userInteractionLogger.getUserInteractions(visitId),
        )

        return BrandPageBrandCarouselRankingContext(
            sourceName,
            featuresContext,
            userInteractionFeaturesContext,
            candidateScorer,
            candidateSetTransformer,
            requestId = requestId,
        )
    }

    override fun createFromMetaData(metaData: RankingContextMetaData): BrandPageBrandCarouselRankingContext {
        val retailerToken = metaData.retailerToken
        val currentBrandToken = metaData.currentBrandToken
        val brandTokens = metaData.brandTokens

        requireNotNull(retailerToken) { "Retailer token is null in BrandPageBrandCarouselRankingContext" }
        requireNotNull(currentBrandToken) {
            "Current brand token is null in BrandPageBrandCarouselRankingContext"
        }
        requireNotNull(brandTokens) { "Brand tokens is null in BrandPageBrandCarouselRankingContext" }

        val rankingBrandsMap = dataLoader.getRankingBrands((brandTokens + currentBrandToken).toSet())
            .associateBy { it.token }
        val retailer = dataLoader.getRankingSessionDataRetailer(retailerToken)
        return create(
            sourceName = metaData.sourceName,
            retailer = retailer,
            brands = brandTokens.mapNotNull { rankingBrandsMap[it] },
            currentBrand = rankingBrandsMap.getValue(currentBrandToken),
            visitId = metaData.userVisitId,
        )
    }

    interface DataLoader {
        fun getRankingBrands(brandTokens: Set<Token<BRAND>>): Set<RankingBrand>
        fun getRankingSessionDataRetailer(retailerToken: Token<RETAILER>): RankingSessionData.RankingSessionDataRetailer?
    }
}
