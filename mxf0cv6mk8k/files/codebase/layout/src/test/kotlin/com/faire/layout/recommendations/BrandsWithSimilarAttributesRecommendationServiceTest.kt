package com.faire.layout.recommendations

import com.faire.brand.ActiveApparelBrandTokensCache
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.ranking.SimilarBrandsRanker
import com.faire.layout.shop_by_attributes.SimilarAttributeBrandsDynamoBackendDataProvider
import com.faire.layout.shop_by_attributes.TopProductAttributesForBrandsDynamoBackendDataProvider
import com.faire.localization.StringTranslator
import com.faire.proto.data.Brand
import com.faire.proto.layout.LayoutBrand
import com.faire.ranking.RankingBrand
import com.faire.recommendations.RecommendableBrandsFilter
import com.faire.settings.RankingSettingV2
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandsWithSimilarAttributesRecommendationServiceTest {
    private val activeApparelBrandTokensCache = mockk<ActiveApparelBrandTokensCache>()
    private val brandToTopApparelAttributesProvider = mockk<TopProductAttributesForBrandsDynamoBackendDataProvider>()
    private val layoutEntitiesProvider = mockk<LayoutEntitiesProvider>()
    private val recommendableBrandsFilter = mockk<RecommendableBrandsFilter>()
    private val settings = mockk<Settings>()
    private val similarAttributeBrandsProvider = mockk<SimilarAttributeBrandsDynamoBackendDataProvider>()
    private val similarBrandsRanker = mockk<SimilarBrandsRanker>()
    private val stringTranslator = mockk<StringTranslator>()

    private val service = BrandsWithSimilarAttributesRecommendationService(
        activeApparelBrandTokensCache = activeApparelBrandTokensCache,
        brandToTopApparelAttributesProvider = brandToTopApparelAttributesProvider,
        layoutEntitiesProvider = layoutEntitiesProvider,
        recommendableBrandsFilter = recommendableBrandsFilter,
        settings = settings,
        similarAttributeBrandsProvider = similarAttributeBrandsProvider,
        similarBrandsRanker = similarBrandsRanker,
        stringTranslator = stringTranslator,
    )

    private val brandToken = Token.generate<BRAND>()
    private val neighborTokens = List(5) { Token.generate<BRAND>() }

    @Test
    fun `resolveCarousel ranks logged-out apparel neighbors with a null retailer`() {
        val currentBrand = layoutBrand(brandToken, "Seed")
        val neighborBrands = neighborTokens.map { layoutBrand(it) }
        val rankedNeighborTokens = neighborTokens.reversed()

        every { activeApparelBrandTokensCache.isApparelBrand(brandToken) } returns true
        every { brandToTopApparelAttributesProvider.getBrandAttribute(brandToken.id) } returns "Aesthetic:Bohemian"
        every { similarAttributeBrandsProvider.get(setOf(brandToken.id)) } returns mapOf(
            brandToken.id to neighborTokens.map { it.id },
        )
        every { settings.get(RankingSettingV2.MAX_RECORDS_TO_RANK_WITH_REALTIME_RANKER) } returns 100
        every {
            recommendableBrandsFilter.filter(
                brandTokensToFilter = neighborTokens,
                maxResults = 100,
            )
        } returns neighborTokens
        every { layoutEntitiesProvider.getLayoutBrands(neighborTokens) } returns neighborBrands
        every {
            similarBrandsRanker.rankResultsAndLogImpressions(
                requestId = "req-logged-out",
                sourceName = "brands-with-similar-styles-carousel",
                retailer = null,
                brands = any(),
                currentBrand = any(),
                brandsToTake = 20,
                logFeatureImpressions = false,
            )
        } returns rankedNeighborTokens.map { rankingBrand(it) }
        every { stringTranslator.get("shop_by_attribute.brand_page_carousel.title") } returns
            "Brands with similar styles"

        val carousel = service.resolveCarousel(
            brandToken = brandToken,
            retailer = null,
            requestId = "req-logged-out",
            currentBrand = currentBrand,
            platformId = "web",
        )

        assertThat(carousel).isNotNull()
        with(carousel!!) {
            assertThat(mainText).isEqualTo("Brands with similar styles")
            assertThat(onClickEventName).isEqualTo("web_brands_with_similar_styles_Aesthetic:Bohemian_carousel")
            assertThat(brandTokens).containsExactlyElementsOf(rankedNeighborTokens)
        }
    }

    private fun layoutBrand(token: Token<BRAND>, name: String = "Neighbor"): LayoutBrand {
        return LayoutBrand(
            token = token.id,
            name = name,
            primaryCategory = Brand.PrimaryCategory.APPAREL,
        )
    }

    private fun rankingBrand(token: Token<BRAND>): RankingBrand {
        return mockk {
            every { this@mockk.token } returns token
        }
    }
}
