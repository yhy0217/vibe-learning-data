package com.faire.layout.logged_out.category_page.top_brands

import com.faire.category.CategoryTree
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.logged_out.category_page.top_brands.LoggedOutTopGmvBrandsGridLayoutElementPopulator.Companion.BRAND_FETCH_COUNT
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.localization.StringTranslator
import com.faire.proto.data.Category
import com.faire.proto.data.LayoutElement
import com.faire.seo.category_meta_tags.CategoryMetaTagsFetcher
import com.faire.seo.category_meta_tags.CategoryNameConfiguration
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val DEFAULT_LOCALE_KEY = "default"
private const val MAIN_TEXT_STRING_KEY = "layout.category_page.logged_out.top_gmv_brands_grid.main_text"
private const val HOME_DECOR_CATEGORY_PATH_IDENTIFIER = "home_decor"
private const val HOME_DECOR_NAVIGATION_PATH = "Home Decor"
private const val FOOD_DRINK_NAVIGATION_PATH = "Food & Drink"
private const val FOOD_DRINK_CATEGORY_PATH_IDENTIFIER = "food_drink"
private const val TEST_SURFACE = "test_surface"

@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutTopGmvBrandsGridLayoutElementPopulatorTest {
    private val categoryMetaTagsFetcher = mockk<CategoryMetaTagsFetcher>()
    private val topCategoryBrandsByGmvDynamoProvider = mockk<TopCategoryBrandsByGmvDynamoProvider>()
    private val stringTranslator = mockk<StringTranslator>()
    private val navigationTree = mockk<CategoryTree>()

    private lateinit var populator: LoggedOutTopGmvBrandsGridLayoutElementPopulator

    @BeforeEach
    fun setUp() {
        populator = LoggedOutTopGmvBrandsGridLayoutElementPopulator(
            categoryMetaTagsFetcher = categoryMetaTagsFetcher,
            topCategoryBrandsByGmvDynamoProvider = topCategoryBrandsByGmvDynamoProvider,
            stringTranslator = stringTranslator,
        )
    }

    @Test
    fun `populate returns null when the category tree has no entry for the navigation path`() {
        every { navigationTree.findCategoryByNavigationPath(HOME_DECOR_NAVIGATION_PATH) } returns null
        assertThat(
            populator.populate(LayoutElement(), HOME_DECOR_NAVIGATION_PATH, buildContext(), surface = TEST_SURFACE),
        ).isNull()
    }

    @Test
    fun `populate returns null when DynamoDB has no top brands for the category path identifier`() {
        stubCategory(
            navigationPath = HOME_DECOR_NAVIGATION_PATH,
            categoryPathIdentifier = HOME_DECOR_CATEGORY_PATH_IDENTIFIER,
        )
        every {
            topCategoryBrandsByGmvDynamoProvider.get(HOME_DECOR_CATEGORY_PATH_IDENTIFIER, DEFAULT_LOCALE_KEY)
        } returns null
        assertThat(
            populator.populate(LayoutElement(), HOME_DECOR_NAVIGATION_PATH, buildContext(), surface = TEST_SURFACE),
        ).isNull()
    }

    @Test
    fun `populate returns null when curated and ranked tokens together are empty`() {
        stubCategory(
            navigationPath = HOME_DECOR_NAVIGATION_PATH,
            categoryPathIdentifier = HOME_DECOR_CATEGORY_PATH_IDENTIFIER,
        )
        every {
            topCategoryBrandsByGmvDynamoProvider.get(HOME_DECOR_CATEGORY_PATH_IDENTIFIER, DEFAULT_LOCALE_KEY)
        } returns TopCategoryBrandsByGmvValue(
            categoryLevel = 1,
            rankedBrandTokens = listOf(),
            curatedBrandTokens = listOf(),
        )
        assertThat(
            populator.populate(LayoutElement(), HOME_DECOR_NAVIGATION_PATH, buildContext(), surface = TEST_SURFACE),
        ).isNull()
    }

    @Test
    fun `populate returns layout element with curated brands first then ranked fill, deduplicated`() {
        stubCategory(
            navigationPath = HOME_DECOR_NAVIGATION_PATH,
            categoryPathIdentifier = HOME_DECOR_CATEGORY_PATH_IDENTIFIER,
        )
        every {
            topCategoryBrandsByGmvDynamoProvider.get(HOME_DECOR_CATEGORY_PATH_IDENTIFIER, DEFAULT_LOCALE_KEY)
        } returns TopCategoryBrandsByGmvValue(
            categoryLevel = 1,
            // "b0" overlaps the curated set; populator should dedupe.
            rankedBrandTokens = listOf("b0", "b1", "b2"),
            curatedBrandTokens = listOf("b0", "bx"),
        )
        every {
            categoryMetaTagsFetcher.getCategoryName(
                HOME_DECOR_CATEGORY_PATH_IDENTIFIER,
                CategoryNameConfiguration.STANDARD_OVERRIDE,
                navigationTree,
                useSentenceCaseForNonEnglish = true,
            )
        } returns "home decor"
        every {
            stringTranslator.get(MAIN_TEXT_STRING_KEY, mapOf("categoryName" to "home decor"))
        } returns "Top brands for home decor"

        val updated = populator.populate(
            LayoutElement(),
            HOME_DECOR_NAVIGATION_PATH,
            buildContext(),
            surface = TEST_SURFACE,
        )

        assertThat(updated).isNotNull()
        with(updated!!) {
            assertThat(categoryPageIdentifier).isEqualTo(HOME_DECOR_NAVIGATION_PATH)
            assertThat(tokens).containsExactly("b0", "bx", "b1", "b2")
            assertThat(mainText).isEqualTo("Top brands for home decor")
        }
    }

    @Test
    fun `populate resolves navigation path to category path identifier for Dynamo lookup`() {
        stubCategory(
            navigationPath = FOOD_DRINK_NAVIGATION_PATH,
            categoryPathIdentifier = FOOD_DRINK_CATEGORY_PATH_IDENTIFIER,
        )
        every {
            topCategoryBrandsByGmvDynamoProvider.get(FOOD_DRINK_CATEGORY_PATH_IDENTIFIER, DEFAULT_LOCALE_KEY)
        } returns TopCategoryBrandsByGmvValue(
            categoryLevel = 1,
            rankedBrandTokens = listOf("b1"),
            curatedBrandTokens = listOf("b0"),
        )
        every {
            categoryMetaTagsFetcher.getCategoryName(
                FOOD_DRINK_CATEGORY_PATH_IDENTIFIER,
                CategoryNameConfiguration.STANDARD_OVERRIDE,
                navigationTree,
                useSentenceCaseForNonEnglish = true,
            )
        } returns "Food & Drink"
        every {
            stringTranslator.get(MAIN_TEXT_STRING_KEY, mapOf("categoryName" to "Food & Drink"))
        } returns "Top brands for Food & Drink"

        val updated = populator.populate(
            LayoutElement(),
            FOOD_DRINK_NAVIGATION_PATH,
            buildContext(),
            surface = TEST_SURFACE,
        )

        assertThat(updated).isNotNull()
        with(updated!!) {
            assertThat(categoryPageIdentifier).isEqualTo(FOOD_DRINK_NAVIGATION_PATH)
            assertThat(tokens).containsExactly("b0", "b1")
        }
    }

    @Test
    fun `populate caps the result at BRAND_FETCH_COUNT`() {
        stubCategory(
            navigationPath = HOME_DECOR_NAVIGATION_PATH,
            categoryPathIdentifier = HOME_DECOR_CATEGORY_PATH_IDENTIFIER,
        )
        val curated = (0 until BRAND_FETCH_COUNT + 5).map { "curated_$it" }
        val ranked = (0 until 10).map { "ranked_$it" }
        every {
            topCategoryBrandsByGmvDynamoProvider.get(HOME_DECOR_CATEGORY_PATH_IDENTIFIER, DEFAULT_LOCALE_KEY)
        } returns TopCategoryBrandsByGmvValue(
            categoryLevel = 1,
            rankedBrandTokens = ranked,
            curatedBrandTokens = curated,
        )
        every {
            categoryMetaTagsFetcher.getCategoryName(
                HOME_DECOR_CATEGORY_PATH_IDENTIFIER,
                CategoryNameConfiguration.STANDARD_OVERRIDE,
                navigationTree,
                useSentenceCaseForNonEnglish = true,
            )
        } returns "home decor"
        every {
            stringTranslator.get(MAIN_TEXT_STRING_KEY, mapOf("categoryName" to "home decor"))
        } returns "Top brands for home decor"

        val updated = populator.populate(
            LayoutElement(),
            HOME_DECOR_NAVIGATION_PATH,
            buildContext(),
            surface = TEST_SURFACE,
        )

        assertThat(updated).isNotNull()
        with(updated!!.tokens) {
            assertThat(this).hasSize(BRAND_FETCH_COUNT)
            assertThat(this).containsExactlyElementsOf(curated.take(BRAND_FETCH_COUNT))
        }
    }

    private fun buildContext(): LayoutCompilerContext {
        val context = mockk<LayoutCompilerContext>()
        every { context.navigationTree } returns navigationTree
        return context
    }

    /**
     * Stubs [CategoryTree.findCategoryByNavigationPath] to return a category with [categoryPathIdentifier].
     *
     * [navigationPath] is the display-style route input passed to [LoggedOutTopGmvBrandsGridLayoutElementPopulator.populate]
     * (e.g. `"Home Decor"`). [categoryPathIdentifier] is the category slug used for Dynamo and meta-tag lookups
     * (e.g. `"home_decor"`).
     */
    private fun stubCategory(navigationPath: String, categoryPathIdentifier: String) {
        every { navigationTree.findCategoryByNavigationPath(navigationPath) } returns Category(
            pathIdentifier = categoryPathIdentifier,
        )
    }
}
