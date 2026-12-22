package com.faire.layout.recommendations

import com.faire.brand.ActiveApparelBrandTokensCache
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.ranking.SimilarBrandsRanker
import com.faire.layout.ranking.fromLayoutBrand
import com.faire.layout.shop_by_attributes.SimilarAttributeBrandsDynamoBackendDataProvider
import com.faire.layout.shop_by_attributes.TopProductAttributesForBrandsDynamoBackendDataProvider
import com.faire.localization.StringTranslator
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.layout.LayoutBrand
import com.faire.ranking.RankingBrand
import com.faire.recommendations.RecommendableBrandsFilter
import com.faire.recommendations.RecommenderRetailer
import com.faire.settings.RankingSettingV2
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_INPUT_FOR_RANKER = 100
private const val SOURCE_NAME = "brands-with-similar-styles-carousel"
private const val MAX_BRANDS_FOR_CAROUSEL = 20
private const val MIN_BRANDS_FOR_CAROUSEL = 5

@Singleton
class BrandsWithSimilarAttributesRecommendationService @Inject internal constructor(
    private val activeApparelBrandTokensCache: ActiveApparelBrandTokensCache,
    private val brandToTopApparelAttributesProvider: TopProductAttributesForBrandsDynamoBackendDataProvider,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val recommendableBrandsFilter: RecommendableBrandsFilter,
    private val settings: Settings,
    private val similarAttributeBrandsProvider: SimilarAttributeBrandsDynamoBackendDataProvider,
    private val similarBrandsRanker: SimilarBrandsRanker,
    private val stringTranslator: StringTranslator,
) {
    /**
     * Carousel payload independent of [com.faire.proto.data.LayoutElement] used by
     * [com.faire.layout.brand_page.BrandPageBrandsWithSimilarAttributesSduiRecommender].
     */
    data class Carousel(
        val mainText: String,
        val onClickEventName: String,
        val brandTokens: List<Token<BRAND>>,
        val componentContainerDefinition: ComponentContainerDefinition?,
    )

    fun resolveCarousel(
        brandToken: Token<BRAND>,
        retailer: RecommenderRetailer?,
        requestId: String?,
        currentBrand: LayoutBrand,
        platformId: String,
    ): Carousel? {
        if (!activeApparelBrandTokensCache.isApparelBrand(brandToken)) return null

        val attribute = brandToTopApparelAttributesProvider.getBrandAttribute(brandToken.id)

        val candidateBrandTokens = similarAttributeBrandsProvider.get(setOf(brandToken.id))[brandToken.id]
            ?.asSequence()
            ?.map { it.toToken<BRAND>() }
            ?.filter { it != brandToken }
            ?.take(MAX_INPUT_FOR_RANKER)
            ?.toList()
            ?: return null

        val rankedBrandTokens = getRankedBrandTokens(
            requestId = requestId.orEmpty(),
            retailer = retailer,
            currentBrand = currentBrand,
            brandTokens = candidateBrandTokens,
        )

        if (rankedBrandTokens.size < MIN_BRANDS_FOR_CAROUSEL) return null

        val onClickEventName = if (attribute == null) {
            "${platformId}_brands_with_similar_styles_carousel"
        } else {
            "${platformId}_brands_with_similar_styles_${attribute}_carousel"
        }

        return Carousel(
            mainText = stringTranslator.get("shop_by_attribute.brand_page_carousel.title"),
            onClickEventName = onClickEventName,
            brandTokens = rankedBrandTokens,
            componentContainerDefinition = ComponentContainerDefinitionConverter.getComponentContainerDefinition(onClickEventName),
        )
    }

    private fun getRankedBrandTokens(
        requestId: String,
        retailer: RecommenderRetailer?,
        currentBrand: LayoutBrand,
        brandTokens: List<Token<BRAND>>,
    ): List<Token<BRAND>> {
        val tokensToRank = brandTokens.take(settings.get(RankingSettingV2.MAX_RECORDS_TO_RANK_WITH_REALTIME_RANKER))
        val filteredBrandTokens = recommendableBrandsFilter.filter(
            brandTokensToFilter = tokensToRank,
            maxResults = MAX_INPUT_FOR_RANKER,
        )
        val rankingBrands = layoutEntitiesProvider.getLayoutBrands(filteredBrandTokens)
            .map { RankingBrand.fromLayoutBrand(it) }
        return similarBrandsRanker.rankResultsAndLogImpressions(
            requestId = requestId,
            sourceName = SOURCE_NAME,
            retailer = retailer,
            brands = rankingBrands,
            currentBrand = RankingBrand.fromLayoutBrand(currentBrand),
            brandsToTake = MAX_BRANDS_FOR_CAROUSEL,
            logFeatureImpressions = false,
        ).map { it.token }
    }
}
