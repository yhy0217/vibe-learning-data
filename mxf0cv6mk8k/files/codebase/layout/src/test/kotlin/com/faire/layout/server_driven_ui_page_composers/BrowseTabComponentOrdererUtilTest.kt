package com.faire.layout.server_driven_ui_page_composers

import com.faire.category.CategoryTree
import com.faire.category.CategoryUrlIds.C1_APPAREL
import com.faire.category.CategoryUrlIds.C1_HOME_DECOR
import com.faire.category.CategoryUrlIds.C1_KIDS_BABY
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Category
import com.faire.recommendations.CategoryRecommendationHelper
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.data_providers.CategoryGmvByStoreTypeProvider
import com.faire.retailers.RetailerStoreTypeFetcher
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SOURCE_NAME = "BrowseTabC1C2ComponentsProducerRecommender"
private val RETAILER_TOKEN = "retailer_token".toToken<RETAILER>()
private const val APPAREL_STORE_TYPE = "APPAREL_STORE"

@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
internal class BrowseTabComponentOrdererUtilTest {
    private val categoryRecommendationHelper = mockk<CategoryRecommendationHelper>()
    private val navigationTree = mockk<CategoryTree>()
    private val recommenderRetailer = mockk<RecommenderRetailer>()
    private val retailerStoreTypeFetcher = mockk<RetailerStoreTypeFetcher>()
    private val browseTabComponentOrdererUtil = BrowseTabComponentOrdererUtil(retailerStoreTypeFetcher)

    @BeforeEach
    fun setUp() {
        every { recommenderRetailer.token } returns RETAILER_TOKEN
        // Default GMV-fallback stubs. Tests that exercise the fallback override these.
        every { retailerStoreTypeFetcher.getStoreType(RETAILER_TOKEN) } returns null
        every {
            categoryRecommendationHelper.getTopCategoriesByStoreType(CategoryGmvByStoreTypeProvider.DEFAULT_STORE_TYPE)
        } returns mapOf()
    }

    @Test
    fun `rankC1Categories returns empty when input is empty`() {
        val result = browseTabComponentOrdererUtil.rankC1Categories(
            candidateCategories = listOf(),
            recommenderRetailer = recommenderRetailer,
            navigationTree = navigationTree,
            categoryRecommendationHelper = categoryRecommendationHelper,
            sourceName = SOURCE_NAME,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `rankC1Categories orders C1s by ranker output`() {
        val homeDecorCategory = category(C1_HOME_DECOR)
        val apparelCategory = category(C1_APPAREL)
        val kidsBabyCategory = category(C1_KIDS_BABY)
        stubRankerReturns(
            input = listOf(homeDecorCategory, apparelCategory, kidsBabyCategory),
            output = listOf(apparelCategory, kidsBabyCategory, homeDecorCategory),
        )

        val result = browseTabComponentOrdererUtil.rankC1Categories(
            candidateCategories = listOf(homeDecorCategory, apparelCategory, kidsBabyCategory),
            recommenderRetailer = recommenderRetailer,
            navigationTree = navigationTree,
            categoryRecommendationHelper = categoryRecommendationHelper,
            sourceName = SOURCE_NAME,
        )

        assertThat(result.identifiers()).containsExactly(
            C1_APPAREL,
            C1_KIDS_BABY,
            C1_HOME_DECOR,
        )
    }

    @Test
    fun `rankC1Categories drops C1s the ranker omits`() {
        val homeDecorCategory = category(C1_HOME_DECOR)
        val apparelCategory = category(C1_APPAREL)
        val kidsBabyCategory = category(C1_KIDS_BABY)
        // Ranker keeps only apparel; home_decor and kids_baby fall below the cutoff. We pass
        // no cutoff in production today, so this only fires if a future caller opts in.
        stubRankerReturns(
            input = listOf(homeDecorCategory, apparelCategory, kidsBabyCategory),
            output = listOf(apparelCategory),
        )

        val result = browseTabComponentOrdererUtil.rankC1Categories(
            candidateCategories = listOf(homeDecorCategory, apparelCategory, kidsBabyCategory),
            recommenderRetailer = recommenderRetailer,
            navigationTree = navigationTree,
            categoryRecommendationHelper = categoryRecommendationHelper,
            sourceName = SOURCE_NAME,
        )

        assertThat(result.identifiers()).containsExactly(C1_APPAREL)
    }

    @Test
    fun `rankC1Categories forwards correct ranker arguments`() {
        val homeDecorCategory = category(C1_HOME_DECOR)
        // Match exact ranker arguments. Drift in sourceName, useV2, retailer, or categoryTree
        // makes the stub miss and fails this test.
        every {
            categoryRecommendationHelper.rankCategoriesForRetailerEmbeddingBased(
                categories = listOf(homeDecorCategory),
                retailer = recommenderRetailer,
                sourceName = SOURCE_NAME,
                useV2 = true,
                categoryTree = navigationTree,
                minCutoffScore = any(),
                minCandidatesToTake = any(),
                maxCategories = any(),
                fallback = any(),
            )
        } returns listOf(homeDecorCategory)

        browseTabComponentOrdererUtil.rankC1Categories(
            candidateCategories = listOf(homeDecorCategory),
            recommenderRetailer = recommenderRetailer,
            navigationTree = navigationTree,
            categoryRecommendationHelper = categoryRecommendationHelper,
            sourceName = SOURCE_NAME,
        )
    }

    @Test
    fun `rankC1Categories fallback sorts candidates by store-type GMV when embedding is unavailable`() {
        val homeDecorCategory = category(C1_HOME_DECOR)
        val apparelCategory = category(C1_APPAREL)
        val kidsBabyCategory = category(C1_KIDS_BABY)
        every { retailerStoreTypeFetcher.getStoreType(RETAILER_TOKEN) } returns APPAREL_STORE_TYPE
        every { categoryRecommendationHelper.getTopCategoriesByStoreType(APPAREL_STORE_TYPE) } returns mapOf(
            C1_APPAREL to 300L,
            C1_HOME_DECOR to 100L,
            C1_KIDS_BABY to 200L,
        )
        stubRankerInvokesFallback()

        val result = browseTabComponentOrdererUtil.rankC1Categories(
            candidateCategories = listOf(homeDecorCategory, apparelCategory, kidsBabyCategory),
            recommenderRetailer = recommenderRetailer,
            navigationTree = navigationTree,
            categoryRecommendationHelper = categoryRecommendationHelper,
            sourceName = SOURCE_NAME,
        )

        assertThat(result.identifiers()).containsExactly(C1_APPAREL, C1_KIDS_BABY, C1_HOME_DECOR)
    }

    @Test
    fun `rankC1Categories fallback uses default store type when retailer has no store type`() {
        val homeDecorCategory = category(C1_HOME_DECOR)
        val apparelCategory = category(C1_APPAREL)
        every { retailerStoreTypeFetcher.getStoreType(RETAILER_TOKEN) } returns null
        every {
            categoryRecommendationHelper.getTopCategoriesByStoreType(CategoryGmvByStoreTypeProvider.DEFAULT_STORE_TYPE)
        } returns mapOf(
            C1_APPAREL to 50L,
            C1_HOME_DECOR to 75L,
        )
        stubRankerInvokesFallback()

        val result = browseTabComponentOrdererUtil.rankC1Categories(
            candidateCategories = listOf(apparelCategory, homeDecorCategory),
            recommenderRetailer = recommenderRetailer,
            navigationTree = navigationTree,
            categoryRecommendationHelper = categoryRecommendationHelper,
            sourceName = SOURCE_NAME,
        )

        assertThat(result.identifiers()).containsExactly(C1_HOME_DECOR, C1_APPAREL)
    }

    @Test
    fun `rankC1Categories fallback preserves recommender order when GMV table is empty`() {
        val homeDecorCategory = category(C1_HOME_DECOR)
        val apparelCategory = category(C1_APPAREL)
        // setUp already stubs an empty GMV map for the default store type.
        stubRankerInvokesFallback()

        val result = browseTabComponentOrdererUtil.rankC1Categories(
            candidateCategories = listOf(homeDecorCategory, apparelCategory),
            recommenderRetailer = recommenderRetailer,
            navigationTree = navigationTree,
            categoryRecommendationHelper = categoryRecommendationHelper,
            sourceName = SOURCE_NAME,
        )

        assertThat(result.identifiers()).containsExactly(C1_HOME_DECOR, C1_APPAREL)
    }

    private fun stubRankerInvokesFallback() {
        every {
            categoryRecommendationHelper.rankCategoriesForRetailerEmbeddingBased(
                categories = any(),
                retailer = any(),
                sourceName = any(),
                useV2 = any(),
                categoryTree = any(),
                minCutoffScore = any(),
                minCandidatesToTake = any(),
                maxCategories = any(),
                fallback = any(),
            )
        } answers {
            val fallback = arg<() -> List<Category>>(8)
            fallback()
        }
    }

    private fun stubRankerReturns(input: List<Category>, output: List<Category>) {
        every {
            categoryRecommendationHelper.rankCategoriesForRetailerEmbeddingBased(
                categories = input,
                retailer = any(),
                sourceName = any(),
                useV2 = any(),
                categoryTree = any(),
                minCutoffScore = any(),
                minCandidatesToTake = any(),
                maxCategories = any(),
                fallback = any(),
            )
        } returns output
    }

    private fun List<Category>.identifiers(): List<String> = mapNotNull { it.pathIdentifier }

    private fun category(pathIdentifier: String): Category =
        Category(pathIdentifier = pathIdentifier)
}
