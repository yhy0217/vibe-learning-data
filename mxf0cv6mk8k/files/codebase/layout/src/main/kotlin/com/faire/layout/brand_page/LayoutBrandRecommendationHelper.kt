package com.faire.layout.brand_page

import com.faire.address.Continent
import com.faire.address.Country
import com.faire.brand.BrandRecommendationHelper
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireCache
import com.faire.events.ImpressionsRecorder
import com.faire.layout.persistence.DbBrand.Companion.getBrandsByTokens
import com.faire.layout.ranking.RealTimeCandidateRanker
import com.faire.layout.ranking.fromLayoutBrand
import com.faire.layout.ranking.models.HomepageBrandScorer
import com.faire.ranking.RankingBrand
import com.faire.ranking.models.BrandRecommendationScorer.RETAILER_BRAND_MULTI_TOWER_EMBEDDING_V2_DOT_PRODUCT_WITH_MAYBE_FALLBACK
import com.faire.recommendations.BrandSimilarity
import com.faire.recommendations.RecommendableBrandsFilter
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.data_providers.StoreTypeBrandRecommendation
import com.faire.settings.RankingSettingV2
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutBrandRecommendationHelper @Inject constructor(
    private val brandSimilarity: BrandSimilarity,
    private val recommendableBrandsFilter: RecommendableBrandsFilter,
    private val wireCache: WireCache,
    private val brandRanker: RealTimeCandidateRanker<RankingBrand>,
    private val settings: Settings,
    private val homepageBrandScorerFactory: HomepageBrandScorer.Factory,
) : BrandRecommendationHelper {
    @Deprecated(
        "Use getSimilarBrandsKNN instead." +
            "Personalization team is considering deprecating this deepFM-based similar brands method.",
    )
    override fun getSimilarBrands(
        brandToken: Token<BRAND>,
        maxResults: Int,
        retailerCountry: Country?,
    ): List<Token<BRAND>> = brandSimilarity.similarBrands(brandToken, maxResults, retailerCountry)

    override fun getSimilarBrandsKNN(
        brandToken: Token<BRAND>,
        retailer: RecommenderRetailer,
        requestId: String,
        sourceName: String,
        shouldAddFallback: Boolean,
        useMultiTowerV2: Boolean,
        useNtrRelevance: Boolean,
        useNewBrandSources: Boolean,
    ): List<Token<BRAND>> = brandSimilarity.similarBrandsKNN(
        brandToken = brandToken,
        retailer = retailer,
        requestId = requestId,
        sourceName = sourceName,
        shouldAddFallback = shouldAddFallback,
        useMultiTowerV2 = useMultiTowerV2,
        useNtrRelevance = useNtrRelevance,
        useNewBrandSources = useNewBrandSources,
    )

    override fun getWeeklyBrandsForRetailer(retailerToken: String): List<Token<BRAND>> {
        TODO("Not yet implemented")
    }

    override fun getBestSellingBrandsInStoreTypeByContinent(
        continent: Continent,
        storeType: String,
    ): Map<Token<BRAND>, Long> {
        TODO("Not yet implemented")
    }

    override fun getStoreTypeBrandRecommendations(): List<StoreTypeBrandRecommendation> {
        TODO("Not yet implemented")
    }

    override fun applyHomepageRankerToBrands(
        unrankedBrandTokens: List<Token<BRAND>>,
        sourceName: String,
        retailer: RecommenderRetailer,
        maxBrandsToTake: Int,
    ): List<Token<BRAND>> {
        val tokensToRank = unrankedBrandTokens.take(
            settings.get(RankingSettingV2.MAX_RECORDS_TO_RANK_WITH_REALTIME_RANKER),
        )
        val filteredBrandTokens = recommendableBrandsFilter.filter(
            brandTokensToFilter = tokensToRank,
            maxResults = maxBrandsToTake,
        )
        val tokenToBrands = wireCache.getBrandsByTokens(filteredBrandTokens)

        val searchBrands = tokensToRank
            .mapNotNull { tokenToBrands[it] }
            .map { RankingBrand.fromLayoutBrand(it) }
        val shouldLogImpressionFeatures = settings.get(RankingSettingV2.SHOULD_LOG_HOMEPAGE_IMPRESSION_FEATURES)

        val defaultBrandScorer = homepageBrandScorerFactory.create(
            requestId = ImpressionsRecorder.generateRequestId(),
            scorer = RETAILER_BRAND_MULTI_TOWER_EMBEDDING_V2_DOT_PRODUCT_WITH_MAYBE_FALLBACK,
            retailer = retailer,
        )
        return brandRanker.rankResultsAndLogImpressions(
            sourceName = sourceName,
            retailer = retailer,
            candidates = searchBrands,
            candidatesToTake = maxBrandsToTake,
            shouldLogImpressionFeatures = shouldLogImpressionFeatures,
            impressionsLogger = {},
            candidateScorer = defaultBrandScorer,
        ).map { it.token }
    }
}
