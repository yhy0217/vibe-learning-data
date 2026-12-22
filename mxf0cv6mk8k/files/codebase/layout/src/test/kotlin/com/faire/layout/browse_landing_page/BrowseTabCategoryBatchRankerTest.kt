package com.faire.layout.browse_landing_page

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Category
import com.faire.proto.layout.LayoutRetailer
import com.faire.ranking.models.CategoryRecommendationScorer.RETAILER_CATEGORY_MULTI_TOWER_EMBEDDING_V2_DOT_PRODUCT_WITH_MAYBE_FALLBACK
import com.faire.recommendations.CategoryRecommendationHelper
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.categories.RetailerCategoryEmbeddingScorer
import com.faire.recommendations.categories.RetailerRecommendedCategoryResolver
import com.faire.recommendations.data_providers.CategoryGmvByStoreTypeProvider
import com.faire.recommendations.fromLayoutRetailer
import com.faire.retailers.RetailerStoreTypeFetcher
import com.faire.retailers.StyleQuizStoreTypeFetcher
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
internal class BrowseTabCategoryBatchRankerTest {
    private val retailerRecommendedCategoryResolver = mockk<RetailerRecommendedCategoryResolver>()
    private val retailerCategoryEmbeddingScorer = mockk<RetailerCategoryEmbeddingScorer>()
    private val styleQuizStoreTypeFetcher = mockk<StyleQuizStoreTypeFetcher>()
    private val retailerStoreTypeFetcher = mockk<RetailerStoreTypeFetcher>()
    private val categoryRecommendationHelper = mockk<CategoryRecommendationHelper>()

    private val batchRanker = BrowseTabCategoryBatchRanker(
        retailerRecommendedCategoryResolver = retailerRecommendedCategoryResolver,
        retailerCategoryEmbeddingScorer = retailerCategoryEmbeddingScorer,
        styleQuizStoreTypeFetcher = styleQuizStoreTypeFetcher,
        retailerStoreTypeFetcher = retailerStoreTypeFetcher,
        categoryRecommendationHelper = categoryRecommendationHelper,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val retailer = RecommenderRetailer.fromLayoutRetailer(
        LayoutRetailer(token = retailerToken.id, name = "Test Retailer", countryCode = "USA"),
    )

    @Test
    fun `empty candidate collection skips all downstream lookups`() {
        val ranker = batchRanker.createRequestRanker(retailer = retailer, candidateCategories = listOf())

        with(ranker) {
            assertThat(rankC1s(listOf())).isEmpty()
            assertThat(rankC2s(listOf(), maxCategories = 8)).isEmpty()
        }
    }

    @Test
    fun `scores deduplicated paths once and ranks descending by score then pathIdentifier`() {
        var availabilityChecks = 0
        var storeTypeFetches = 0
        var scoringCalls = 0
        var scoredPaths = listOf<String>()

        every {
            retailerRecommendedCategoryResolver.isRetailerV2EmbeddingAvailable(retailer.token, retailer.country)
        } answers {
            availabilityChecks++
            true
        }
        every { styleQuizStoreTypeFetcher.getStyleQuizStoreType(retailer.token) } answers {
            storeTypeFetches++
            "BOUTIQUE"
        }
        val scoreByPath = mapOf(
            "women" to 0.4,
            "men" to 0.9,
            "women|dresses" to 0.5,
            "women|tops" to 0.5,
            "women|jackets" to 0.8,
            "apparel|preorder" to 0.6,
        )
        every {
            retailerCategoryEmbeddingScorer.score(
                scorer = RETAILER_CATEGORY_MULTI_TOWER_EMBEDDING_V2_DOT_PRODUCT_WITH_MAYBE_FALLBACK,
                retailerToken = retailer.token,
                country = retailer.country,
                storeType = "BOUTIQUE",
                requestId = any(),
                pathIdentifiers = any(),
            )
        } answers {
            scoringCalls++
            scoredPaths = arg(5)
            scoredPaths.map { scoreByPath.getValue(it) }
        }

        val women = category("women")
        val men = category("men")
        val womenC2s = listOf(
            category("women|dresses"),
            category("women|tops"),
            category("women|jackets"),
            category("apparel|preorder"),
        )
        val duplicatePreorder = category("apparel|preorder")

        val ranker = batchRanker.createRequestRanker(
            retailer = retailer,
            candidateCategories = listOf(women, men) + womenC2s + listOf(duplicatePreorder),
        )

        assertThat(availabilityChecks).isEqualTo(1)
        assertThat(storeTypeFetches).isEqualTo(1)
        assertThat(scoringCalls).isEqualTo(1)
        assertThat(scoredPaths).containsExactly(
            "women",
            "men",
            "women|dresses",
            "women|tops",
            "women|jackets",
            "apparel|preorder",
        )
        assertThat(ranker.rankC1s(listOf(women, men)).map { it.pathIdentifier }).containsExactly("men", "women")
        assertThat(ranker.rankC2s(womenC2s, maxCategories = 3).map { it.pathIdentifier }).containsExactly(
            "women|jackets",
            "apparel|preorder",
            "women|tops",
        )
    }

    @Test
    fun `keeps retrieval order for C1s and C2s when scoring throws`() {
        every {
            retailerRecommendedCategoryResolver.isRetailerV2EmbeddingAvailable(retailer.token, retailer.country)
        } returns true
        every { styleQuizStoreTypeFetcher.getStyleQuizStoreType(retailer.token) } returns "BOUTIQUE"
        every {
            retailerCategoryEmbeddingScorer.score(
                scorer = RETAILER_CATEGORY_MULTI_TOWER_EMBEDDING_V2_DOT_PRODUCT_WITH_MAYBE_FALLBACK,
                retailerToken = retailer.token,
                country = retailer.country,
                storeType = "BOUTIQUE",
                requestId = any(),
                pathIdentifiers = any(),
            )
        } throws IllegalStateException("scoring failed")

        val c1s = listOf(category("women"), category("men"))
        val c2s = listOf(category("women|tops"), category("women|dresses"), category("women|jackets"))

        val ranker = batchRanker.createRequestRanker(retailer = retailer, candidateCategories = c1s + c2s)

        assertThat(ranker.rankC1s(c1s).map { it.pathIdentifier }).containsExactly("women", "men")
        assertThat(ranker.rankC2s(c2s, maxCategories = 2).map { it.pathIdentifier })
            .containsExactly("women|tops", "women|dresses")
    }

    @Test
    fun `ranks by descending pathIdentifier when the scorer returns its default score for every category`() {
        every {
            retailerRecommendedCategoryResolver.isRetailerV2EmbeddingAvailable(retailer.token, retailer.country)
        } returns true
        every { styleQuizStoreTypeFetcher.getStyleQuizStoreType(retailer.token) } returns "BOUTIQUE"
        every {
            retailerCategoryEmbeddingScorer.score(
                scorer = RETAILER_CATEGORY_MULTI_TOWER_EMBEDDING_V2_DOT_PRODUCT_WITH_MAYBE_FALLBACK,
                retailerToken = retailer.token,
                country = retailer.country,
                storeType = "BOUTIQUE",
                requestId = any(),
                pathIdentifiers = any(),
            )
        } answers { arg<List<String>>(5).map { -100.0 } }

        val c1s = listOf(category("men"), category("women"))
        val c2s = listOf(category("women|dresses"), category("women|tops"), category("women|jackets"))

        val ranker = batchRanker.createRequestRanker(retailer = retailer, candidateCategories = c1s + c2s)

        assertThat(ranker.rankC1s(c1s).map { it.pathIdentifier }).containsExactly("women", "men")
        assertThat(ranker.rankC2s(c2s, maxCategories = 2).map { it.pathIdentifier })
            .containsExactly("women|tops", "women|jackets")
    }

    @Test
    fun `falls back to store-type GMV for C1s and original order for C2s when V2 embedding is unavailable`() {
        var availabilityChecks = 0
        every {
            retailerRecommendedCategoryResolver.isRetailerV2EmbeddingAvailable(retailer.token, retailer.country)
        } answers {
            availabilityChecks++
            false
        }
        every { retailerStoreTypeFetcher.getStoreType(retailer.token) } returns null
        every {
            categoryRecommendationHelper.getTopCategoriesByStoreType(CategoryGmvByStoreTypeProvider.DEFAULT_STORE_TYPE)
        } returns mapOf(
            "gifts" to 500L,
            "home_decor" to 100L,
        )

        val homeDecor = category("home_decor")
        val gifts = category("gifts")
        val c2s = listOf(category("home_decor|a"), category("home_decor|b"), category("home_decor|c"))

        val ranker = batchRanker.createRequestRanker(
            retailer = retailer,
            candidateCategories = listOf(homeDecor, gifts) + c2s,
        )

        assertThat(availabilityChecks).isEqualTo(1)
        assertThat(ranker.rankC1s(listOf(homeDecor, gifts)).map { it.pathIdentifier })
            .containsExactly("gifts", "home_decor")
        assertThat(ranker.rankC2s(c2s, maxCategories = 2).map { it.pathIdentifier })
            .containsExactly("home_decor|a", "home_decor|b")
    }

    private fun category(pathIdentifier: String): Category = Category(
        pathIdentifier = pathIdentifier,
        name = pathIdentifier,
    )
}
